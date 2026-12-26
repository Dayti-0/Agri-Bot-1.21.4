package fr.nix.agribot.core.bot

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RetryPolicyTest {
    @Test
    fun `les connexions attendent de plus en plus longtemps jusqu'a cinq minutes`() {
        assertEquals(listOf(5, 5, 10, 20, 40, 80, 160, 300, 300), (0..8).map(RetryPolicy::connectionDelaySeconds))
        assertEquals(300, RetryPolicy.connectionDelaySeconds(10_000))
    }

    @Test
    fun `les erreurs attendent de plus en plus longtemps jusqu'a dix minutes`() {
        assertEquals(listOf(30, 60, 120, 240, 480, 600, 600), (1..7).map { RetryPolicy.errorDelaySeconds(30, it) })
    }

    @Test
    fun `une premiere attente plus longue que la limite est respectee`() {
        assertEquals(listOf(1200, 1200), (1..2).map { RetryPolicy.errorDelaySeconds(1200, it) })
    }
}
