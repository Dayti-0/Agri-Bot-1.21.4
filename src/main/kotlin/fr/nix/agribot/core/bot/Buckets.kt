package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.config.Depot
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Menu
import fr.nix.agribot.core.game.countBuckets
import fr.nix.agribot.core.game.countOf
import fr.nix.agribot.core.game.emptySlot
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import java.time.Instant
import java.time.ZoneId

/** Seaux du joueur : nombre à garder, échanges avec les coffres, remplissage avec /eau. */
class Buckets(
    private val controls: Controls,
    private val chests: ChestVisits,
    private val journal: Journal,
    private val zone: ZoneId,
    private val report: (Msg) -> Unit,
) {
    private val game get() = controls.game
    private var failedRefills = 0

    /** Tous les seaux du joueur, pleins ou vides */
    fun count(): Int = game.inventory.countBuckets()

    /** Seaux d'eau prêts à être versés */
    fun waterInHotbar(): Int = game.inventory.countOf(Items.WATER_BUCKET, InventorySlots.HOTBAR)

    /**
     * Garde sur soi le nombre de seaux voulu à cette heure, en passant par les coffres si besoin.
     * Un coffre inaccessible n'empêche pas de travailler : le joueur est seulement prévenu.
     */
    suspend fun prepare(now: Instant) {
        val settings = controls.settings
        val single = settings.singleBucketWindow.currentAt(now, zone) != null
        val wanted = if (single) 1 else settings.buckets.target

        for (depot in settings.depotsForExtraBuckets(untilLater = single)) {
            val extra = count() - wanted
            if (extra > 0) deposit(depot, extra)
        }
        for (depot in settings.bucketDepots) {
            val missing = wanted - count()
            if (missing > 0) take(depot, missing)
        }
        val missing = wanted - count()
        if (missing > 0) journal.warn("agribot.log.buckets_missing", missing, wanted)
        if (missing < 0 && single) journal.warn("agribot.log.buckets_left", -missing)
    }

    private suspend fun deposit(depot: Depot, amount: Int) = atChest(depot, msg("agribot.task.deposit_buckets", amount)) { menu ->
        val mine = menu.slots.drop(menu.chestSize).stacks(offset = menu.chestSize)
        val plan = planMove(mine, amount)
        plan.whole.forEach { controls.click(it, Click.SHIFT) }
        plan.partial?.let { (source, count) ->
            // Toujours la même case, vide au départ : seaux pleins et vides ne s'empilent pas ensemble.
            // Dans un coffre sans case vide, d'autres seaux ont peut-être encore de la place.
            val target = controls.chestMenu()?.chest?.emptySlot()
            split(source, count) { target ?: controls.chestMenu()?.let { placeForHeldBucket(it, it.chest.indices) } }
        }
    }

    private suspend fun take(depot: Depot, amount: Int) = atChest(depot, msg("agribot.task.take_buckets", amount)) { menu ->
        val plan = planMove(menu.chest.stacks(offset = 0), amount)
        plan.whole.forEach { controls.click(it, Click.SHIFT) }
        plan.partial?.let { (source, count) ->
            // Dans la barre d'objets si possible
            split(source, count) { controls.chestMenu()?.let { menu -> placeForHeldBucket(menu, (InventorySlots.HOTBAR + InventorySlots.MAIN).map(menu::slotOfInventory)) } }
        }
    }

    /** Prend une pile, en pose une partie un seau à la fois, puis repose le reste où il était */
    private suspend fun split(source: Int, amount: Int, target: () -> Int?) {
        controls.click(source, Click.LEFT)
        for (i in 1..amount) controls.click(target() ?: break, Click.RIGHT, ticks = 3)
        controls.click(source, Click.LEFT)
    }

    /** Case où poser le seau tenu par le curseur : avec ses semblables, sinon une case vide */
    private fun placeForHeldBucket(menu: Menu, slots: Iterable<Int>): Int? {
        val held = menu.cursor ?: return null
        return slots.firstOrNull { slot -> menu.slots[slot].let { it != null && it.id == held.id && it.count < it.maxCount } }
            ?: slots.firstOrNull { menu.slots[it] == null }
    }

    private fun List<Item?>.stacks(offset: Int): List<SlotStack> =
        withIndex().mapNotNull { (index, item) -> item?.takeIf { it.isBucket }?.let { SlotStack(offset + index, it.count) } }

    private suspend fun atChest(depot: Depot, task: Msg, exchange: suspend (Menu) -> Unit) {
        report(task)
        val before = count()
        val menu = if (chests.open(depot)) controls.chestMenu() else null
        if (menu == null) {
            journal.warn("agribot.log.chest_unreachable", depot.name)
            return
        }
        exchange(menu)
        controls.closeMenu(pauseMs = 500)
        journal.info("agribot.log.buckets_moved", depot.name, before, count())
    }

    /**
     * Remplit les seaux vides avec /eau.
     * @return false si le joueur n'a aucun seau vide
     */
    suspend fun refill(): Boolean {
        if (!controls.bringToHotbar(Items.BUCKET)) return false
        val slot = game.inventory.slotOf(Items.BUCKET, InventorySlots.HOTBAR) ?: return false
        game.select(slot)
        controls.wait(6)
        game.command("eau")
        controls.waitUntil(controls.settings.timings.bucketRefillTimeoutSeconds * TICKS_PER_SECOND) {
            waterInHotbar() > 0 || controls.signals.stationFull
        }
        if (waterInHotbar() > 0) {
            failedRefills = 0
        } else if (!controls.signals.stationFull && ++failedRefills >= MAX_FAILED_REFILLS) {
            failedRefills = 0
            throw BotFailure(msg("agribot.error.refill"))
        }
        return true
    }

    private companion object {
        const val MAX_FAILED_REFILLS = 12
    }
}
