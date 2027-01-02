package fr.nix.agribot.core.walk

import fr.nix.agribot.core.game.FlowerPot
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot

/** Milieu d'un pot de fleurs. Il est tout petit : 6 pixels de côté, posé au centre de son bloc. */
val Spot.potCenter: Position get() = Position(x + 0.5, y + 3 / 16.0, z + 0.5)

/** À peu près le milieu d'un coffre */
val Spot.chestCenter: Position get() = Position(x + 0.5, y + 0.45, z + 0.5)

/** Où regarder pour viser un pot : son milieu, ou son bord si quelque chose cache le bas */
val Spot.aimPoints: List<Position> get() = listOf(potCenter, Position(x + 0.5, y + 5.5 / 16, z + 0.5))

/**
 * Range les pots dans l'ordre de la promenade la plus courte à partir de [start].
 * Dans une ferme en U, elle commence à un bout du U et le suit jusqu'à l'autre.
 */
fun shortestWalk(start: Position, spots: List<Spot>): List<Spot> {
    if (spots.size < 2) return spots
    return spots.map { first -> improved(start, nearestFirst(first, spots - first)) }.minBy { length(start, it) }
}

/** Va toujours au plus proche */
private fun nearestFirst(first: Spot, others: List<Spot>): List<Spot> {
    val left = others.toMutableList()
    val walk = mutableListOf(first)
    while (left.isNotEmpty()) {
        val next = left.minBy { it.potCenter.distanceTo(walk.last().potCenter) }
        left.remove(next)
        walk.add(next)
    }
    return walk
}

/** Défait les croisements : parcourt un morceau à l'envers chaque fois que cela raccourcit la promenade */
private fun improved(start: Position, spots: List<Spot>): List<Spot> {
    val walk = spots.toMutableList()
    fun at(index: Int) = if (index < 0) start else walk[index].potCenter
    do {
        var changed = false
        for (first in 0 until walk.lastIndex) for (last in first + 1..walk.lastIndex) {
            val before = at(first - 1).distanceTo(at(first)) + if (last < walk.lastIndex) at(last).distanceTo(at(last + 1)) else 0.0
            val after = at(first - 1).distanceTo(at(last)) + if (last < walk.lastIndex) at(first).distanceTo(at(last + 1)) else 0.0
            if (after < before - 1e-9) {
                walk.subList(first, last + 1).reverse()
                changed = true
            }
        }
    } while (changed)
    return walk
}

private fun length(start: Position, spots: List<Spot>): Double {
    var from = start
    return spots.sumOf { spot -> from.distanceTo(spot.potCenter).also { from = spot.potCenter } }
}

/**
 * Pots qui forment un groupe avec ceux du home : le premier est tout près de [start], et chacun est voisin d'un autre.
 * Une autre ferme un peu plus loin n'en fait pas partie.
 */
fun neighbours(start: Position, pots: List<FlowerPot>): List<FlowerPot> {
    val (near, others) = pots.partition { it.spot.potCenter.distanceTo(start) <= HOME_DISTANCE }
    val group = near.toMutableList()
    val left = others.toMutableList()
    var index = 0
    while (index < group.size) {
        val center = group[index++].spot.potCenter
        val close = left.filter { it.spot.potCenter.distanceTo(center) <= NEIGHBOUR_DISTANCE }
        group.addAll(close)
        left.removeAll(close)
    }
    return group
}

/** Distance à laquelle un coffre se rejoint à pied depuis une station ou un home, en blocs */
const val CHEST_WALK = 24.0

private const val HOME_DISTANCE = 10.0
private const val NEIGHBOUR_DISTANCE = 6.0
