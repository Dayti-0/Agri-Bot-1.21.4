package fr.nix.agribot.bucket

/**
 * Pile de seaux dans l'inventaire du joueur (slot du menu ouvert et quantite).
 */
data class BucketStack(val slotIndex: Int, val count: Int)

/**
 * Facon de deposer des seaux dans un coffre.
 *
 * @param wholeStacks Slots a deposer en entier (shift+clic)
 * @param partialStack Pile a entamer: son slot et le nombre de seaux a en deposer, ou null
 */
data class BucketDepositPlan(val wholeStacks: List<Int>, val partialStack: BucketStack?) {
    companion object {
        /**
         * Choisit les piles a deposer pour garder exactement toKeep seaux.
         * Les slots de la hotbar viennent apres ceux de l'inventaire: ils sont deposes en dernier,
         * et les seaux gardes restent dans la hotbar, la ou le bot les cherche.
         */
        fun create(stacks: List<BucketStack>, toKeep: Int): BucketDepositPlan {
            var remaining = stacks.sumOf { it.count } - toKeep
            val wholeStacks = mutableListOf<Int>()

            for (stack in stacks.sortedBy { it.slotIndex }) {
                if (remaining <= 0) break
                if (stack.count > remaining) {
                    return BucketDepositPlan(wholeStacks, BucketStack(stack.slotIndex, remaining))
                }
                wholeStacks.add(stack.slotIndex)
                remaining -= stack.count
            }
            return BucketDepositPlan(wholeStacks, null)
        }
    }
}
