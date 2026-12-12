package com.mukhsad.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class Speaker(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var count = 0
    private var done: (() -> Unit)? = null
    private val tts = TextToSpeech(context) { ready = it == TextToSpeech.SUCCESS }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { finish(id) }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { finish(id) }
        })
    }

    private fun finish(id: String?) {
        main.post {
            if (id == count.toString()) {
                val callback = done
                done = null
                callback?.invoke()
            }
        }
    }

    fun speak(text: String, hausa: Boolean, onDone: () -> Unit) {
        done = onDone
        count++
        if (!ready) { finish(count.toString()); return }
        val wanted = if (hausa) Locale("ha", "NG") else Locale.US
        tts.setLanguage(
            if (tts.isLanguageAvailable(wanted) >= TextToSpeech.LANG_AVAILABLE) wanted
            else Locale.US)
        val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, count.toString())
        if (result == TextToSpeech.ERROR) finish(count.toString())
    }

    fun stop() { done = null; tts.stop() }
    fun shutdown() { stop(); tts.shutdown() }
}
