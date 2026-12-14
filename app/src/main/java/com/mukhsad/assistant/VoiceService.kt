package com.mukhsad.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.telephony.TelephonyManager
import java.util.Calendar
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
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

    data class State(val status: String = "", val color: String = "#8892B0",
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
    private val listenHausa get() = prefs.getBoolean("lang_hausa", false)
    private fun t(en: String, ha: String) = if (listenHausa) ha else en
    private var misses = 0
    private var takingNote = false
    private var commands: String? = null
    private val tone by lazy { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }

    private var mode = Mode.SLEEP
    private var busy = false
    private var closed = false
    private var talkWaiting = false
    private var onlineFailed = false
    private var session = 0
    private var pendingCall: String? = null

    private var inCall = false
    private var lastPrayer = ""
    private val city get() = prefs.getString("city", "Zaria") ?: "Zaria"
    private val announcing get() = prefs.getBoolean("announce", true)

    private val phone = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    inCall = true
                    stopMic()
                    @Suppress("DEPRECATION")
                    val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER) ?: return
                    ringing(number)
                }
                TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                    inCall = true
                    speaker.stop()
                    busy = false
                    sleep()
                    stopMic()
                }
                else -> if (inCall) {
                    inCall = false
                    speaker.stop()
                    busy = false
                    sleep()
                    listenSoon(1500)
                }
            }
        }
    }

    // Says who is calling, twice, unless the phone is on silent or vibrate
    private fun ringing(number: String) {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        if (!announcing || audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val name = device.callerName(number) ?: t("an unknown number", "wata lamba da ba ka ajiye ba")
        val line = t("$name is calling you.", "$name yana kiran ka.")
        busy = true
        speaker.speak("$line $line", listenHausa) { busy = false }
    }

    private fun announce(text: String) {
        if (closed || busy || inCall || !announcing || mode != Mode.SLEEP) return
        misses = 2 // background noise afterwards just sends it back to sleep
        say(text, listenHausa, Mode.COMMAND)
    }

    private val prayerCheck = object : Runnable {
        override fun run() {
            val now = Calendar.getInstance()
            val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
            val index = Prayer.today(city, now).indexOf(minute)
            val mark = "${now.get(Calendar.DAY_OF_YEAR)}-$index"
            if (index >= 0 && mark != lastPrayer && prefs.getBoolean("adhan", true) && !busy && !inCall) {
                lastPrayer = mark
                val name = Prayer.names[index]
                say(t("It is time for ${name.first} prayer.", "Lokacin sallar ${name.second} ya yi."),
                    listenHausa)
            }
            handler.postDelayed(this, 20000)
        }
    }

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
        show(t("Loading...", "Ina shiryawa..."), "#8892B0")
        val calls = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(phone, calls, Context.RECEIVER_EXPORTED)
        else registerReceiver(phone, calls)
        Inbox.onMessage = { from, app ->
            handler.post { announce(t("New message from $from on $app.", "Sako daga $from a $app.")) }
        }
        handler.post(prayerCheck)
        StorageService.unpack(this, "model-en-us", "model",
            { loaded ->
                if (!closed) {
                    model = loaded
                    if (talkWaiting) talk() else listenSoon()
                }
            },
            { e -> show("Model: ${e.message}", "#F87171") })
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
        unregisterReceiver(phone)
        Inbox.onMessage = null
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
            .setContentTitle(t("MUKHSAD is listening", "MUKHSAD yana saurara"))
            .setContentText(t("Say: Hey MUKHSAD", "Ka ce: Hey MUKHSAD"))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, t("Stop", "Tsayar"), stop).build())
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
        commands = null
        mode = Mode.COMMAND
        startTimeout()
        listenSoon()
    }

    private fun sleep() { mode = Mode.SLEEP; pendingCall = null; takingNote = false; misses = 0 }

    private fun startTimeout() {
        handler.removeCallbacks(timeoutTask)
        handler.postDelayed(timeoutTask, 20000)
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
        if (closed || busy || inCall) return
        stopMic()
        // With data, Google's engine understands Nigerian accents and Hausa far better
        if (mode == Mode.COMMAND && !onlineFailed && device.isOnline()) {
            show(t("Go ahead (online)", "Ina jinka (online)"), "#38BDF8")
            online.start(if (listenHausa) "ha-NG" else "en-NG", false)
            return
        }
        val grammar = when (mode) {
            // The plain words are decoys, so that only the full phrase wakes it
            Mode.SLEEP -> "[\"hey muck sad\", \"hey mook sad\", \"hello muck sad\", " +
                "\"hello mook sad\", \"hey mac sad\", \"hey max sad\", \"hello\", \"hey\", " +
                "\"muck sad\", \"[unk]\"]"
            Mode.CONFIRM -> "[\"yes\", \"okay\", \"yeah\", \"no\", \"cancel\", \"[unk]\"]"
            // A note can be any words; everything else is matched to known phrases
            Mode.COMMAND -> if (takingNote) null
                else commands ?: Grammar.build(this, device).also { commands = it }
        }
        try {
            val r = if (grammar == null) Recognizer(loaded, 16000f)
                    else Recognizer(loaded, 16000f, grammar)
            recognizer = r
            mic = SpeechService(r, 16000f).also { it.startListening(offlineListener) }
            if (mode == Mode.SLEEP) show(t("Say: Hey MUKHSAD", "Ka ce: Hey MUKHSAD"), "#4ADE80")
            else {
                show(t("Go ahead, I am listening", "Ina jinka"), "#38BDF8")
                // A short beep tells the user when to start speaking
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
            }
        } catch (e: Exception) {
            show("Microphone: ${e.message}", "#F87171")
            listenSoon(3000)
        }
    }

    private val offlineListener = object : RecognitionListener {
        override fun onResult(hypothesis: String?) {
            val heard = JSONObject(hypothesis ?: return).optString("text")
            val text = heard.replace("[unk]", "").trim()
            if (text.isNotEmpty()) onHeard(text)
            else if (heard.isNotEmpty() && mode == Mode.COMMAND && !busy) notUnderstood(listenHausa)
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
        show(t("Speaking", "Ina magana"), "#F5C542")
        speaker.speak(text, hausa) {
            busy = false
            mode = next
            if (next != Mode.SLEEP) startTimeout()
            then()
            listenSoon()
        }
    }

    private fun greet(hausa: Boolean) = say(
        if (hausa) "Na'am, kana bukatar wani abu ne?" else "Yes? Do you need something?",
        hausa, Mode.COMMAND)

    private fun onHeard(raw: String) {
        if (closed || busy) return
        state = state.copy(heard = raw)
        val text = CommandParser.normalize(raw)
        val hausa = listenHausa

        when (mode) {
            Mode.SLEEP -> {
                val rest = CommandParser.afterWake(text)
                if (rest == null) { listenSoon(); return }
                show(t("I heard you", "Na ji ka"), "#F5C542")
                if (rest.isEmpty()) greet(hausa) else execute(rest, raw, hausa)
            }
            Mode.COMMAND -> {
                if (takingNote) { saveNote(raw, hausa); return }
                val rest = CommandParser.stripWake(text)
                if (rest.isEmpty()) greet(hausa) else execute(rest, raw, hausa)
            }
            Mode.CONFIRM -> {
                val number = pendingCall
                handler.removeCallbacks(timeoutTask)
                sleep()
                if (number != null && CommandParser.isYes(text.substringBefore(" "))) {
                    show(t("Working on it", "Ina aiwatarwa"), "#C084FC")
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
        show(t("Working on it", "Ina aiwatarwa"), "#C084FC")
        run(CommandParser.parse(text), raw, hausa)
    }

    private fun done(ok: Boolean, ha: String, en: String, hausa: Boolean) =
        say(if (ok) { if (hausa) ha else en }
            else { if (hausa) "Wannan bai yiwu ba." else "That did not work." }, hausa)

    private fun chat(text: String, hausa: Boolean) = say(text, hausa, Mode.COMMAND)

    private fun saveNote(text: String, hausa: Boolean) {
        takingNote = false
        val old = prefs.getString("notes", "").orEmpty()
        prefs.edit().putString("notes", if (old.isEmpty()) text else "$old\n$text").apply()
        chat(if (hausa) "Na rubuta." else "Noted.", hausa)
    }

    private fun run(command: Command, raw: String, hausa: Boolean) {
        val needsScreen = command is Command.OpenApp || command is Command.Alarm ||
            command is Command.Timer || command is Command.Navigate || command is Command.Search ||
            command is Command.Panel || command is Command.Play || command is Command.Message || command == Command.Camera ||
            (command is Command.Notifications && !Inbox.supported) || command == Command.Home
        if (needsScreen && device.isLocked()) {
            say(if (hausa) "Ka buɗe wayar tukuna." else "Please unlock the phone first.", hausa)
            return
        }
        if (needsScreen && !visible && !device.canOpenScreens()) {
            say(if (hausa) "Ka ba ni izinin fitowa saman sauran apps a Settings."
                else "Allow me to display over other apps in Settings.", hausa)
            return
        }
        if (command != Command.Ask) misses = 0
        when (command) {
            Command.Home -> done(device.home(), "To.", "OK.", hausa)
            Command.Morning -> chat((if (hausa) "Barka dai! " else "Good day! ") + device.status(hausa), hausa)
            is Command.Sum -> chat(if (hausa) "Amsar ita ce ${command.result}." else "The answer is ${command.result}.", hausa)
            is Command.Note ->
                if (command.text.isNotEmpty()) saveNote(command.text, hausa)
                else {
                    takingNote = true
                    chat(if (hausa) "Me zan rubuta?" else "What should I write?", hausa)
                }
            is Command.Notes -> {
                val notes = prefs.getString("notes", "").orEmpty()
                if (command.clear) {
                    prefs.edit().remove("notes").apply()
                    chat(if (hausa) "Na goge bayanan." else "Notes deleted.", hausa)
                } else {
                    chat(if (notes.isEmpty()) { if (hausa) "Babu bayanai." else "You have no notes." }
                        else notes.replace("\n", ". "), hausa)
                }
            }
            is Command.Call -> {
                val digits = command.target.replace(" ", "")
                val contact = if (digits.matches(Regex("\\+?\\d{3,}"))) digits to digits
                              else device.findContact(command.target)
                if (contact == null) {
                    chat(if (!device.canReadContacts()) {
                        if (hausa) "Ka ba ni izinin Contacts." else "Please allow access to your contacts."
                    } else if (hausa) "Ban samu ${command.target} ba." else "I could not find ${command.target}.", hausa)
                } else {
                    pendingCall = contact.second
                    say(if (hausa) "In kira ${contact.first}? Ce eh ko a'a."
                        else "Call ${contact.first}? Say yes or no.", hausa, Mode.CONFIRM)
                }
            }
            is Command.OpenApp -> {
                val app = device.findApp(command.name)
                if (app == null) {
                    chat(if (hausa) "Ban samu app ${command.name} ba." else "I could not find an app called ${command.name}.", hausa)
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
            Command.Status -> chat(device.status(hausa), hausa)
            Command.Time -> {
                val c = Calendar.getInstance()
                val now = Prayer.clock(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE))
                chat(if (hausa) "Yanzu karfe $now." else "It is $now.", hausa)
            }
            is Command.Prayers -> chat(Prayer.describe(city, command.next, hausa), hausa)
            is Command.Play -> {
                val found = device.findMedia(command.name, command.video)
                if (found == null) {
                    chat(if (hausa) "Ban samu ${command.name} ba." else "I could not find ${command.name}.", hausa)
                } else {
                    say(if (hausa) "To, ina kunna ${found.first}" else "OK, playing ${found.first}", hausa) {
                        device.open(found.second)
                    }
                }
            }
            Command.Stop -> say(if (hausa) "Ba komai. Sai anjima." else "You are welcome. Goodbye.", hausa)
            Command.Ask -> converse(raw, hausa)
            is Command.Language -> {
                val newHausa = command.hausa ?: !listenHausa
                prefs.edit().putBoolean("lang_hausa", newHausa).apply()
                say(if (newHausa) "To, yanzu Hausa." else "OK, English now.", newHausa)
            }
            is Command.Notifications -> {
                if (!Inbox.supported) {
                    val app = device.findApp(if (command.kind == "message") "messages" else "g mail")
                    if (app == null) done(false, "", "", hausa)
                    else done(device.open(app.second), "Na bude ${app.first}.", "Opening ${app.first}.", hausa)
                    return
                }
                val list = Inbox.latest(command.kind)
                when {
                    list == null -> chat(if (hausa) "Ka ba ni izinin karanta sanarwa a Settings."
                        else "Please allow notification access in Settings.", hausa)
                    list.isEmpty() -> chat(if (hausa) "Babu sabon abu." else "Nothing new.", hausa)
                    else -> chat((if (hausa) "Akwai ${list.size}. " else "You have ${list.size}. ") +
                        list.take(5).joinToString(". "), hausa)
                }
            }
            is Command.Volume -> {
                device.volume(command.up)
                done(true, "To.", "Done.", hausa)
            }
            is Command.Media -> {
                device.mediaKey(command.action)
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
            is Command.Network -> done(device.panel(command.kind),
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

    private fun converse(question: String, hausa: Boolean) {
        val text = CommandParser.stripWake(CommandParser.normalize(question))
        val known = Knowledge.answer(text, hausa)
        val key = prefs.getString("key", "").orEmpty()
        val online = key.isNotEmpty() && device.isOnline()
        // Urgent answers never wait for the internet
        if (known != null && (known.second || !online)) {
            misses = 0
            chat(known.first, hausa)
            return
        }
        if (online) askAi(question, key, hausa) else notUnderstood(hausa)
    }

    // Ask again twice, then go quietly back to sleep so background noise is ignored
    private fun notUnderstood(hausa: Boolean) {
        if (++misses > 2) { sleep(); listenSoon(); return }
        chat(if (hausa) "Ban gane ba, sake faɗa." else "Sorry, say that again.", hausa)
    }

    private fun askAi(question: String, key: String, hausa: Boolean) {
        val model = prefs.getString("model", null) ?: "gemini-3.8-flash"
        busy = true
        stopMic()
        show(t("Thinking...", "Ina tunani..."), "#C084FC")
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
                    notUnderstood(hausa)
                } else {
                    run(command, question, hausa)
                }
            }
        }.start()
    }

}
