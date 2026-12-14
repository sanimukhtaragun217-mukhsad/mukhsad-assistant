package com.mukhsad.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var orb: OrbView
    private val prefs by lazy { getSharedPreferences("mukhsad", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        orb = findViewById(R.id.orb)
        orb.setOnClickListener { talk() }
        findViewById<Button>(R.id.talk).setOnClickListener { talk() }
        findViewById<Button>(R.id.lang).setOnClickListener { chooseLanguage() }
        findViewById<Button>(R.id.settings).setOnClickListener { showSettings() }

        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS)
        if (android.os.Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        wanted.add(Manifest.permission.READ_PHONE_STATE)
        wanted.add(Manifest.permission.READ_CALL_LOG)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            wanted.add(Manifest.permission.READ_MEDIA_AUDIO)
            wanted.add(Manifest.permission.READ_MEDIA_VIDEO)
        } else wanted.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        requestPermissions(wanted.toTypedArray(), 1)
    }

    override fun onResume() {
        super.onResume()
        VoiceService.visible = true
        VoiceService.ui = ::render
        render(VoiceService.state)
        startVoice(null)
    }

    override fun onPause() {
        VoiceService.visible = false
        VoiceService.ui = null
        super.onPause()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        startVoice(null)
    }

    private fun startVoice(action: String?) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) return
        startForegroundService(Intent(this, VoiceService::class.java).setAction(action))
    }

    private fun talk() = startVoice(VoiceService.TALK)

    private val hausa get() = prefs.getBoolean("lang_hausa", false)
    private fun t(en: String, ha: String) = if (hausa) ha else en

    private fun chooseLanguage() {
        AlertDialog.Builder(this).setTitle(t("Choose language", "Zaɓi yare"))
            .setSingleChoiceItems(arrayOf("English", "Hausa"), if (hausa) 1 else 0) { dialog, which ->
                prefs.edit().putBoolean("lang_hausa", which == 1).apply()
                label()
                dialog.dismiss()
            }.show()
    }

    private fun label() {
        findViewById<Button>(R.id.lang).text = t("🌐  English", "🌐  Hausa")
        findViewById<Button>(R.id.settings).text = t("⚙  Settings", "⚙  Saituna")
        findViewById<Button>(R.id.talk).text =
            t("🎙  Tap or say: Hey MUKHSAD", "🎙  Danna ko ce: Hey MUKHSAD")
        val reply = findViewById<TextView>(R.id.reply)
        if (VoiceService.state.reply == null) {
            reply.setText(if (hausa) R.string.help_ha else R.string.help)
        }
    }

    private fun render(state: VoiceService.State) {
        val status = findViewById<TextView>(R.id.status)
        status.text = state.status
        status.setTextColor(Color.parseColor(state.color))
        orb.color = Color.parseColor(state.color)
        findViewById<TextView>(R.id.heard).text = state.heard
        state.reply?.let { findViewById<TextView>(R.id.reply).text = it }
        label()
    }

    private fun showSettings() {
        val app = Uri.parse("package:$packageName")
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items.add(t("Open apps from background (Display over other apps)", "Buɗe apps daga bango") to {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app)) })
        if (Inbox.supported) {
            items.add(t("Read messages (Notification access)", "Karanta saƙonni (Notification access)") to {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
        }
        items.add(t("Keep it running (Battery: Unrestricted)", "Kada waya ta kashe shi (Battery)") to {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app)) })
        items.add(toggle("announce", t("Announce callers and messages", "Faɗi mai kira da saƙo")))
        items.add(toggle("adhan", t("Say when it is prayer time", "Faɗi lokacin sallah")))
        items.add(t("Prayer city", "Garin lokacin sallah") + ": " +
            prefs.getString("city", "Zaria") to { chooseCity() })
        items.add(t("Gemini AI key (questions and chat)", "Gemini AI key (tambayoyi da hira)") to {
            showAiSettings() })
        items.add(t("Stop MUKHSAD", "Tsayar da MUKHSAD") to {
            stopService(Intent(this, VoiceService::class.java)); Unit })
        AlertDialog.Builder(this).setTitle(t("Settings", "Saituna"))
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .show()
    }

    private fun toggle(key: String, label: String): Pair<String, () -> Unit> {
        val on = prefs.getBoolean(key, true)
        return "$label: ${if (on) "ON" else "OFF"}" to {
            prefs.edit().putBoolean(key, !on).apply()
            showSettings()
        }
    }

    private fun chooseCity() {
        val cities = Prayer.cities.keys.toTypedArray()
        AlertDialog.Builder(this).setTitle(t("Prayer city", "Zaɓi gari"))
            .setItems(cities) { _, which -> prefs.edit().putString("city", cities[which]).apply() }
            .show()
    }

    private fun showAiSettings() {
        val key = EditText(this).apply {
            hint = "Gemini API key"
            setText(prefs.getString("key", ""))
        }
        val model = EditText(this).apply {
            setText(prefs.getString("model", null) ?: "gemini-3.8-flash")
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            addView(key)
            addView(model)
        }
        AlertDialog.Builder(this)
            .setTitle("AI Settings")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                prefs.edit()
                    .putString("key", key.text.toString().trim())
                    .putString("model", model.text.toString().trim())
                    .apply()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
