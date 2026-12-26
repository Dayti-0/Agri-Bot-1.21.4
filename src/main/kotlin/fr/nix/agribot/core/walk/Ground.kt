package fr.nix.agribot.core.walk

import fr.nix.agribot.core.game.Box
import fr.nix.agribot.core.game.Obstacle
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.Terrain
import kotlin.math.ceil

/** Mesures du joueur et de ce qu'il franchit, celles du jeu. */
internal object Body {
    const val HALF_WIDTH = 0.3
    const val HEIGHT = 1.8
    const val EYES = 1.62
    const val CROUCHED_EYES = 1.27

    /** Marche montée sans sauter */
    const val STEP = 0.6

    /** Un saut monte à 1,25 bloc */
    const val JUMP = 1.2
}

/**
 * Le sol, pour un joueur qui marche.
 *
 * @param overPots Marcher aussi sur les pots de fleurs, au lieu de les contourner
 * @param margin Place laissée entre le joueur et les murs
 * @param blocked Cases où le joueur a déjà été arrêté, sans que le jeu montre par quoi
 */
internal class Ground(private val terrain: Terrain, private val overPots: Boolean, margin: Double, blocked: Set<Spot> = emptySet()) {
    private data class Query(val x: Long, val y: Long, val z: Long, val reach: Double)

    private val half = Body.HALF_WIDTH + margin
    private val known = HashMap<Query, Double?>()
    private val walls = blocked.map { Obstacle(Box(it.x + 0.3, it.y - 1.0, it.z + 0.3, it.x + 0.7, it.y + 2.0, it.z + 0.7), Obstacle.Kind.HARMFUL) }

    /**
     * Hauteur des pieds d'un joueur qui arrive en ([x], [z]).
     * @param from Hauteur de ses pieds juste avant
     * @param reach Ce qu'il peut monter ou descendre
     * @return null s'il ne peut pas s'y tenir
     */
    private fun height(x: Double, z: Double, from: Double, reach: Double): Double? =
        known.getOrPut(Query(Math.round(x * 100), Math.round(from * 100), Math.round(z * 100), reach)) {
            val obstacles = terrain.obstacles(column(x, z, from - reach - CONTACT, from + reach + Body.HEIGHT)) + walls
            obstacles.filter { it.kind == Obstacle.Kind.SOLID || it.kind == Obstacle.Kind.POT && overPots }
                .map { it.box.maxY }
                .filter { it >= from - reach && it <= from + reach }
                .sortedDescending()
                // Il descend une fois au-dessus : la place doit être libre depuis la hauteur d'où il vient
                .firstOrNull { top -> obstacles.none { it.box.overlaps(column(x, z, top, maxOf(top, from) + Body.HEIGHT)) } }
        }

    private fun column(x: Double, z: Double, bottom: Double, top: Double) = Box(x - half, bottom, z - half, x + half, top, z + half)

    /** Marche en ligne droite, sans sauter. @return l'arrivée, ou null si quelque chose barre la route */
    fun walk(from: Position, x: Double, z: Double): Position? {
        val steps = ceil(from.flatDistanceTo(Position(x, 0.0, z)) / SAMPLE).toInt()
        var y = from.y
        for (step in 1..steps) {
            val part = step.toDouble() / steps
            y = height(from.x + (x - from.x) * part, from.z + (z - from.z) * part, y, Body.STEP) ?: return null
        }
        return Position(x, y, z)
    }

    /** Monte d'un bloc en sautant, ou en descend. @return l'arrivée, ou null si c'est impossible */
    fun jump(from: Position, x: Double, z: Double): Position? {
        val y = height(x, z, from.y, Body.JUMP) ?: return null
        // De la place au-dessus de la tête pour sauter
        val jumping = column(from.x, from.z, from.y, y + Body.HEIGHT)
        if (y > from.y && terrain.obstacles(jumping).any { it.box.overlaps(jumping) }) return null
        return Position(x, y, z)
    }

    private companion object {
        /** Distance entre deux points vérifiés, plus courte que la largeur du joueur : aucun mur ne passe entre les deux */
        const val SAMPLE = 0.25

        /** Pour trouver aussi un sol exactement à la limite */
        const val CONTACT = 0.01
    }
}
