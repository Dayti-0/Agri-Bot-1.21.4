package fr.nix.agribot.bucket

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BucketDepositPlanTest {
    private fun stacks(vararg counts: Int) = counts.mapIndexed { index, count -> BucketStack(54 + index, count) }

    /** Nombre de seaux restants une fois le plan applique */
    private fun kept(stacks: List<BucketStack>, plan: BucketDepositPlan): Int =
        stacks.filter { it.slotIndex !in plan.wholeStacks }.sumOf { it.count } - (plan.partialStack?.count ?: 0)

    @Test
    fun `une seule pile de seaux vides est entamee`() {
        val plan = BucketDepositPlan.create(stacks(16), toKeep = 1)
        assertEquals(BucketDepositPlan(emptyList(), BucketStack(54, 15)), plan)
    }

    @Test
    fun `des seaux d'eau separes sont deposes un par un`() {
        val stacks = stacks(*IntArray(16) { 1 })
        val plan = BucketDepositPlan.create(stacks, toKeep = 1)
        assertEquals(15, plan.wholeStacks.size)
        assertEquals(null, plan.partialStack)
        assertEquals(1, kept(stacks, plan))
    }

    @Test
    fun `il reste toujours le bon nombre de seaux`() {
        for (stacks in listOf(stacks(16, 16), stacks(5, 1, 10), stacks(1, 16), stacks(3, 3), stacks(2))) {
            assertEquals(1, kept(stacks, BucketDepositPlan.create(stacks, toKeep = 1)))
        }
    }

    @Test
    fun `le seau garde est dans la hotbar`() {
        // Slot 27 = inventaire principal, slot 54 = hotbar
        val stacks = listOf(BucketStack(27, 1), BucketStack(54, 16))
        assertEquals(BucketDepositPlan(listOf(27), BucketStack(54, 15)), BucketDepositPlan.create(stacks, toKeep = 1))
    }

    @Test
    fun `rien a deposer`() {
        val empty = BucketDepositPlan(emptyList(), null)
        assertEquals(empty, BucketDepositPlan.create(stacks(1), toKeep = 1))
        assertEquals(empty, BucketDepositPlan.create(stacks(), toKeep = 1))
    }
}
