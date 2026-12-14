package com.mukhsad.assistant

import java.util.Locale
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sqrt

// Common maths and physics sums, solved on the phone
object Science {
    private fun tidy(x: Double) =
        if (x % 1.0 == 0.0) x.toLong().toString() else String.format(Locale.US, "%.2f", x)

    fun solve(text: String): String? {
        val n = Regex("\\d+").findAll(text).map { it.value.toDouble() }.toList()
        fun has(p: String) = Regex("\\b($p)\\b").containsMatchIn(text)
        if (n.size == 1) return when {
            has("square root") -> tidy(sqrt(n[0]))
            has("squared") -> tidy(n[0] * n[0])
            has("cubed") -> tidy(n[0].pow(3))
            has("area of (a )?circle") -> tidy(PI * n[0] * n[0])
            else -> null
        }
        if (n.size < 2) return null
        val (a, b) = n
        return when {
            has("to the power( of)?") -> tidy(a.pow(b))
            has("kinetic energy") -> "${tidy(0.5 * a * b * b)} joules"
            has("potential energy") -> "${tidy(a * 9.8 * b)} joules"
            has("momentum") -> "${tidy(a * b)} kilogram metres per second"
            has("speed|velocity") && b != 0.0 -> "${tidy(a / b)} metres per second"
            has("acceleration") && has("force") -> "${tidy(a * b)} newtons"
            has("voltage") && has("current") && has("resistance") -> null
            has("voltage") && has("power") -> "${tidy(a * b)} watts"
            has("current") && has("resistance") && !has("voltage") -> "${tidy(a * b)} volts"
            has("voltage") && has("resistance") && b != 0.0 -> "${tidy(a / b)} amps"
            has("voltage") && has("current") && b != 0.0 -> "${tidy(a / b)} ohms"
            has("area of (a )?rectangle") -> tidy(a * b)
            else -> null
        }
    }
}
