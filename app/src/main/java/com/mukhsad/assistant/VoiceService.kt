package com.mukhsad.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

// Keeps listening while the app is closed or the screen is locked
class VoiceService : Service() {

    private enum class Mode { SLEEP, COMMAND, CONFIRM }

    data class State(val status: String = "An tsaya / Stopped", val color: String = "#8892B0",
                     val heard: String = "", val reply: String? = null)

    companion object {
        const val TALK = "talk"
        const val STOP = "stop"
        var state = State()
            private set
        var ui: ((State) -> Unit)? = null
        var visible = false
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var online: SpeechListener
    private lateinit var speaker: Speaker
    private lateinit var device: DeviceActions
    private var wakeLock: PowerManager.WakeLock? = null
    private var model: Model? = null
    private var mic: SpeechService? = null
    private var recognizer: Recognizer? = null
    private val prefs by lazy { getSharedPreferences("mukhsad", MODE_PRIVATE) }
    private val listenHausa get() = prefs.getBoolean("hausa", true)

    private var mode = Mode.SLEEP
    private var busy = false
    private var closed = false
    private var talkWaiting = false
    private var onlineFailed = false
    private var session = 0
    private var pendingCall: String? = null

    private val listenTask = Runnable { startListening() }
    private val timeoutTask = Runnable { sleep(); listenSoon() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startInForeground()
        device = DeviceActions(this)
        speaker = Speaker(this)
        online = SpeechListener(this, ::onOnlineText, ::onOnlineError)
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mukhsad:listen").apply { acquire() }
        show("Ina shiryawa / Loading", "#8892B0")
        StorageService.unpack(this, "model-en-us", "model",
            { loaded ->
                if (!closed) {
                    model = loaded
                    if (talkWaiting) talk() else listenSoon()
                }
            },
            { e -> show("Matsalar model: ${e.message}", "#F87171") })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            TALK -> talk()
            STOP -> stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        closed = true
        session++
        handler.removeCallbacksAndMessages(null)
        stopMic()
        speaker.shutdown()
        model?.close()
        if (wakeLock?.isHeld == true) wakeLock?.release()
        state = State()
        ui?.invoke(state)
        super.onDestroy()
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            "listen", "MUKHSAD", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, VoiceService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, "listen")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("MUKHSAD yana saurara")
            .setContentText("Ka ce: Hello MUKHSAD")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Tsayar / Stop", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else startForeground(1, notification)
    }

    private fun show(status: String, color: String) {
        state = state.copy(status = status, color = color)
        ui?.invoke(state)
    }

    private fun talk() {
        if (model == null) { talkWaiting = true; return }
        talkWaiting = false
        if (busy) return
        pendingCall = null
        onlineFailed = false
        mode = Mode.COMMAND
        startTimeout()
        listenSoon()
    }

    private fun sleep() { mode = Mode.SLEEP; pendingCall = null }

    private fun startTimeout() {
        handler.removeCallbacks(timeoutTask)
        handler.postDelayed(timeoutTask, 12000)
    }

    private fun listenSoon(delay: Long = 300) {
        handler.removeCallbacks(listenTask)
        handler.postDelayed(listenTask, delay)
    }

    private fun stopMic() {
        online.stop()
        mic?.stop()
        mic?.shutdown()
        mic = null
        recognizer?.close()
        recognizer = null
    }

    private fun startListening() {
        val loaded = model ?: return
        if (closed || busy) return
        stopMic()
        // Hausa commands need the online engine; everything else works offline
        if (mode == Mode.COMMAND && listenHausa && !onlineFailed && device.isOnline()) {
            show("Ina jinka / Go ahead (Hausa)", "#38BDF8")
            online.start("ha-NG", false)
            return
        }
        val grammar = when (mode) {
            Mode.SLEEP -> "[\\"hello\\", \\"hello muck sad\\", \\"muck sad\\", \\"hello mook sad\\", " +
                "\\"mook sad\\", \\"mac sad\\", \\"max sad\\", \\"[unk]\\"]"
            Mode.CONFIRM -> "[\\"yes\\", \\"okay\\", \\"yeah\\", \\"no\\", \\"cancel\\", \\"[unk]\\"]"
            Mode.COMMAND -> null
        }
        try {
            val r = if (grammar == null) Recognizer(loaded, 16000f)
                    else Recognizer(loaded, 16000f, grammar)
            recognizer = r
            mic = SpeechService(r, 16000f).also { it.startListening(offlineListener) }
            if (mode == Mode.SLEEP) show("Ka ce: Hello MUKHSAD", "#4ADE80")
            else show("Ina jinka / Go ahead (offline)", "#38BDF8")
        } catch (e: Exception) {
            show("Microphone: ${e.message}", "#F87171")
            listenSoon(3000)
        }
    }

