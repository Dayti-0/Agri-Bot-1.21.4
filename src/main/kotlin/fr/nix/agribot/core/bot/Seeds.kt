package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.countOf
import fr.nix.agribot.core.game.emptySlot
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.plant.Plant

/** Graines du joueur, reprises dans la réserve de l'inventaire puis dans le coffre à graines. */
class Seeds(private val controls: Controls, private val journal: Journal, private val report: (Msg) -> Unit) {
    private val game get() = controls.game

    fun count(plant: Plant): Int = game.inventory.countOf(plant.seed)

    /** Passe par le coffre à graines, s'il y en a un et que le joueur n'a plus de graines. */
    suspend fun restock(plant: Plant) {
        val home = controls.settings.homes.seeds
        if (home.isNotBlank() && count(plant) == 0) fetch(home, plant)
    }

    /** Prend des graines en main. */
    suspend fun hold(plant: Plant) {
        if (!controls.bringToHotbar(plant.seed)) {
            val problem = if (count(plant) == 0) msg("agribot.error.no_seeds", plant.name) else msg("agribot.error.hotbar_full")
            throw BotFailure(problem, fatal = true)
        }
        select(plant)
    }

    fun select(plant: Plant) {
        game.inventory.slotOf(plant.seed, InventorySlots.HOTBAR)?.let(game::select)
    }

    /** Prend une pile pour la barre d'objets et quelques-unes en réserve. */
    suspend fun fetch(home: String, plant: Plant) {
        report(msg("agribot.task.fetch_seeds", plant.name))
        val before = count(plant)
        if (!controls.teleport(home) || !controls.openMenu(controls.settings.limits.chestAttempts)) {
            throw BotFailure(msg("agribot.error.chest_unreachable", home))
        }

        // Une seule pile dans la barre d'objets : les seaux ont besoin de place
        if (game.inventory.slotOf(plant.seed, InventorySlots.HOTBAR) == null) {
            moveStack(plant, InventorySlots.HOTBAR.reversed())
        }
        while (stacksInMainInventory(plant) < RESERVE_STACKS && moveStack(plant, InventorySlots.MAIN)) Unit

        controls.closeMenu(pauseMs = 500)
        val taken = count(plant) - before
        if (count(plant) == 0) throw BotFailure(msg("agribot.error.seed_chest_empty", home, plant.name), fatal = true)
        journal.info("agribot.log.seeds_taken", taken, plant.name)
    }

    private fun stacksInMainInventory(plant: Plant): Int = InventorySlots.MAIN.count { game.inventory[it]?.id == plant.seed }

    /** @return false si le coffre n'a plus cette graine ou si l'inventaire est plein */
    private suspend fun moveStack(plant: Plant, destinations: IntProgression): Boolean {
        val menu = controls.chestMenu() ?: return false
        val source = menu.chest.slotOf(plant.seed) ?: return false
        val slot = game.inventory.emptySlot(destinations) ?: return false
        // Les deux clics partent ensemble : une interruption ne laisse rien sur le curseur
        game.click(source, Click.LEFT)
        game.click(menu.slotOfInventory(slot), Click.LEFT)
        controls.wait(9)
        return game.inventory[slot]?.id == plant.seed
    }

    private companion object {
        const val RESERVE_STACKS = 5
    }
}
