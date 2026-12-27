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
 * @param careful Garder ses distances avec les murs et les trous
 * @param blocked Cases où le joueur a déjà été arrêté, sans que le jeu montre par quoi
 */
internal class Ground(private val terrain: Terrain, private val overPots: Boolean, careful: Boolean, blocked: Set<Spot> = emptySet()) {
    private data class Query(val x: Long, val y: Long, val z: Long, val reach: Double)

    private val half = Body.HALF_WIDTH + if (careful) 0.05 else 0.0

    /** Un joueur tient au bord d'un trou, mais ne marche pas parfaitement droit : garder du sol presque sous son milieu */
    private val footing = if (careful) 0.1 else Body.HALF_WIDTH
    private val known = HashMap<Query, Double?>()
    private val dangers = HashMap<Position, Boolean>()
    private val walls = blocked.map { Obstacle(Box(it.x + 0.3, it.y - 1.0, it.z + 0.3, it.x + 0.7, it.y + 2.0, it.z + 0.7), Obstacle.Kind.HARMFUL) }

    /**
     * Hauteur des pieds d'un joueur qui arrive en ([x], [z]).
     * @param from Hauteur de ses pieds juste avant
     * @param reach Ce qu'il peut monter ou descendre
     * @return null s'il ne peut pas s'y tenir
     */
    private fun height(x: Double, z: Double, from: Double, reach: Double): Double? {
        val query = Query(Math.round(x * 100), Math.round(from * 100), Math.round(z * 100), reach)
        if (query !in known) known[query] = findHeight(x, z, from, reach)
        return known[query]
    }

    private fun findHeight(x: Double, z: Double, from: Double, reach: Double): Double? {
        val zone = column(x, z, from - reach - CONTACT, from + reach + Body.HEIGHT)
        val obstacles = terrain.obstacles(zone).filter { it.box.overlaps(zone) } + walls
        val floors = obstacles.filter { it.kind == Obstacle.Kind.SOLID || it.kind == Obstacle.Kind.POT && overPots }
            .map { it.box }.filter { it.maxY >= from - reach && it.maxY <= from + reach }
        val middle = column(x, z, zone.minY, zone.maxY, footing)
        if (floors.none { it.overlaps(middle) }) return null
        // Il descend une fois au-dessus : la place doit être libre depuis la hauteur d'où il vient
        return floors.map { it.maxY }.sortedDescending()
            .firstOrNull { top -> obstacles.none { it.box.overlaps(column(x, z, top, maxOf(top, from) + Body.HEIGHT)) } }
    }

    private fun column(x: Double, z: Double, bottom: Double, top: Double, half: Double = this.half) =
        Box(x - half, bottom, z - half, x + half, top, z + half)

    /** Un faux pas suffirait pour se blesser, ou pour tomber dans la lave */
    fun isNearHarm(place: Position): Boolean = dangers.getOrPut(place) {
        val zone = column(place.x, place.z, place.y - 1, place.y + Body.HEIGHT, Body.HALF_WIDTH + SAFE_DISTANCE)
        terrain.obstacles(zone).any { it.kind == Obstacle.Kind.HARMFUL && it.box.overlaps(zone) }
    }

    /**
     * Marche en ligne droite, sans sauter.
     * @param safely Refuser aussi de passer trop près de ce qui blesse
     * @return l'arrivée, ou null si quelque chose barre la route
     */
    fun walk(from: Position, x: Double, z: Double, safely: Boolean = false): Position? {
        val steps = ceil(from.flatDistanceTo(Position(x, 0.0, z)) / SAMPLE).toInt()
        var place = from
        for (step in 1..steps) {
            val part = step.toDouble() / steps
            val nextX = from.x + (x - from.x) * part
            val nextZ = from.z + (z - from.z) * part
            place = Position(nextX, height(nextX, nextZ, place.y, Body.STEP) ?: return null, nextZ)
            if (safely && isNearHarm(place)) return null
        }
        return Position(x, place.y, z)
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

        /** Au milieu d'une case voisine de la lave, le joueur n'en est qu'à 0,2 bloc */
        const val SAFE_DISTANCE = 0.25
    }
}
