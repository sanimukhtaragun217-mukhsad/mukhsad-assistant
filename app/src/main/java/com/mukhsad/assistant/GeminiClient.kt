package com.mukhsad.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object GeminiClient {
    fun ask(key: String, model: String, question: String, hausa: Boolean): String {
        val language = if (hausa) "Hausa" else "English"
        fun parts(text: String) = JSONArray().put(JSONObject().put("text", text))
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", parts(
                "You are MUKHSAD, a voice assistant. Reply in $language, " +
                "in at most three short sentences, plain text only.")))
            .put("contents", JSONArray().put(
                JSONObject().put("role", "user").put("parts", parts(question))))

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
            return (0 until out.length())
                .map { out.getJSONObject(it) }
                .filter { !it.optBoolean("thought") }
                .joinToString("") { it.optString("text") }
        } finally {
            con.disconnect()
        }
    }
}
