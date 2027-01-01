package fr.nix.agribot.core.walk

import fr.nix.agribot.core.game.Spot
import kotlin.math.abs

/**
 * Plan de stations voisines, vues du dessus. Il ne fait que les calculs : les positions sont en pixels.
 *
 * @param width Place disponible
 * @param tileWidth Largeur d'une case assez grande pour un numéro. Des stations trop serrées ont des cases plus petites.
 */
class StationPlan(pots: List<Spot>, width: Int, tileWidth: Int, tileHeight: Int) {
    /** Coin d'une case, pour le pot de même rang dans la liste */
    data class Tile(val x: Int, val y: Int)

    val tiles: List<Tile>
    val tileWidth: Int
    val tileHeight: Int
    val height: Int

    /** Les cases ont la place pour un numéro */
    val hasNumbers: Boolean

    init {
        val columns = pots.maxOf { it.x } - pots.minOf { it.x }
        val rows = pots.maxOf { it.z } - pots.minOf { it.z }
        // Le nord en haut, sauf pour un groupe tout en hauteur : tourné d'un quart de tour, il prend moins de place
        val places = if (rows <= columns) pots.map { it.x - pots.minOf(Spot::x) to it.z - pots.minOf(Spot::z) }
        else pots.map { it.z - pots.minOf(Spot::z) to pots.maxOf(Spot::x) - it.x }
        val longest = maxOf(columns, rows)

        // Pixels par bloc : de quoi séparer les deux stations les plus proches, sans dépasser la largeur
        val pairs = places.flatMapIndexed { index, a -> places.drop(index + 1).map { b -> abs(a.first - b.first) to abs(a.second - b.second) } }
        fun needed(gap: Int, size: Int) = if (gap == 0) Int.MAX_VALUE else (size + GAP + gap - 1) / gap
        val wanted = pairs.maxOfOrNull { (x, y) -> minOf(needed(x, tileWidth), needed(y, tileHeight)) }?.coerceAtLeast(MIN_SCALE) ?: MIN_SCALE
        val possible = if (longest == 0) wanted else maxOf(1, (width - tileWidth) / longest)
        val scale = minOf(wanted, possible)
        hasNumbers = scale == wanted
        this.tileWidth = if (hasNumbers) tileWidth else (scale * (pairs.minOfOrNull { (x, y) -> maxOf(x, y) } ?: 1) - 1).coerceIn(3, tileHeight)
        this.tileHeight = if (hasNumbers) tileHeight else this.tileWidth

        val left = (width - longest * scale - this.tileWidth) / 2
        tiles = places.map { (x, y) -> Tile(left + x * scale, y * scale) }
        height = tiles.maxOf { it.y } + this.tileHeight
    }

    companion object {
        /** Écart entre deux cases */
        private const val GAP = 2

        /** Des stations éloignées ne sont pas collées sur le plan */
        private const val MIN_SCALE = 5

        /** Sépare les stations posées les unes au-dessus des autres : un plan par étage */
        fun floors(pots: List<Spot>): List<List<Spot>> {
            val isFlat = pots.distinctBy { it.x to it.z }.size == pots.size
            return if (isFlat) listOf(pots) else pots.groupBy { it.y }.toSortedMap().values.toList()
        }
    }
}
