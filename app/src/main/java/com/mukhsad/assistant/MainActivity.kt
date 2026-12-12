package com.mukhsad.assistant

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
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
    private var offline = false
    private var halted = false
    private lateinit var orb: OrbView

    private val listenTask = Runnable { startListening() }
    private val timeoutTask = Runnable { sleep(); listenSoon() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        status = findViewById(R.id.status)
        heard = findViewById(R.id.heard)
        reply = findViewById(R.id.reply)
        orb = findViewById(R.id.orb)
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
            halted = false
            if (!busy) listenSoon()
        }
        findViewById<Button>(R.id.talk).setOnClickListener {
            if (!busy) {
                pendingCall = null
                halted = false
                offline = false
                mode = Mode.COMMAND
                startTimeout()
                listenSoon()
            }
        }
        orb.setOnClickListener { findViewById<Button>(R.id.talk).performClick() }
        findViewById<Button>(R.id.settings).setOnClickListener { showSettings() }

        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS), 1)
    }

    override fun onResume() {
        super.onResume()
        active = true
        halted = false
        offline = false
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

    private fun show(text: String, color: String) {
        status.text = text
        status.setTextColor(Color.parseColor(color))
        orb.color = Color.parseColor(color)
    }

    private fun startListening() {
        if (!active || busy || halted) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            show("Ka ba da izinin Microphone", "#F87171")
            return
        }
        // Without internet, only an English offline pack can be expected to work
        val noNet = offline || !device.isOnline()
        val where = if (noNet) " (offline, English)" else ""
        if (mode == Mode.SLEEP) show("Sauraro... / Listening$where", "#4ADE80")
        else show("Ina jinka / Go ahead$where", "#38BDF8")
        val language = if (noNet) "en-US" else if (listenHausa) "ha-NG" else "en-NG"
        listener.start(language, noNet)
    }

    private fun onSpeechError(code: Int) {
        if (!active || busy || halted) return
        when (code) {
            // Nobody spoke
            6, 7 -> listenSoon()
            // Network or language problem: try offline once, then stop and explain
            1, 2, 4, 11, 12, 13 -> {
                if (!offline) { offline = true; listenSoon(); return }
                halted = true
                sleep()
                show("An tsaya / Paused", "#F87171")
                reply.text = "Ban iya gane murya ba (error $code).\n\n" +
                    "1. Kunna data ko Wi-Fi, sannan ka danna Talk.\n" +
                    "2. Don amfani ba data: Settings, sai Offline voice, " +
                    "ka sauke English (US)."
                speaker.speak("Ban iya jin ka ba. Ka duba intanet.", true) {}
            }
            9 -> show("Ka ba Google app izinin Microphone", "#F87171")
            else -> listenSoon(2000)
        }
    }

    private fun say(text: String, hausa: Boolean, next: Mode = Mode.SLEEP, then: () -> Unit = {}) {
        busy = true
        handler.removeCallbacks(listenTask)
        handler.removeCallbacks(timeoutTask)
        listener.stop()
        reply.text = text
        show("Magana / Speaking", "#F5C542")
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
                show("Na ji ka / Wake word detected", "#F5C542")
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
                    show("Aiwatarwa / Executing", "#C084FC")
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
        show("Aiwatarwa / Executing", "#C084FC")
        run(CommandParser.parse(text), raw, hausa)
    }

    private fun done(ok: Boolean, ha: String, en: String, hausa: Boolean) =
        say(if (ok) { if (hausa) ha else en }
            else { if (hausa) "Wannan bai yiwu ba." else "That did not work." }, hausa)

    private fun run(command: Command, raw: String, hausa: Boolean) {
        when (command) {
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
            is Command.Volume -> {
                device.volume(command.up)
                done(true, "To.", "Done.", hausa)
            }
            is Command.Media -> {
                device.media(command.action)
                done(true, "To.", "Done.", hausa)
            }
            is Command.Alarm -> done(device.alarm(command.hour, command.minute),
                "Na bude alarm.", "Alarm ready.", hausa)
            is Command.Timer -> done(device.timer(command.seconds),
                "Na saita lokaci.", "Timer ready.", hausa)
            Command.Camera -> done(device.camera(), "Na bude kyamara.", "Opening camera.", hausa)
            is Command.Navigate -> done(device.navigate(command.place),
                "Ina nuna maka hanya.", "Showing the way.", hausa)
            is Command.Search -> done(device.search(command.query),
                "Ina bincikawa.", "Searching.", hausa)
            is Command.Network -> done(device.networkSettings(command.wifi),
                "Ga settings, ka kunna da hannunka.", "Here are the settings.", hausa)
            is Command.Message -> {
                val contact = device.findContact(command.target)
                if (contact == null) {
                    say(if (hausa) "Ban samu wannan sunan ba." else "I could not find that contact.", hausa)
                } else {
                    done(device.message(contact.second), "Rubuta sakon, ka tura.",
                        "Type your message and send it.", hausa)
                }
            }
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
                if (mySession != session) return@runOnUiThread
                busy = false
                if (!answer.trim().startsWith("CMD:")) {
                    say(answer, hausa, Mode.COMMAND)
                    return@runOnUiThread
                }
                val command = CommandParser.parse(
                    CommandParser.normalize(answer.trim().removePrefix("CMD:")))
                if (command == Command.Ask) {
                    say(if (hausa) "Ban gane ba." else "I did not understand.", hausa)
                } else {
                    run(command, question, hausa)
                }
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
            .setNeutralButton("Offline voice") { _, _ -> device.voiceSettings() }
            .show()
    }
}