    private val offlineListener = object : RecognitionListener {
        override fun onResult(hypothesis: String?) {
            val text = JSONObject(hypothesis ?: return).optString("text")
                .replace("[unk]", "").trim()
            if (text.isNotEmpty()) onHeard(text)
        }
        override fun onPartialResult(hypothesis: String?) {}
        override fun onFinalResult(hypothesis: String?) {}
        override fun onError(exception: Exception?) { listenSoon(2000) }
        override fun onTimeout() { listenSoon() }
    }

    private fun onOnlineText(text: String) {
        if (text.isEmpty()) listenSoon() else onHeard(text)
    }

    private fun onOnlineError(code: Int) {
        if (closed || busy) return
        // Anything but silence: fall back to the offline engine
        if (code != 6 && code != 7) onlineFailed = true
        listenSoon()
    }

    private fun say(text: String, hausa: Boolean, next: Mode = Mode.SLEEP, then: () -> Unit = {}) {
        busy = true
        handler.removeCallbacks(listenTask)
        handler.removeCallbacks(timeoutTask)
        stopMic()
        state = state.copy(reply = text)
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
        if (closed || busy) return
        state = state.copy(heard = raw)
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
                if (number != null && CommandParser.isYes(text.substringBefore(" "))) {
                    show("Aiwatarwa / Executing", "#C084FC")
                    say(if (hausa) "To, ina kira." else "OK, calling.", hausa) {
                        device.call(number)
                    }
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
        val needsScreen = command is Command.OpenApp || command is Command.Alarm ||
            command is Command.Timer || command is Command.Navigate || command is Command.Search ||
            command is Command.Network || command is Command.Message || command == Command.Camera
        if (needsScreen && device.isLocked()) {
            say(if (hausa) "Ka buɗe wayar tukuna." else "Please unlock the phone first.", hausa)
            return
        }
        if (needsScreen && !visible && !device.canOpenScreens()) {
            say(if (hausa) "Ka ba ni izinin fitowa saman sauran apps a Settings."
                else "Allow me to display over other apps in Settings.", hausa)
            return
        }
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
                    say(if (hausa) "To, ina buɗe ${app.first}" else "OK, opening ${app.first}", hausa) {
                        device.open(app.second)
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
            is Command.Language -> {
                val newHausa = command.hausa ?: !listenHausa
                prefs.edit().putBoolean("hausa", newHausa).apply()
                say(if (newHausa) "To, yanzu Hausa." else "OK, English now.", newHausa)
            }
            is Command.Notifications -> {
                val list = Notifications.latest(command.kind)
                when {
                    list == null -> say(if (hausa) "Ka ba ni izinin karanta sanarwa a Settings."
                        else "Allow notification access in Settings.", hausa)
                    list.isEmpty() -> say(if (hausa) "Babu sabon abu." else "Nothing new.", hausa)
                    else -> say((if (hausa) "Akwai ${list.size}. " else "You have ${list.size}. ") +
                        list.take(3).joinToString(". "), hausa)
                }
            }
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
        stopMic()
        show("Ina tunani / Thinking", "#C084FC")
        val mySession = session
        Thread {
            val answer = try {
                GeminiClient.ask(key, model, question, hausa)
            } catch (e: Exception) {
                if (hausa) "An samu matsala wajen samun amsa. ${e.message}"
                else "I could not get an answer. ${e.message}"
            }
            handler.post {
                if (mySession != session) return@post
                busy = false
                if (!answer.trim().startsWith("CMD:")) {
                    say(answer, hausa, Mode.COMMAND)
                    return@post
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

}
