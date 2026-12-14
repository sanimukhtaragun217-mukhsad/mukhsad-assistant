package com.mukhsad.assistant

import java.util.Calendar
import kotlin.math.*

// Prayer times worked out on the phone (Muslim World League angles, standard Asr)
object Prayer {
    val cities = linkedMapOf("Zaria" to (11.0855 to 7.7199), "Kaduna" to (10.5105 to 7.4165),
        "Kano" to (12.0022 to 8.5920), "Abuja" to (9.0765 to 7.3986), "Lagos" to (6.5244 to 3.3792),
        "Sokoto" to (13.0059 to 5.2476), "Katsina" to (12.9908 to 7.6018),
        "Maiduguri" to (11.8311 to 13.1510), "Jos" to (9.8965 to 8.8583))
    val names = listOf("Fajr" to "Asuba", "Dhuhr" to "Azahar", "Asr" to "La'asar",
        "Maghrib" to "Magariba", "Isha" to "Isha'i")

    private fun rad(d: Double) = d * PI / 180
    private fun deg(r: Double) = r * 180 / PI
    private fun fix(x: Double, m: Double) = ((x % m) + m) % m

    // Five times as minutes after midnight, Nigeria time (UTC+1)
    fun times(year: Int, month: Int, day: Int, lat: Double, lng: Double): List<Int> {
        val y = if (month <= 2) year - 1 else year
        val m = if (month <= 2) month + 12 else month
        val jd = floor(365.25 * (y + 4716)) + floor(30.6001 * (m + 1)) + day +
            (2 - y / 100 + y / 400) - 1524.5 + 0.5
        val d = jd - 2451545.0
        val g = rad(fix(357.529 + 0.98560028 * d, 360.0))
        val q = fix(280.459 + 0.98564736 * d, 360.0)
        val l = rad(fix(q + 1.915 * sin(g) + 0.020 * sin(2 * g), 360.0))
        val e = rad(23.439 - 0.00000036 * d)
        val ascension = fix(deg(atan2(cos(e) * sin(l), cos(l))) / 15, 24.0)
        val decl = asin(sin(e) * sin(l))
        val equation = fix(q / 15 - ascension + 12, 24.0) - 12
        val noon = 12 + 1 - lng / 15 - equation
        fun arc(altitude: Double) = deg(acos((sin(rad(altitude)) - sin(rad(lat)) * sin(decl)) /
            (cos(rad(lat)) * cos(decl)))) / 15
        val asr = deg(atan(1 / (1 + tan(abs(rad(lat) - decl)))))
        return listOf(noon - arc(-18.0), noon + 1.0 / 60, noon + arc(asr), noon + arc(-0.833),
            noon + arc(-17.0)).map { (it * 60).roundToInt() }
    }

    fun today(city: String, now: Calendar = Calendar.getInstance()): List<Int> {
        val place = cities[city] ?: cities.getValue("Zaria")
        return times(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1,
            now.get(Calendar.DAY_OF_MONTH), place.first, place.second)
    }

    fun clock(minutes: Int): String {
        val hour = (minutes / 60) % 12
        return "${if (hour == 0) 12 else hour}:${(minutes % 60).toString().padStart(2, '0')} " +
            if (minutes < 720) "AM" else "PM"
    }

    fun describe(city: String, onlyNext: Boolean, hausa: Boolean): String {
        val list = today(city)
        val now = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        fun line(i: Int) = "${if (hausa) names[i].second else names[i].first} ${clock(list[i])}"
        if (onlyNext) {
            val next = list.indexOfFirst { it > now }.let { if (it < 0) 0 else it }
            return if (hausa) "Sallah ta gaba: ${line(next)}." else "Next prayer: ${line(next)}."
        }
        val all = list.indices.joinToString(", ") { line(it) }
        return if (hausa) "Lokutan sallah a $city: $all." else "Prayer times in $city: $all."
    }
}
