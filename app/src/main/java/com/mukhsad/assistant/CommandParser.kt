package com.mukhsad.assistant

sealed class Command {
    data class Call(val target: String) : Command()
    data class OpenApp(val name: String) : Command()
    data class Flashlight(val on: Boolean) : Command()
    object Status : Command()
    object Stop : Command()
    object Ask : Command()
}

object CommandParser {
    // Add here any other spelling the phone writes when you say "Mukhsad"
    private val wake = Regex("\\b(mukhsad|muksad|mukh sad|muk sad|maksad|hello)\\b")
    private val hausaWords = setOf("kira", "bude", "kunna", "kashe", "fitila", "nawa", "yaya",
        "menene", "me", "waye", "wane", "ina", "sannu", "barka", "yaushe", "shin", "don")
    private val englishWords = setOf("call", "open", "turn", "what", "how", "who", "where",
        "when", "why", "the", "is", "please", "morning", "afternoon", "evening")

    fun normalize(s: String) = s.lowercase()
        .replace('ɗ', 'd').replace('ƙ', 'k').replace('ɓ', 'b').replace('ƴ', 'y')
        .replace(Regex("['’ʼ]"), "")
        .replace(Regex("[^a-z0-9+ ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    fun stripWake(text: String): String {
        var rest = text
        while (true) {
            val m = wake.find(rest)
            if (m == null || m.range.first != 0) return rest
            rest = rest.substring(m.range.last + 1).trim()
        }
    }

    // null = no wake word; "" = wake word only
    fun afterWake(text: String): String? {
        val m = wake.find(text) ?: return null
        return stripWake(text.substring(m.range.last + 1).trim())
    }

    fun isHausa(text: String, default: Boolean): Boolean {
        val words = text.split(" ")
        return when {
            words.any { it in hausaWords } -> true
            words.any { it in englishWords } -> false
            else -> default
        }
    }

    fun isYes(text: String) = text in setOf("eh", "e", "ee", "i", "yes", "yeah", "ok", "okay")

    fun parse(text: String): Command {
        val t = text.replace(Regex("^((please|don allah|ka) )+"), "")
        if (t in setOf("stop", "cancel", "bari")) return Command.Stop

        if (Regex("\\b(flashlight|flash light|torch|fitila|tocila)\\b").containsMatchIn(t)) {
            if (Regex("\\b(off|kashe)\\b").containsMatchIn(t)) return Command.Flashlight(false)
            if (Regex("\\b(on|kunna)\\b").containsMatchIn(t)) return Command.Flashlight(true)
        }
        Regex("^(?:call|kira)(?: mini| min)? (.+)$").find(t)?.let {
            return Command.Call(it.groupValues[1])
        }
        Regex("^(?:open|bude)(?: mini| min)? (.+)$").find(t)?.let {
            return Command.OpenApp(it.groupValues[1])
        }
        if (Regex("\\b(status|battery|batir|caji|what time|time is it|karfe nawa)\\b")
                .containsMatchIn(t)) return Command.Status
        return Command.Ask
    }
}
