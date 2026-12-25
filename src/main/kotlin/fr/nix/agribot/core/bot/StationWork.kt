package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.farm.FarmLedger
import fr.nix.agribot.core.farm.Planner
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.stats.StatsBook
import java.time.Clock
import java.time.ZoneId

/**
 * Ce qui s'est passé pendant la visite d'une station.
 * @param harvested Plante récoltée
 * @param planted Plante semée
 */
data class Visit(
    val harvested: Plant? = null,
    val planted: Plant? = null,
    val watered: Boolean = false,

    /** La plante aurait dû être prête, mais ses fruits poussent encore */
    val notReady: Boolean = false,
)

/** Travail sur une station : récolter, planter, arroser. */
class StationWork(
    private val controls: Controls,
    private val buckets: Buckets,
    private val seeds: Seeds,
    private val ledger: FarmLedger,
    private val stats: StatsBook,
    private val planner: Planner,
    private val journal: Journal,
    private val clock: Clock,
    private val zone: ZoneId,
    private val report: (Msg) -> Unit,
) {
    private val game get() = controls.game

    /**
     * Récolte ce qui est prêt, replante, et arrose si l'eau ne tient pas jusqu'à la prochaine récolte.
     * @param first Première station depuis la connexion : le serveur répond moins vite
     */
    suspend fun harvest(station: String, first: Boolean): Visit {
        val plant = controls.settings.plant
        seeds.prepare(plant)
        arrive(station, first)
        seeds.select(plant)
        controls.wait(2)

        report(msg("agribot.task.harvest", station))
        if (!controls.openMenu(controls.settings.limits.menuAttempts, extraSettleMs = if (first) FIRST_MENU_EXTRA_MS else 0)) {
            throw StationFailure(msg("agribot.error.station_menu", station))
        }
        val growing = findInMenu(Items.IRON_BARS) != null && findInMenu(Items.MELON) == null
        val before = ledger.station(station)
        val harvested = if (collect(station)) before.plant(controls.settings) else null
        controls.closeMenu()
        if (harvested != null) {
            stats.harvested(harvested)
            ledger.harvested(station)
        }

        val planted = if (sow(plant, station, growing, harvested != null)) plant else null

        val expected = before.readyAt(controls.settings, zone)
        val notReady = growing && planted == null && (expected == null || expected <= clock.instant())
        if (notReady) {
            ledger.notReady(station)
            journal.info("agribot.log.not_ready", station)
        }

        val needsWater = planner.needsWater(clock.instant(), controls.settings, ledger.station(station))
        return Visit(harvested, planted, watered = needsWater && pour(station), notReady)
    }

    /** Arrose seulement. */
    suspend fun water(station: String, first: Boolean): Visit {
        arrive(station, first)
        // Sans aucun seau, revenir dans une minute ne servirait à rien : la station attendra la récolte
        val watered = pour(station)
        if (!watered) ledger.failed(station)
        return Visit(watered = watered)
    }

    private suspend fun arrive(station: String, first: Boolean) {
        report(msg("agribot.task.teleport", station))
        if (controls.teleport(station, first)) return
        val answer = controls.signals.recentMessages.lastOrNull()
        throw StationFailure(
            if (answer == null) msg("agribot.error.teleport", station)
            else msg("agribot.error.teleport_refused", station, answer)
        )
    }

    private fun findInMenu(item: String): Int? = controls.chestMenu()?.chest?.slotOf(item)

    /** Clique sur la récolte jusqu'à ce qu'elle disparaisse. @return false s'il n'y avait rien à récolter */
    private suspend fun collect(station: String): Boolean {
        var melon = findInMenu(Items.MELON) ?: return false
        repeat(controls.settings.limits.harvestAttempts) {
            controls.click(melon, Click.LEFT, ticks = 6)
            // Tant que le melon est sur le curseur, le serveur n'a pas encore répondu
            controls.waitUntil(TICKS_PER_SECOND) { controls.chestMenu()?.cursor == null }
            melon = findInMenu(Items.MELON) ?: return true
        }
        journal.warn("agribot.log.harvest_refused", station)
        return false
    }

    /**
     * Sème une graine, accroupi pour ne pas rouvrir le menu.
     * L'essai a lieu même si une plante pousse déjà : le serveur refuse alors la graine, et la garder prouve le refus.
     *
     * @return true si une graine a été utilisée
     */
    private suspend fun sow(plant: Plant, station: String, growing: Boolean, harvested: Boolean): Boolean {
        // Une boule de neige refusée par la station serait lancée et perdue
        if (growing && plant.seed == Items.SNOWBALL) return false

        report(msg("agribot.task.plant", station))
        repeat(if (harvested) 2 else 1) {
            val before = seeds.count(plant)
            try {
                crouch()
                game.useItem()
                controls.wait(4)
            } finally {
                game.sneak(false)
            }
            controls.wait(10)
            if (controls.waitUntil(TICKS_PER_SECOND) { seeds.count(plant) < before }) {
                ledger.planted(station, plant.id)
                stats.planted(plant)
                return true
            }
            if (game.menu != null) controls.closeMenu()
            seeds.select(plant)
        }
        if (harvested) {
            // La station vient d'être vidée : la graine est sans doute semée, mais rien ne le prouve
            journal.warn("agribot.log.planting_unconfirmed", station)
            ledger.planted(station, plant.id)
        }
        return false
    }

    private suspend fun crouch() {
        repeat(MAX_CROUCH_CHECKS) { attempt ->
            game.sneak(true)
            controls.wait(if (attempt == 0) 6 else 4)
            if (game.isSneaking) return
        }
        throw StationFailure(msg("agribot.error.crouch"))
    }

    /**
     * Verse de l'eau jusqu'à ce que le serveur annonce que la station est pleine.
     * @return false si le joueur n'a aucun seau
     */
    private suspend fun pour(station: String): Boolean {
        val signals = controls.signals
        val settings = controls.settings
        signals.stationFull = false
        var poured = 0
        var useless = 0
        var menus = 0
        report(msg("agribot.task.water", station, poured))
        while (!signals.stationFull && poured < settings.limits.bucketsPerStation) {
            if (game.menu != null) {
                if (++menus >= MAX_MENUS) throw StationFailure(msg("agribot.error.menu_instead_of_water", station))
                controls.closeMenu()
                continue
            }
            if (!controls.bringToHotbar(Items.WATER_BUCKET)) {
                if (buckets.refill()) continue
                if (poured > 0) break
                journal.warn("agribot.log.no_bucket", station)
                return false
            }

            if (pourOneBucket()) {
                poured++
                useless = 0
                report(msg("agribot.task.water", station, poured))
            } else if (!signals.stationFull && ++useless >= MAX_USELESS_POURS) {
                if (poured == 0) throw StationFailure(msg("agribot.error.pour", station))
                // Elle s'est remplie puis refuse l'eau : le texte annonçant qu'elle est pleine a dû changer
                journal.warn("agribot.log.full_not_announced", station)
                break
            }
        }
        ledger.watered(station)
        journal.info("agribot.log.watered", station, poured)
        return true
    }

    /** @return true si le serveur a accepté le seau */
    private suspend fun pourOneBucket(): Boolean {
        val slot = game.inventory.slotOf(Items.WATER_BUCKET, InventorySlots.HOTBAR) ?: return false
        game.select(slot)
        controls.wait(Controls.CLICK_TICKS)
        val before = buckets.waterInHotbar()
        game.useItem()
        controls.waitUntil(5 * TICKS_PER_SECOND) { buckets.waterInHotbar() < before || controls.signals.stationFull || game.menu != null }
        // Le jeu vide le seau sans attendre le serveur, qui le remplit à nouveau s'il refuse
        controls.waitMs(controls.settings.timings.betweenBucketsMs)
        return buckets.waterInHotbar() < before
    }

    /** Verse dans la dernière station l'eau qui reste, sauf si elle est déjà pleine. */
    suspend fun pourLeftovers() {
        if (game.menu != null) controls.closeMenu()
        repeat(MAX_USELESS_POURS) {
            while (true) {
                if (controls.signals.stationFull || buckets.waterInHotbar() == 0) return
                if (!pourOneBucket()) break
            }
        }
    }

    private companion object {
        const val FIRST_MENU_EXTRA_MS = 2000
        const val MAX_CROUCH_CHECKS = 25
        const val MAX_MENUS = 10
        const val MAX_USELESS_POURS = 5
    }
}
