package fr.nix.agribot.core.time

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneOffset

class TimeTextTest {
    @Test
    fun `durees lisibles`() {
        assertEquals("40 min", TimeText.minutes(40))
        assertEquals("1h", TimeText.minutes(60))
        assertEquals("5h34", TimeText.minutes(334))
        assertEquals("1h05", TimeText.minutes(65))
        assertEquals("< 1 min", TimeText.rough(40))
        assertEquals("2h05", TimeText.rough(7530))
    }

    @Test
    fun `comptes a rebours`() {
        assertEquals("2h05m30s", TimeText.countdown(7530))
        assertEquals("5m12s", TimeText.countdown(312))
        assertEquals("9s", TimeText.countdown(9))
        assertEquals("0s", TimeText.countdown(-3))
    }

    @Test
    fun `heures affichees et tapees`() {
        assertEquals("05:40", TimeText.clock(340))
        assertEquals("14:05", TimeText.clock(Instant.parse("2026-03-10T14:05:59Z"), ZoneOffset.UTC))
        assertEquals(340, TimeText.parseClock("5:40"))
        assertEquals(340, TimeText.parseClock(" 05h40 "))
        assertEquals(300, TimeText.parseClock("5h"))
        assertEquals(300, TimeText.parseClock("5"))
        assertEquals(0, TimeText.parseClock("00:00"))
        for (text in listOf("", "24:00", "5:60", "abc", "5:40:10", "-5")) assertNull(TimeText.parseClock(text), text)
    }
}
