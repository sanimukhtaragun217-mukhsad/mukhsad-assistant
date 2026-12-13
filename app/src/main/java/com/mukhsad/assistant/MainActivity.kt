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
        findViewById<Button>(R.id.lang).setOnClickListener {
            prefs.edit().putBoolean("hausa", !prefs.getBoolean("hausa", true)).apply()
            label()
        }
        findViewById<Button>(R.id.settings).setOnClickListener { showSettings() }

        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS)
        if (android.os.Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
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

    private fun label() {
        findViewById<Button>(R.id.lang).text =
            if (prefs.getBoolean("hausa", true)) "Yare: Hausa" else "Language: English"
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
        val items = arrayOf(
            "1. Buɗe apps daga bango (Display over other apps)",
            "2. Karanta email da saƙonni (Notification access)",
            "3. Kada waya ta kashe shi (Battery: Unrestricted)",
            "4. Gemini AI key (don tambayoyi)",
            "Tsayar da MUKHSAD / Stop")
        AlertDialog.Builder(this).setTitle("Settings").setItems(items) { _, which ->
            val app = Uri.parse("package:$packageName")
            when (which) {
                0 -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app))
                1 -> startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                2 -> startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
                3 -> showAiSettings()
                else -> stopService(Intent(this, VoiceService::class.java))
            }
        }.show()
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
