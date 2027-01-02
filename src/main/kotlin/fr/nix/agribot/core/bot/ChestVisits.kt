package fr.nix.agribot.core.bot

import fr.nix.agribot.core.config.Depot
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.walk.CHEST_WALK
import fr.nix.agribot.core.walk.Target
import fr.nix.agribot.core.walk.chestCenter

/** Va à un coffre, à pied ou avec son home, et l'ouvre. */
class ChestVisits(private val controls: Controls, private val walker: Walker) {
    private val game get() = controls.game

    /** @return false si le coffre est inaccessible. Ce n'est jamais une raison d'arrêter le travail. */
    suspend fun open(depot: Depot): Boolean = try {
        goTo(depot) && controls.openMenu(controls.settings.limits.chestAttempts)
    } catch (_: StationFailure) {
        // Quelque chose s'est mis devant entre-temps
        false
    }

    /** Se place devant un coffre. Le bot repasse par le home s'il n'y arrive pas d'où il est : il ne sait pas descendre partout où il monte. */
    suspend fun goTo(depot: Depot): Boolean {
        val spot = depot.spot ?: return controls.teleport(depot.home)
        if (isNearby(depot, spot) && reach(spot)) return true
        if (!controls.teleport(depot.home)) return false
        // Le jeu reçoit encore les blocs autour du joueur, et peut-être ceux du chemin
        controls.waitUntil(LOADING_TICKS) { game.terrain.containerAt(spot) != null }
        if (reach(spot)) return true
        controls.wait(SECOND_LOOK_TICKS)
        return reach(spot)
    }

    /** Encore assez près pour y aller sans repasser par un home */
    private fun isNearby(depot: Depot, spot: Spot): Boolean {
        val home = controls.home ?: return false
        return home == depot.home || (game.position?.distanceTo(spot.chestCenter) ?: return false) <= CHEST_WALK
    }

    /** @return false si le coffre n'y est plus ou si aucun chemin n'y mène */
    private suspend fun reach(spot: Spot): Boolean {
        val chest = game.terrain.containerAt(spot) ?: return false
        return walker.reach(Target.chest(chest))
    }

    private companion object {
        const val LOADING_TICKS = 5 * TICKS_PER_SECOND
        const val SECOND_LOOK_TICKS = 2 * TICKS_PER_SECOND
    }
}
