package com.mukhsad.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {
    private val history = mutableListOf<Pair<String, String>>()

    private fun turn(role: String, text: String) = JSONObject().put("role", role)
        .put("parts", JSONArray().put(JSONObject().put("text", text)))

    fun ask(key: String, model: String, question: String, hausa: Boolean): String {
        val language = if (hausa) "Hausa" else "English"
        fun parts(text: String) = JSONArray().put(JSONObject().put("text", text))
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", parts(
                "You are MUKHSAD, a voice assistant on an Android phone. " +
                "If the user wants a phone action, reply with only one line starting " +
                "'CMD: ' followed by one of these English forms: call NAME, open APP, " +
                "turn on flashlight, turn off flashlight, set alarm HOUR MINUTE (24 hour), " +
                "set timer N minutes, volume up, volume down, play music, pause, next song, " +
                "open camera, open wifi, open bluetooth, airplane mode, play SONG, play video NAME, " +
                "read my messages, prayer times, go home, navigate to PLACE, send message to NAME, " +
                "search QUERY, status. Otherwise reply in $language, " +
                "in at most three short sentences, plain text only. Give general advice " +
                "on health, and send people to a doctor or emergency care when needed.")))
            .put("contents", JSONArray().apply {
                synchronized(history) {
                    history.forEach { put(turn("user", it.first)); put(turn("model", it.second)) }
                }
                put(turn("user", question))
            })

        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val con = url.openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 15000
            con.readTimeout = 30000
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/json")
            con.setRequestProperty("x-goog-api-key", key)
            con.outputStream.use { it.write(body.toString().toByteArray()) }
            if (con.responseCode !in 200..299) throw IOException("Gemini error ${con.responseCode}")

            val reply = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
            val out = reply.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            val answer = (0 until out.length())
                .map { out.getJSONObject(it) }
                .filter { !it.optBoolean("thought") }
                .joinToString("") { it.optString("text") }
            synchronized(history) {
                history.add(question to answer)
                if (history.size > 4) history.removeAt(0)
            }
            return answer
        } finally {
            con.disconnect()
        }
    }
}
