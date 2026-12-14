package com.mukhsad.assistant

import android.content.Context
import org.json.JSONArray

// The offline engine only listens for these phrases, which makes it far more accurate
object Grammar {
    fun build(context: Context, device: DeviceActions): String {
        val list = linkedSetOf<String>()
        context.assets.open("commands.txt").bufferedReader().forEachLine {
            if (it.isNotBlank()) list.add(it.trim())
        }
        device.appNames().forEach { list.add("open $it"); list.add("close $it") }
        device.contactNames().forEach { name ->
            list.add("call $name")
            list.add("send message to $name")
        }
        listOf(false, true).forEach { video ->
            device.media(video).take(200).forEach {
                val title = CommandParser.normalize(it.first)
                list.add(if (video) "play video $title" else "play $title")
            }
        }
        list.add("[unk]")
        return JSONArray(list.toList()).toString()
    }
}
