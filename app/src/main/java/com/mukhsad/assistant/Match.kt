package com.mukhsad.assistant

// Finds the closest name, because the engine rarely hears a name exactly as written
object Match {
    private val digitWords = listOf("zero", "one", "two", "three", "four", "five", "six",
        "seven", "eight", "nine")
    private val aliases = mapOf("whatsapp" to "whats app", "whats app" to "whats app",
        "youtube" to "you tube", "you tube" to "you tube", "gmail" to "g mail",
        "tik tok" to "tick tock", "tiktok" to "tick tock", "snapchat" to "snap chat",
        "opay" to "oh pay", "o pay" to "oh pay", "chatgpt" to "chat g p t",
        "chat gpt" to "chat g p t", "github" to "git hub", "git hub" to "git hub")

    // The way a label is likely to be said: "MetaTrader 5" becomes "meta trader five"
    fun spoken(label: String): String {
        val words = label.replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replace(Regex("([A-Za-z])([0-9])"), "$1 $2")
            .split(" ").joinToString(" ") { word ->
                if (word.length in 2..3 && word.all { it.isUpperCase() }) {
                    word.toList().joinToString(" ")
                } else word
            }
        var out = CommandParser.normalize(words)
        aliases[CommandParser.normalize(label)]?.let { return it }
        aliases[out]?.let { return it }
        digitWords.forEachIndexed { i, name -> out = out.replace("$i", " $name ") }
        return out.replace(Regex(" +"), " ").trim()
    }

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) {
                val change = if (a[i - 1] == b[j - 1]) 0 else 1
                next[j] = minOf(next[j - 1] + 1, row[j] + 1, row[j - 1] + change)
            }
            row = next
        }
        return row[b.length]
    }

    private fun ratio(a: String, b: String) =
        if (a.isEmpty() || b.isEmpty()) 0.0
        else 1.0 - distance(a, b).toDouble() / maxOf(a.length, b.length)

    // Rough sound of a word: spelling differences and most vowels are dropped
    private fun sound(s: String): String {
        val t = s.replace(" ", "").replace("ph", "f").replace("ck", "k").replace('c', 'k')
            .replace('q', 'k').replace('z', 's')
        if (t.isEmpty()) return t
        return (t.take(1) + t.drop(1).filter { it !in "aeiouhwy" })
            .replace(Regex("(.)\\1+"), "$1")
    }

    fun score(wanted: String, name: String): Double {
        val a = wanted.replace(" ", "")
        val b = name.replace(" ", "")
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (" $name ".contains(" $wanted ")) return 0.95
        if (a.length >= 4 && b.contains(a)) return 0.9
        var best = ratio(a, b)
        name.split(" ").forEach { if (it.length >= 3) best = maxOf(best, ratio(a, it) * 0.92) }
        val sa = sound(wanted)
        if (sa.length >= 3) best = maxOf(best, ratio(sa, sound(name)) * 0.85)
        return best
    }

    fun <T> best(wanted: String, items: List<T>, least: Double, names: (T) -> List<String>): T? {
        var found: T? = null
        var top = 0.0
        for (item in items) {
            val s = names(item).maxOfOrNull { score(wanted, it) } ?: 0.0
            if (s > top) { top = s; found = item }
        }
        return if (top >= least) found else null
    }
}
