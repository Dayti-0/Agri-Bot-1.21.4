package fr.nix.agribot.core.walk

import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.Terrain
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.floor

/**
 * Point d'un chemin.
 * @param isRisky De quoi se blesser est tout près
 */
internal data class Waypoint(val place: Position, val isRisky: Boolean)

/**
 * Trouve un chemin à pied : d'abord de case en case, puis en lignes droites.
 *
 * @param overPots Marcher aussi sur les pots de fleurs, au lieu de les contourner
 * @param blocked Cases à éviter
 * @param rest Appelée de temps en temps : une longue recherche ne doit pas figer le jeu
 */
internal class PathFinder(terrain: Terrain, overPots: Boolean, private val blocked: Set<Spot>, private val rest: suspend () -> Unit) {
    private class Step(val place: Position, val previous: Step?, val cost: Double, val estimate: Double)

    private val ground = Ground(terrain, overPots, careful = true, blocked)

    /** Au départ, le joueur est peut-être collé à un mur, ou au bord d'un trou */
    private val departure = Ground(terrain, overPots = true, careful = false)

    /**
     * @param distance Distance qui reste, au moins, depuis un endroit
     * @return les points où passer, ou null s'il n'y a pas de chemin
     */
    suspend fun find(start: Position, distance: (Position) -> Double, isArrival: (Position) -> Boolean): List<Waypoint>? {
        val open = PriorityQueue<Step>(compareBy { it.estimate })
        val costs = HashMap<Spot, Double>()
        fun open(place: Position, previous: Step?, length: Double) {
            val spot = place.spot
            val cost = length + if (ground.isNearHarm(place)) HARM_COST else 0.0
            if (spot in blocked || cost >= (costs[spot] ?: Double.MAX_VALUE)) return
            costs[spot] = cost
            open.add(Step(place, previous, cost, cost + distance(place)))
        }

        for (dx in -1..1) for (dz in -1..1) {
            val entry = departure.walk(start, floor(start.x) + dx + 0.5, floor(start.z) + dz + 0.5) ?: continue
            open(entry, null, start.flatDistanceTo(entry))
        }
        var explored = 0
        while (true) {
            val step = open.poll() ?: return null
            // Un chemin plus court vers cette case a été trouvé entre-temps
            if (step.cost > costs.getValue(step.place.spot)) continue
            if (isArrival(step.place)) return shorten(start, generateSequence(step) { it.previous }.map { it.place }.toList().asReversed())
            if (++explored == MAX_CELLS) return null
            if (explored % CELLS_PER_TICK == 0) rest()
            for ((dx, dz) in DIRECTIONS) {
                val x = step.place.x + dx
                val z = step.place.z + dz
                val walked = ground.walk(step.place, x, z)
                val next = walked ?: (if (dx == 0 || dz == 0) ground.jump(step.place, x, z) else null) ?: continue
                // Accroupi, le joueur ne descend pas une marche. Debout, il irait trop loin.
                if (walked == null && next.y < step.place.y && ground.isNearHarm(next)) continue
                open(next, step, step.cost + step.place.flatDistanceTo(next) + if (walked == null) JUMP_COST else 0.0)
            }
        }
    }

    /** Coupe au plus court entre les cases du chemin, sauf près de ce qui blesse */
    private fun shorten(start: Position, cells: List<Position>): List<Waypoint> {
        val path = mutableListOf<Waypoint>()
        var from = start
        var index = 0
        while (index < cells.size) {
            while (index + 1 < cells.size && isStraight(from, cells[index + 1])) index++
            from = cells[index++]
            path.add(Waypoint(from, ground.isNearHarm(from)))
        }
        return path
    }

    private fun isStraight(from: Position, to: Position): Boolean =
        ground.walk(from, to.x, to.z, safely = true).let { it != null && abs(it.y - to.y) < 0.1 }

    private companion object {
        /** Assez pour une quarantaine de blocs autour du joueur */
        const val MAX_CELLS = 5000
        const val CELLS_PER_TICK = 100

        /** Un détour de quelques pas vaut mieux qu'un saut */
        const val JUMP_COST = 3.0

        /** Longer la lave ou un feu seulement s'il n'y a presque pas d'autre chemin */
        const val HARM_COST = 6.0

        val DIRECTIONS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
    }
}
