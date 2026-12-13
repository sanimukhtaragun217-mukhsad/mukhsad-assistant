package com.mukhsad.assistant

import android.content.Context
import org.json.JSONArray

// The offline engine only listens for these phrases, which makes it far more accurate
object Grammar {
    // Names as they sound, because the engine does not know the written form
    private val spoken = mapOf("whatsapp" to "whats app", "youtube" to "you tube",
        "gmail" to "g mail", "tiktok" to "tick tock", "snapchat" to "snap chat")

    fun build(context: Context, device: DeviceActions): String {
        val list = linkedSetOf<String>()
        context.assets.open("commands.txt").bufferedReader().forEachLine {
            if (it.isNotBlank()) list.add(it.trim())
        }
        device.appNames().forEach { name ->
            list.add("open " + (spoken[name.replace(" ", "")] ?: name))
        }
        device.contactNames().forEach { name ->
            list.add("call $name")
            list.add("send message to $name")
        }
        list.add("[unk]")
        return JSONArray(list.toList()).toString()
    }
}
