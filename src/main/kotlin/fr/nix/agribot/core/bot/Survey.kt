package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.game.Box
import fr.nix.agribot.core.game.FlowerPot
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.emptySlot
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.walk.neighbours
import fr.nix.agribot.core.walk.potCenter
import fr.nix.agribot.core.walk.shortestWalk

/**
 * Stations trouvées autour d'un home.
 *
 * @param pots Leurs pots de fleurs, dans l'ordre de visite
 * @param doubles Stations de la liste dont le home mène devant l'un de ces pots
 */
class Neighbourhood(val home: String, val pots: List<Spot>, val doubles: Map<String, Spot>)

/**
 * Repère les stations autour d'un home, pour que le bot les fasse ensuite toutes à pied.
 * Il va devant chaque pot de fleurs et clique dessus : seule une station ouvre un menu.
 */
class Survey(
    private val controls: Controls,
    private val walker: Walker,
    private val journal: Journal,
    private val report: (Msg) -> Unit,
) {
    private val game get() = controls.game

    suspend fun around(home: String): Neighbourhood {
        report(msg("agribot.task.teleport", home))
        // Sinon, une faute dans le nom ferait chercher autour du joueur
        if (!controls.teleport(home, mustConfirm = true)) throw controls.teleportFailure(home)
        controls.waitUntilStill()
        val start = game.position ?: throw controls.teleportFailure(home)
        val inFront = controls.potInFront()

        val pots = neighbours(start, potsAround(start))
            .sortedBy { it.spot.potCenter.distanceTo(start) }.take(Settings.MAX_POTS).associateBy { it.spot }
        val unreachable = mutableListOf<Spot>()
        val stations = shortestWalk(start, pots.keys.toList()).filterIndexed { index, spot ->
            report(msg("agribot.task.survey", home, index + 1, pots.size))
            if (goTo(spot)) return@filterIndexed hasMenu(pots.getValue(spot))
            unreachable.add(spot)
            false
        }
        if (unreachable.isNotEmpty()) journal.warn("agribot.log.pots_unreachable", home, unreachable.joinToString())
        if (stations.isEmpty()) throw BotFailure(msg("agribot.error.no_station_around", home, pots.size))
        journal.info("agribot.log.survey", home, stations.size, pots.size)
        return Neighbourhood(home, shortestWalk(start, stations), findDoubles(home, inFront, stations.toSet()))
    }

    /** Le jeu reçoit petit à petit les blocs autour du joueur : attendre que le nombre de pots ne change plus */
    private suspend fun potsAround(center: Position): List<FlowerPot> {
        val zone = Box(center.x - RADIUS, center.y - HEIGHT, center.z - RADIUS, center.x + RADIUS, center.y + HEIGHT, center.z + RADIUS)
        var pots = game.terrain.potsIn(zone)
        var unchanged = 0
        for (look in 1..MAX_LOOKS) {
            controls.wait(TICKS_BETWEEN_LOOKS)
            val now = game.terrain.potsIn(zone)
            unchanged = if (now.size == pots.size) unchanged + 1 else 0
            pots = now
            if (pots.isNotEmpty() && unchanged == ENOUGH_LOOKS) break
        }
        return pots
    }

    private suspend fun goTo(pot: Spot): Boolean = walker.reach(pot).also { if (it) controls.pot = pot }

    private suspend fun hasMenu(pot: FlowerPot): Boolean {
        emptyHand()
        if (controls.openMenu(attempts = 2, settleMs = 0, patience = MENU_TICKS)) {
            controls.closeMenu()
            return true
        }
        putBack(pot)
        return false
    }

    /** Un seau d'eau arroserait la station, et une fleur resterait dans le premier pot vide */
    private suspend fun emptyHand() {
        val inventory = game.inventory
        val hotbar = InventorySlots.HOTBAR
        val slot = inventory.emptySlot(hotbar)
            ?: inventory.slotOf(controls.settings.plant.seed, hotbar)
            ?: hotbar.firstOrNull { inventory.getOrNull(it)?.isBucket == false }
            ?: return
        game.select(slot)
        controls.wait(Controls.CLICK_TICKS)
    }

    /** Dans un pot ordinaire, le clic a retiré la fleur : la remettre */
    private suspend fun putBack(pot: FlowerPot) {
        val flower = pot.plant ?: return
        if (game.terrain.potAt(pot.spot)?.plant != null) return
        if (controls.bringToHotbar(flower)) {
            game.inventory.slotOf(flower, InventorySlots.HOTBAR)?.let(game::select)
            controls.wait(Controls.CLICK_TICKS)
            controls.useItem()
            if (controls.waitUntil(MENU_TICKS) { game.terrain.potAt(pot.spot)?.plant == flower }) return
        }
        journal.warn("agribot.log.flower_taken", flower, pot.spot)
    }

    /**
     * Avant de les faire à pied, chaque station avait son propre home. Le bot passe voir où mènent ceux de la liste.
     * @param inFront Pot devant lequel mène le home du groupe
     */
    private suspend fun findDoubles(home: String, inFront: Spot?, stations: Set<Spot>): Map<String, Spot> {
        val doubles = mutableMapOf<String, Spot>()
        for (station in controls.settings.stations) {
            if (station.pots.isNotEmpty()) continue
            val pot = if (station.name.equals(home, ignoreCase = true)) inFront else {
                // Toutes les stations du groupe ont retrouvé leur home : les autres mènent ailleurs
                if (doubles.values.toSet().size == stations.size) continue
                report(msg("agribot.task.survey_home", station.name))
                lookFrom(station.name)
            }
            if (pot != null && pot in stations) doubles[station.name] = pot
        }
        return doubles
    }

    /** @return le pot devant lequel mène un home, ou null */
    private suspend fun lookFrom(home: String): Spot? {
        if (!controls.teleport(home, mustConfirm = true)) return null
        controls.waitUntil(TICKS_PER_SECOND) { controls.potInFront() != null }
        return controls.potInFront()
    }

    private companion object {
        /** Distance où chercher des pots, en blocs */
        const val RADIUS = 24.0
        const val HEIGHT = 5.0

        const val TICKS_BETWEEN_LOOKS = 5
        const val ENOUGH_LOOKS = 4
        const val MAX_LOOKS = 20

        /** Une station répond vite, et la plupart des pots sans menu ne sont que des décorations */
        const val MENU_TICKS = 2 * TICKS_PER_SECOND
    }
}
