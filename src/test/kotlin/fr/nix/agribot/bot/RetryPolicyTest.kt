package fr.nix.agribot.bot

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RetryPolicyTest {
    @Test
    fun `le delai de connexion double puis plafonne a 5 minutes`() {
        val seconds = (0..8).map { RetryPolicy.connectionDelayTicks(it) / BotConstants.TICKS_PER_SECOND }
        assertEquals(listOf(5, 10, 20, 40, 80, 160, 300, 300, 300), seconds)
        assertEquals(300 * BotConstants.TICKS_PER_SECOND, RetryPolicy.connectionDelayTicks(1000))
    }

    @Test
    fun `le delai apres erreur double puis plafonne a 10 minutes`() {
        val seconds = (1..7).map { RetryPolicy.errorDelaySeconds(30, it) }
        assertEquals(listOf(30, 60, 120, 240, 480, 600, 600), seconds)
    }

    @Test
    fun `un delai configure plus long que le plafond est respecte`() {
        assertEquals(3600, RetryPolicy.errorDelaySeconds(3600, 1))
        assertEquals(3600, RetryPolicy.errorDelaySeconds(3600, 9))
    }

    @Test
    fun `une station est sautee apres trois echecs de suite`() {
        val failures = StationFailureTracker()
        assertFalse(failures.recordFailure(4))
        assertFalse(failures.recordFailure(4))
        assertTrue(failures.recordFailure(4))
    }

    @Test
    fun `les echecs repartent de zero sur une autre station ou apres un succes`() {
        val failures = StationFailureTracker()
        failures.recordFailure(0)
        failures.recordFailure(0)
        assertFalse(failures.recordFailure(1))
        assertFalse(failures.recordFailure(0))
        failures.recordFailure(0)
        failures.reset()
        assertFalse(failures.recordFailure(0))
    }

    @Test
    fun `une attente de deux heures ne deborde pas`() {
        assertEquals(144_000, BotConstants.msToTicks(2 * 60 * 60 * 1000))
    }
}
