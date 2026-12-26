package fr.nix.agribot.core.bot

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class BucketMovesTest {
    @Test
    fun `entame la seule pile`() {
        assertEquals(MovePlan(emptyList(), SlotStack(80, 15)), planMove(listOf(SlotStack(80, 16)), amount = 15))
    }

    @Test
    fun `garde de preference les seaux de la barre d'objets`() {
        val plan = planMove(listOf(SlotStack(81, 1), SlotStack(30, 16)), amount = 16)
        assertEquals(listOf(30), plan.whole)
        assertNull(plan.partial)
    }

    @Test
    fun `deplace exactement le nombre demande`() {
        for (first in 1..16) for (second in 0..16) for (amount in 0..first + second) {
            val stacks = listOf(SlotStack(40, first), SlotStack(85, second)).filter { it.count > 0 }
            val plan = planMove(stacks, amount)
            val moved = plan.whole.sumOf { slot -> stacks.first { it.slot == slot }.count } + (plan.partial?.count ?: 0)
            assertEquals(amount, moved, "$first + $second, $amount à déplacer")
        }
    }

    @Test
    fun `ne deplace rien s'il n'y a rien a deplacer`() {
        assertEquals(MovePlan(emptyList(), null), planMove(listOf(SlotStack(80, 1)), amount = 0))
        assertEquals(MovePlan(emptyList(), null), planMove(emptyList(), amount = 5))
    }
}
