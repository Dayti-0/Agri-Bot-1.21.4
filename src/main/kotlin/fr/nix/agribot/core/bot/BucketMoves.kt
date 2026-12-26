package fr.nix.agribot.core.bot

/** Une pile de seaux dans un menu. */
data class SlotStack(val slot: Int, val count: Int)

/**
 * Comment déplacer un nombre exact de seaux : des piles entières, puis une partie d'une dernière pile.
 * @param partial Pile à entamer et nombre de seaux à y prendre
 */
data class MovePlan(val whole: List<Int>, val partial: SlotStack?)

/**
 * Choisit les piles à déplacer, dans l'ordre des cases.
 * Dans un menu, l'inventaire vient avant la barre d'objets : les seaux gardés restent donc sous la main.
 */
fun planMove(stacks: List<SlotStack>, amount: Int): MovePlan {
    var remaining = amount
    val whole = mutableListOf<Int>()
    for (stack in stacks.sortedBy { it.slot }) {
        if (remaining <= 0) break
        if (stack.count > remaining) return MovePlan(whole, SlotStack(stack.slot, remaining))
        whole.add(stack.slot)
        remaining -= stack.count
    }
    return MovePlan(whole, null)
}
