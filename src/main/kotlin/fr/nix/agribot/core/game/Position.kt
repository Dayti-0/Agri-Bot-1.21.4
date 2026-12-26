package fr.nix.agribot.core.game

import kotlin.math.sqrt

/** Position dans le monde. */
data class Position(val x: Double, val y: Double, val z: Double) {
    fun distanceTo(other: Position): Double {
        val dx = x - other.x
        val dy = y - other.y
        val dz = z - other.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}
