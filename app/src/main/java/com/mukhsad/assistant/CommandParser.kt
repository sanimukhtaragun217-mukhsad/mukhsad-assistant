package com.mukhsad.assistant

sealed class Command {
    data class Call(val target: String) : Command()
    data class OpenApp(val name: String) : Command()
    data class Flashlight(val on: Boolean) : Command()
    object Status : Command()
    data class Alarm(val hour: Int?, val minute: Int) : Command()
    data class Timer(val seconds: Int?) : Command()
    data class Volume(val up: Boolean) : Command()
    data class Media(val action: String) : Command()
    data class Navigate(val place: String) : Command()
    data class Message(val target: String) : Command()
    data class Search(val query: String) : Command()
    object Camera : Command()
    data class Notifications(val kind: String) : Command()
    data class Language(val hausa: Boolean?) : Command()
    data class Network(val wifi: Boolean) : Command()
    object Stop : Command()
    object Ask : Command()
}

object CommandParser {
    // Add here any other spelling the phone writes when you say "Mukhsad"
    private val wake = Regex("\\b(mukhsad|muksad|mukh sad|muk sad|maksad|muck sad|mook sad|mac sad|max sad|hello)\\b")
    private val hausaWords = setOf("kira", "bude", "kunna", "kashe", "fitila", "nawa", "yaya",
        "menene", "me", "waye", "wane", "ina", "saita", "kara", "rage", "tsayar", "kai", "tura", "bincika", "sannu", "barka", "yaushe", "shin", "don")
    private val englishWords = setOf("call", "open", "turn", "what", "how", "who", "where",
        "when", "why", "set", "play", "pause", "next", "navigate", "send", "search", "volume", "the", "is", "please", "morning", "afternoon", "evening")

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

    private val units = listOf("zero", "one", "two", "three", "four", "five", "six", "seven",
        "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen",
        "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = listOf("twenty", "thirty", "forty", "fifty")

    // The offline engine writes numbers as words: "six thirty" becomes "6 30"
    fun digits(text: String): String {
        val out = mutableListOf<String>()
        var openTens = false
        for (word in text.split(" ")) {
            val unit = units.indexOf(word)
            val ten = tens.indexOf(word)
            if (openTens && unit in 1..9) {
                out[out.lastIndex] = (out.last().toInt() + unit).toString()
            } else if (unit >= 0) out.add(unit.toString())
            else if (ten >= 0) out.add(((ten + 2) * 10).toString())
            else out.add(word)
            openTens = ten >= 0
        }
        return out.joinToString(" ")
    }

    fun isYes(text: String) = text in setOf("eh", "e", "ee", "i", "yes", "yeah", "ok", "okay")

    fun parse(text: String): Command {
        val t = digits(text).replace(Regex("^((please|don allah|ka) )+"), "")
        if (t in setOf("stop", "cancel", "bari")) return Command.Stop

        if (Regex("\\b(flashlight|flash light|torch|fitila|tocila)\\b").containsMatchIn(t)) {
            if (Regex("\\b(off|kashe)\\b").containsMatchIn(t)) return Command.Flashlight(false)
            if (Regex("\\b(on|kunna)\\b").containsMatchIn(t)) return Command.Flashlight(true)
        }
        fun has(pattern: String) = Regex("\\b($pattern)\\b").containsMatchIn(t)
        fun rest(pattern: String) = Regex("^(?:$pattern) (.+)$").find(t)?.groupValues?.get(1)
        val numbers = Regex("\\d+").findAll(t).mapNotNull { it.value.toIntOrNull() }.toList()

        if (has("speak hausa|yi hausa")) return Command.Language(true)
        if (has("speak english|yi turanci|koma turanci")) return Command.Language(false)
        if (has("change language|canza yare")) return Command.Language(null)
        if (has("(check|read)( my)? (e mail|email|mail|gmail)|duba (email|imel)")) {
            return Command.Notifications("email")
        }
        if (has("(check|read)( my)? messages?|duba sako")) return Command.Notifications("message")
        if (has("notifications?|any update|duba sanarwa")) return Command.Notifications("all")
        if (has("timer|saita lokaci")) {
            val unit = if (has("hour|hours|awa")) 3600 else if (has("second|seconds|dakika")) 1
                       else 60
            return Command.Timer(numbers.firstOrNull()?.times(unit))
        }
        if (has("alarm|tashe ni")) {
            var hour = numbers.firstOrNull()
            var minute = numbers.getOrNull(1) ?: 0
            if (hour != null && hour >= 100) { minute = hour % 100; hour /= 100 }
            if (hour != null && hour < 12 && has("pm|p m|yamma|dare")) hour += 12
            return Command.Alarm(hour?.takeIf { it < 24 }, minute.coerceIn(0, 59))
        }
        if (has("volume up|increase volume|kara sauti|kara murya")) return Command.Volume(true)
        if (has("volume down|reduce volume|rage sauti|rage murya")) return Command.Volume(false)
        if (has("next song|next music|waka ta gaba")) return Command.Media("next")
        if (has("pause|stop music|tsayar da waka|kashe waka")) return Command.Media("pause")
        if (has("play music|play song|kunna waka")) return Command.Media("play")
        if (has("camera|kyamara|kamara")) return Command.Camera
        if (has("wifi|wi fi")) return Command.Network(true)
        if (has("kunna data|kashe data|mobile data|turn on data|turn off data")) {
            return Command.Network(false)
        }
        rest("navigate to|take me to|directions to|kai ni|nuna min hanyar")?.let {
            return Command.Navigate(it)
        }
        rest("send (?:a )?(?:message|sms) to|message|text|tura (?:sako|sakon) (?:zuwa|ga|wa)")?.let {
            return Command.Message(it)
        }
        rest("search for|search|google|bincika|nemo")?.let { return Command.Search(it) }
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
