package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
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
        val chests = listOf(settings.homes.buckets, settings.homes.backup).filter { it.isNotBlank() }

        val extra = count() - wanted
        if (extra > 0 && chests.isNotEmpty()) {
            // Les seaux du matin reviendront plus tard ; les autres sont vraiment en trop
            deposit(if (single) chests.first() else chests.last(), extra)
        }
        for (home in chests) {
            val missing = wanted - count()
            if (missing > 0) take(home, missing)
        }
        val missing = wanted - count()
        if (missing > 0) journal.warn("agribot.log.buckets_missing", missing, wanted)
    }

    suspend fun deposit(home: String, amount: Int) = atChest(home, msg("agribot.task.deposit_buckets", amount)) { menu ->
        val mine = menu.slots.drop(menu.chestSize).stacks(offset = menu.chestSize)
        val plan = planMove(mine, amount)
        plan.whole.forEach { controls.click(it, Click.SHIFT) }
        plan.partial?.let { (source, count) ->
            // Toujours la même case, vide au départ : seaux pleins et vides ne s'empilent pas ensemble
            val target = controls.chestMenu()?.chest?.emptySlot()
            if (target != null) split(source, count) { target }
        }
    }

    suspend fun take(home: String, amount: Int) = atChest(home, msg("agribot.task.take_buckets", amount)) { menu ->
        val plan = planMove(menu.chest.stacks(offset = 0), amount)
        plan.whole.forEach { controls.click(it, Click.SHIFT) }
        plan.partial?.let { (source, count) ->
            split(source, count) { controls.chestMenu()?.let(::placeForHeldBucket) }
        }
    }

    /** Prend une pile, en pose une partie un seau à la fois, puis repose le reste où il était */
    private suspend fun split(source: Int, amount: Int, target: () -> Int?) {
        controls.click(source, Click.LEFT)
        for (i in 1..amount) controls.click(target() ?: break, Click.RIGHT, ticks = 3)
        controls.click(source, Click.LEFT)
    }

    /** Case du joueur où poser le seau tenu par le curseur, dans la barre d'objets si possible */
    private fun placeForHeldBucket(menu: Menu): Int? {
        val held = menu.cursor ?: return null
        val slots = (InventorySlots.HOTBAR + InventorySlots.MAIN).map(menu::slotOfInventory)
        return slots.firstOrNull { slot -> menu.slots[slot].let { it != null && it.id == held.id && it.count < it.maxCount } }
            ?: slots.firstOrNull { menu.slots[it] == null }
    }

    private fun List<Item?>.stacks(offset: Int): List<SlotStack> =
        withIndex().mapNotNull { (index, item) -> item?.takeIf { it.isBucket }?.let { SlotStack(offset + index, it.count) } }

    private suspend fun atChest(home: String, task: Msg, exchange: suspend (Menu) -> Unit) {
        report(task)
        val before = count()
        val arrived = controls.teleport(home)
        val menu = if (arrived && controls.openMenu(controls.settings.limits.chestAttempts)) controls.chestMenu() else null
        if (menu == null) {
            journal.warn("agribot.log.chest_unreachable", home)
            return
        }
        exchange(menu)
        controls.closeMenu(pauseMs = 500)
        journal.info("agribot.log.buckets_moved", home, before, count())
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
