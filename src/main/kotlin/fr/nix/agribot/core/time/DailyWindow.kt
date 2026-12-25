package fr.nix.agribot.core.time

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Plage horaire qui revient chaque jour, en minutes depuis minuit (fin non comprise).
 * Elle peut passer minuit ; un début égal à la fin veut dire « jamais ».
 */
data class DailyWindow(val startMinute: Int, val endMinute: Int) {
    /** Une occurrence précise de la plage */
    data class Occurrence(val start: Instant, val end: Instant) {
        operator fun contains(instant: Instant): Boolean = instant >= start && instant < end
    }

    val isEmpty: Boolean get() = startMinute == endMinute

    /** Occurrence en cours à cet instant, ou null en dehors de la plage */
    fun currentAt(instant: Instant, zone: ZoneId): Occurrence? =
        currentOrNext(instant, zone)?.takeIf { instant in it }

    /** Première occurrence qui n'est pas finie à cet instant, ou null si la plage est vide */
    fun currentOrNext(instant: Instant, zone: ZoneId): Occurrence? {
        if (isEmpty) return null
        val today = instant.atZone(zone).toLocalDate()
        return (-1L..2L).asSequence()
            .map { occurrenceOn(today.plusDays(it), zone) }
            .first { it.end > instant }
    }

    private fun occurrenceOn(day: LocalDate, zone: ZoneId): Occurrence {
        val endDay = if (endMinute > startMinute) day else day.plusDays(1)
        return Occurrence(at(day, startMinute, zone), at(endDay, endMinute, zone))
    }

    // Passer par l'heure locale garde des durées justes les jours de changement d'heure
    private fun at(day: LocalDate, minute: Int, zone: ZoneId): Instant =
        day.atTime(minute / 60, minute % 60).atZone(zone).toInstant()

    companion object {
        val NEVER = DailyWindow(0, 0)
    }
}

/**
 * Heure de fin d'une pousse commencée à [start] : rien ne pousse pendant [pause]
 * (le redémarrage quotidien du serveur).
 */
fun growthEnd(start: Instant, growth: Duration, pause: DailyWindow, zone: ZoneId): Instant {
    var cursor = start
    var remaining = growth
    while (true) {
        val stop = pause.currentOrNext(cursor, zone) ?: return cursor + remaining
        if (cursor < stop.start) {
            val available = Duration.between(cursor, stop.start)
            if (remaining <= available) return cursor + remaining
            remaining -= available
        }
        cursor = stop.end
    }
}
