package com.mukhsad.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private enum class Mode { SLEEP, COMMAND, CONFIRM }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var listener: SpeechListener
    private lateinit var speaker: Speaker
    private lateinit var device: DeviceActions
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var reply: TextView
    private val prefs by lazy { getSharedPreferences("mukhsad", MODE_PRIVATE) }

    private var mode = Mode.SLEEP
    private var active = false
    private var busy = false
    private var session = 0
    private var listenHausa = true
    private var pendingCall: String? = null

    private val listenTask = Runnable { startListening() }
    private val timeoutTask = Runnable { sleep(); listenSoon() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        status = findViewById(R.id.status)
        heard = findViewById(R.id.heard)
        reply = findViewById(R.id.reply)
        device = DeviceActions(this)
        speaker = Speaker(this)
        listener = SpeechListener(this, ::onHeard, ::onSpeechError)
        listenHausa = prefs.getBoolean("hausa", true)

        val lang = findViewById<Button>(R.id.lang)
        fun label() { lang.text = if (listenHausa) "Sauraro: Hausa" else "Listening: English" }
        label()
        lang.setOnClickListener {
            listenHausa = !listenHausa
            prefs.edit().putBoolean("hausa", listenHausa).apply()
            label()
            if (!busy) listenSoon()
        }
        findViewById<Button>(R.id.talk).setOnClickListener {
            if (!busy) {
                pendingCall = null
                mode = Mode.COMMAND
                startTimeout()
                listenSoon()
            }
        }
        findViewById<Button>(R.id.settings).setOnClickListener { showSettings() }

        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS), 1)
    }

    override fun onResume() {
        super.onResume()
        active = true
        listenSoon()
    }

    override fun onPause() {
        super.onPause()
        active = false
        busy = false
        session++
        handler.removeCallbacksAndMessages(null)
        listener.stop()
        speaker.stop()
        sleep()
    }

    override fun onDestroy() {
        speaker.shutdown()
        super.onDestroy()
    }

    private fun sleep() { mode = Mode.SLEEP; pendingCall = null }

    private fun startTimeout() {
        handler.removeCallbacks(timeoutTask)
        handler.postDelayed(timeoutTask, 12000)
    }

    private fun listenSoon(delay: Long = 400) {
        handler.removeCallbacks(listenTask)
        handler.postDelayed(listenTask, delay)
    }

    private fun startListening() {
        if (!active || busy) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            status.text = "Ka ba da izinin Microphone"
            return
        }
        status.text = if (mode == Mode.SLEEP) "Sauraro... / Listening" else "Ina jinka / Go ahead"
        listener.start(if (listenHausa) "ha-NG" else "en-NG")
    }

    private fun onSpeechError(code: Int) {
        if (!active || busy) return
        // 6 and 7 only mean nobody spoke
        if (code != 6 && code != 7) heard.text = "Speech error: $code"
        listenSoon(if (code == 6 || code == 7) 400L else 2000L)
    }

    private fun say(text: String, hausa: Boolean, next: Mode = Mode.SLEEP, then: () -> Unit = {}) {
        busy = true
        handler.removeCallbacks(listenTask)
        handler.removeCallbacks(timeoutTask)
        listener.stop()
        reply.text = text
        status.text = "Magana / Speaking"
        speaker.speak(text, hausa) {
            busy = false
            mode = next
            if (next != Mode.SLEEP) startTimeout()
            then()
            listenSoon()
        }
    }

    private fun greet(hausa: Boolean) = say(
        if (hausa) "Na'am, da me zan iya taimaka maka?" else "Yes, how can I help you?",
        hausa, Mode.COMMAND)

    private fun onHeard(raw: String) {
        if (!active || busy) return
        heard.text = raw
        val text = CommandParser.normalize(raw)
        val hausa = CommandParser.isHausa(text, listenHausa)

        when (mode) {
            Mode.SLEEP -> {
                val rest = CommandParser.afterWake(text)
                if (rest == null) { listenSoon(); return }
                status.text = "Wake word detected"
                if (rest.isEmpty()) greet(hausa) else execute(rest, raw, hausa)
            }
            Mode.COMMAND -> {
                val rest = CommandParser.stripWake(text)
                if (rest.isEmpty()) greet(hausa) else execute(rest, raw, hausa)
            }
            Mode.CONFIRM -> {
                val number = pendingCall
                handler.removeCallbacks(timeoutTask)
                sleep()
                if (number != null && CommandParser.isYes(text)) {
                    status.text = "Aiwatarwa / Executing"
                    if (!device.call(number)) say(if (hausa) "Kira bai yiwu ba." else "I could not make the call.", hausa)
                    else listenSoon(2000)
                } else {
                    say(if (hausa) "To, na fasa." else "Okay, cancelled.", hausa)
                }
            }
        }
    }

    private fun execute(text: String, raw: String, hausa: Boolean) {
        handler.removeCallbacks(timeoutTask)
        status.text = "Aiwatarwa / Executing"

        when (val command = CommandParser.parse(text)) {
            is Command.Call -> {
                val digits = command.target.replace(" ", "")
                val contact = if (digits.matches(Regex("\\+?\\d{3,}"))) digits to digits
                              else device.findContact(command.target)
                if (contact == null) {
                    say(if (hausa) "Ban samu wannan sunan ba." else "I could not find that contact.", hausa)
                } else {
                    pendingCall = contact.second
                    say(if (hausa) "In kira ${contact.first}? Ce eh ko a'a."
                        else "Call ${contact.first}? Say yes or no.", hausa, Mode.CONFIRM)
                }
            }
            is Command.OpenApp -> {
                val app = device.findApp(command.name)
                if (app == null) {
                    say(if (hausa) "Ban samu wannan app ɗin ba." else "I could not find that app.", hausa)
                } else {
                    say(if (hausa) "Ina buɗe ${app.first}" else "Opening ${app.first}", hausa) {
                        startActivity(app.second)
                    }
                }
            }
            is Command.Flashlight -> {
                val ok = device.flashlight(command.on)
                say(when {
                    !ok -> if (hausa) "Fitila ta ƙi aiki." else "The flashlight did not work."
                    command.on -> if (hausa) "Na kunna fitila." else "Flashlight on."
                    else -> if (hausa) "Na kashe fitila." else "Flashlight off."
                }, hausa)
            }
            Command.Status -> say(device.status(hausa), hausa)
            Command.Stop -> say(if (hausa) "To." else "Okay.", hausa)
            Command.Ask -> askAi(raw, hausa)
        }
    }

    private fun askAi(question: String, hausa: Boolean) {
        val key = prefs.getString("key", "").orEmpty()
        val model = prefs.getString("model", null) ?: "gemini-3.8-flash"
        if (key.isEmpty() || !device.isOnline()) {
            say(if (hausa) "Don amsa tambaya ina buƙatar intanet da API key."
                else "I need internet and an API key to answer that.", hausa)
            return
        }
        busy = true
        listener.stop()
        status.text = "Ina tunani / Thinking"
        val mySession = session
        Thread {
            val answer = try {
                GeminiClient.ask(key, model, question, hausa)
            } catch (e: Exception) {
                if (hausa) "An samu matsala wajen samun amsa. ${e.message}"
                else "I could not get an answer. ${e.message}"
            }
            runOnUiThread {
                if (mySession == session) say(answer, hausa, Mode.COMMAND)
            }
        }.start()
    }

    private fun showSettings() {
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
