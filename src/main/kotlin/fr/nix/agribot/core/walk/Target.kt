package fr.nix.agribot.core.walk

import fr.nix.agribot.core.game.Container
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot

/**
 * Ce que le bot va voir, vise et clique : un pot de fleurs ou un coffre.
 *
 * @param spots Ses blocs
 * @param aimPoints Où regarder, en commençant par le meilleur endroit
 * @param heights Hauteurs des yeux d'où il doit être visible
 */
class Target private constructor(val spots: Set<Spot>, val aimPoints: List<Position>, val heights: List<Double>) {
    companion object {
        /** Un pot se vise debout pour ouvrir la station, et accroupi pour semer */
        fun pot(spot: Spot) = Target(setOf(spot), spot.aimPoints, listOf(Body.EYES, Body.CROUCHED_EYES))

        /** Un coffre s'ouvre debout. Une pancarte ou un cadre peut en cacher le milieu, pas tous les côtés. */
        fun chest(container: Container) = Target(
            container.spots.toSet(),
            CHEST_POINTS.flatMap { (x, y, z) -> container.spots.map { Position(it.x + x, it.y + y, it.z + z) } },
            listOf(Body.EYES),
        )

        /** Le milieu, le dessus, puis chaque côté, dans la partie commune à un coffre et à un tonneau */
        private val CHEST_POINTS = listOf(
            Triple(0.5, 0.45, 0.5), Triple(0.5, 0.86, 0.5),
            Triple(0.1, 0.45, 0.5), Triple(0.9, 0.45, 0.5), Triple(0.5, 0.45, 0.1), Triple(0.5, 0.45, 0.9),
        )
    }
}
