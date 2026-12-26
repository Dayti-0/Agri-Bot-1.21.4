package fr.nix.agribot.core.time

import java.time.Instant
import java.time.ZoneId

/** Durées et heures écrites pour le joueur. */
object TimeText {
    /** 334 -> "5h34", 60 -> "1h", 40 -> "40 min" */
    fun minutes(minutes: Int): String {
        val hours = minutes / 60
        val rest = minutes % 60
        return when {
            hours == 0 -> "$rest min"
            rest == 0 -> "${hours}h"
            else -> "${hours}h${pad(rest)}"
        }
    }

    /** Compte à rebours : 7530 s -> "2h05m30s", 312 s -> "5m12s", 9 s -> "9s" */
    fun countdown(seconds: Long): String {
        val total = seconds.coerceAtLeast(0)
        val hours = total / 3600
        val minutes = total % 3600 / 60
        val rest = total % 60
        return when {
            hours > 0 -> "${hours}h${pad(minutes)}m${pad(rest)}s"
            minutes > 0 -> "${minutes}m${pad(rest)}s"
            else -> "${rest}s"
        }
    }

    /** Durée arrondie, pour les textes où les secondes ne servent à rien : 7530 s -> "2h05", 40 s -> "< 1 min" */
    fun rough(seconds: Long): String {
        val minutes = (seconds.coerceAtLeast(0) / 60).toInt()
        return if (minutes == 0) "< 1 min" else minutes(minutes)
    }

    /** Heure locale : "14:05" */
    fun clock(instant: Instant, zone: ZoneId): String {
        val time = instant.atZone(zone)
        return "${pad(time.hour)}:${pad(time.minute)}"
    }

    /** Heure locale à la seconde près : "14:05:09" */
    fun preciseClock(instant: Instant, zone: ZoneId): String = "${clock(instant, zone)}:${pad(instant.atZone(zone).second)}"

    /** Jour : "26/12/2026" */
    fun date(instant: Instant, zone: ZoneId): String = "${day(instant, zone)}/${instant.atZone(zone).year}"

    /** Jour sans l'année : "26/12" */
    fun day(instant: Instant, zone: ZoneId): String {
        val date = instant.atZone(zone)
        return "${pad(date.dayOfMonth)}/${pad(date.monthValue)}"
    }

    /** Minute de la journée : 340 -> "05:40" */
    fun clock(minuteOfDay: Int): String = "${pad(minuteOfDay / 60)}:${pad(minuteOfDay % 60)}"

    /** Lit une heure tapée au clavier : "5:40", "05h40", "5h" ou "5". Null si ce n'est pas une heure. */
    fun parseClock(text: String): Int? {
        val match = CLOCK.matchEntire(text.trim().lowercase()) ?: return null
        val hours = match.groupValues[1].toInt()
        val minutes = match.groupValues[2].ifEmpty { "0" }.toInt()
        return if (hours in 0..23 && minutes in 0..59) hours * 60 + minutes else null
    }

    private val CLOCK = Regex("""(\d{1,2})\s*(?:[:h]\s*(\d{1,2})?)?""")

    private fun pad(value: Number): String = value.toString().padStart(2, '0')
}
