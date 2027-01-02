package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.config.Depot
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.emptySlot
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.plant.countSeeds
import fr.nix.agribot.core.plant.isSeed

/** Graines du joueur, reprises dans la réserve de l'inventaire puis dans les coffres à graines. */
class Seeds(private val controls: Controls, private val chests: ChestVisits, private val journal: Journal, private val report: (Msg) -> Unit) {
    private val game get() = controls.game

    fun count(plant: Plant): Int = game.inventory.countSeeds(plant)

    /** Passe par un coffre à graines, s'il y en a un et que le joueur n'a plus de graines. */
    suspend fun restock(plant: Plant) {
        if (controls.settings.seedDepots.isNotEmpty() && count(plant) == 0) fetch(plant)
    }

    /** Prend des graines en main. */
    suspend fun hold(plant: Plant) {
        if (!controls.bringToHotbar(plant::isSeed)) {
            val problem = if (count(plant) == 0) msg("agribot.error.no_seeds", plant.name) else msg("agribot.error.hotbar_full")
            throw BotFailure(problem, fatal = true)
        }
        select(plant)
    }

    fun select(plant: Plant) {
        game.inventory.slotOf(InventorySlots.HOTBAR, plant::isSeed)?.let(game::select)
    }

    /** Fait le tour des coffres à graines, jusqu'à en avoir assez pour semer toutes les stations. */
    suspend fun fetch(plant: Plant) {
        report(msg("agribot.task.fetch_seeds", plant.name))
        val before = count(plant)
        val (unreachable, visited) = mutableListOf<Depot>() to mutableListOf<Depot>()
        for (depot in controls.settings.seedDepots) {
            if (chests.open(depot)) {
                visited.add(depot)
                takeFromOpenChest(depot, plant)
                controls.closeMenu(pauseMs = 500)
                if (count(plant) >= controls.settings.activeStations.size) break
            } else {
                unreachable.add(depot)
                journal.warn("agribot.log.chest_unreachable", depot.name)
            }
        }

        val taken = count(plant) - before
        if (taken == 0) {
            // Un coffre inaccessible le sera peut-être moins tout à l'heure, pas un coffre vide
            if (unreachable.isNotEmpty()) throw BotFailure(msg("agribot.error.chest_unreachable", unreachable.joinToString { it.name }))
            if (before == 0) throw BotFailure(msg("agribot.error.seed_chest_empty", visited.joinToString { it.name }, plant.name), fatal = true)
        }
        journal.info("agribot.log.seeds_taken", taken, plant.name)
    }

    /** Prend une pile pour la barre d'objets et quelques-unes en réserve. */
    private suspend fun takeFromOpenChest(depot: Depot, plant: Plant) {
        val chest = controls.chestMenu()?.chest ?: return
        if (chest.slotOf(wanted = plant::isSeed) == null) {
            // Le même objet, mais au nom d'une autre plante : le joueur s'attend peut-être à ce qu'il serve
            val others = chest.filter { it?.id == plant.seed }.mapNotNull { it?.label?.firstOrNull() }.distinct()
            if (others.isNotEmpty()) journal.warn("agribot.log.other_seeds", depot.name, others.joinToString())
            return
        }
        // Une seule pile dans la barre d'objets : les seaux ont besoin de place
        if (game.inventory.slotOf(InventorySlots.HOTBAR, plant::isSeed) == null) {
            moveStack(plant, InventorySlots.HOTBAR.reversed())
        }
        while (stacksInMainInventory(plant) < RESERVE_STACKS && moveStack(plant, InventorySlots.MAIN)) Unit
    }

    private fun stacksInMainInventory(plant: Plant): Int = InventorySlots.MAIN.count { slot -> game.inventory[slot]?.let(plant::isSeed) == true }

    /** @return false si le coffre n'a plus cette graine ou si l'inventaire est plein */
    private suspend fun moveStack(plant: Plant, destinations: IntProgression): Boolean {
        val menu = controls.chestMenu() ?: return false
        val source = menu.chest.slotOf(wanted = plant::isSeed) ?: return false
        val slot = game.inventory.emptySlot(destinations) ?: return false
        // Les deux clics partent ensemble : une interruption ne laisse rien sur le curseur
        game.click(source, Click.LEFT)
        game.click(menu.slotOfInventory(slot), Click.LEFT)
        controls.wait(9)
        return game.inventory[slot]?.let(plant::isSeed) == true
    }

    private companion object {
        const val RESERVE_STACKS = 5
    }
}
