package fr.nix.agribot.core.game

import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sqrt

/** Position dans le monde. */
data class Position(val x: Double, val y: Double, val z: Double) {
    fun distanceTo(other: Position): Double {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** Distance vue du dessus */
    fun flatDistanceTo(other: Position): Double = hypot(x - other.x, z - other.z)

    fun up(height: Double) = copy(y = y + height)

    /** Bloc où se trouvent les pieds d'un joueur placé ici, à un arrondi près */
    val spot: Spot get() = Spot(floor(x).toInt(), floor(y + ROUNDING).toInt(), floor(z).toInt())

    private companion object {
        const val ROUNDING = 0.01
    }
}
