package fr.nix.agribot.core.time

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class DailyWindowTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val restart = DailyWindow(5 * 60 + 40, 6 * 60 + 40)

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(paris).toInstant()

    @Test
    fun `trouve l'occurrence en cours`() {
        assertNull(restart.currentAt(at("2026-03-10T05:39:59"), paris))
        assertEquals(at("2026-03-10T06:40"), restart.currentAt(at("2026-03-10T05:40"), paris)?.end)
        assertNull(restart.currentAt(at("2026-03-10T06:40"), paris))
    }

    @Test
    fun `trouve la prochaine occurrence, le lendemain si besoin`() {
        assertEquals(at("2026-03-10T05:40"), restart.currentOrNext(at("2026-03-10T01:00"), paris)?.start)
        assertEquals(at("2026-03-11T05:40"), restart.currentOrNext(at("2026-03-10T07:00"), paris)?.start)
        assertNull(DailyWindow.NEVER.currentOrNext(at("2026-03-10T07:00"), paris))
    }

    @Test
    fun `une plage peut passer minuit`() {
        val night = DailyWindow(23 * 60, 60)
        assertEquals(at("2026-03-11T01:00"), night.currentAt(at("2026-03-10T23:30"), paris)?.end)
        assertEquals(at("2026-03-10T23:00"), night.currentAt(at("2026-03-11T00:30"), paris)?.start)
        assertNull(night.currentAt(at("2026-03-11T01:00"), paris))
    }

    @Test
    fun `rien ne pousse pendant le redemarrage`() {
        fun end(start: String, hours: Long, pause: DailyWindow = restart) = growthEnd(at(start), Duration.ofHours(hours), pause, paris)
        assertEquals(at("2026-03-10T16:00"), end("2026-03-10T14:00", 2))
        assertEquals(at("2026-03-10T07:40"), end("2026-03-10T04:40", 2))
        assertEquals(at("2026-03-10T05:40"), end("2026-03-10T03:40", 2))
        assertEquals(at("2026-03-10T08:40"), end("2026-03-10T06:00", 2))
        assertEquals(at("2026-03-12T16:00"), end("2026-03-10T14:00", 48))
        assertEquals(at("2026-03-10T06:40"), end("2026-03-10T04:40", 2, DailyWindow.NEVER))
    }

    @Test
    fun `les durees restent justes les nuits de changement d'heure`() {
        // Le 29 mars 2026, 2 h devient 3 h : la nuit dure une heure de moins
        assertEquals(at("2026-03-29T05:00"), growthEnd(at("2026-03-29T00:00"), Duration.ofHours(4), restart, paris))
        // Le 25 octobre 2026, 3 h redevient 2 h
        assertEquals(at("2026-10-25T03:00"), growthEnd(at("2026-10-25T00:00"), Duration.ofHours(4), restart, paris))
    }
}
