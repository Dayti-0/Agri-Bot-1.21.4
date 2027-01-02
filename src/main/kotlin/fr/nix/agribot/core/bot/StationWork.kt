package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.farm.FarmLedger
import fr.nix.agribot.core.farm.Planner
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.stats.StatsBook
import fr.nix.agribot.core.walk.Target
import java.time.Clock
import java.time.ZoneId

/** Ce qui s'est passé pendant la visite d'une station. Rempli au fur et à mesure : une coupure n'en fait rien perdre. */
class Visit {
    /** Plante récoltée */
    var harvested: Plant? = null

    /** Plante semée */
    var planted: Plant? = null
    var watered = false

    /** La plante aurait dû être prête, mais ses fruits poussent encore */
    var notReady = false
}

/** Ce que le menu d'une station montre de la récolte. */
private enum class Crop {
    /** Rien à récolter, et rien n'indique qu'une plante pousse */
    NONE,

    /** Des barreaux de fer à la place des fruits : ils poussent encore */
    GROWING,
    HARVESTED,

    /** Le menu s'est fermé, ou montre toujours les fruits, après le clic : la récolte est peut-être faite, peut-être pas */
    UNSURE,
}

/** Travail sur une station : récolter, planter, arroser. */
class StationWork(
    private val controls: Controls,
    private val walker: Walker,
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
    suspend fun harvest(station: String, first: Boolean, visit: Visit = Visit()) {
        val plant = controls.settings.plant
        seeds.restock(plant)
        arrive(station, first)
        // Une fois sur place seulement : pendant une arrivée un peu longue, l'inventaire peut sembler vide
        seeds.hold(plant)
        controls.wait(2)

        report(msg("agribot.task.harvest", station))
        val settle = controls.settings.timings.menuSettleMs + if (first) FIRST_MENU_EXTRA_MS else 0
        if (!controls.openMenu(controls.settings.limits.menuAttempts, settle)) {
            throw StationFailure(msg("agribot.error.station_menu", station))
        }
        val crop = collect()
        controls.closeMenu()
        if (crop == Crop.HARVESTED || crop == Crop.UNSURE) confirmSowing(plant, station)
        if (crop == Crop.HARVESTED) harvested(station, visit)
        val unanswered = ledger.station(station).sowingAt
        sow(plant, station, crop, visit)
        if (visit.planted == null) when (crop) {
            // La station refuse aussi la graine : la récolte y est encore
            Crop.UNSURE -> throw StationFailure(msg("agribot.error.harvest_unconfirmed", station))
            Crop.HARVESTED -> throw StationFailure(msg("agribot.error.planting_unconfirmed", station))
            Crop.GROWING, Crop.NONE -> checkGrowth(plant, station, crop, unanswered, visit)
        }

        if (planner.needsWater(clock.instant(), controls.settings, ledger.station(station))) visit.watered = pour(station)
    }

    /** Arrose seulement. */
    suspend fun water(station: String, first: Boolean, visit: Visit = Visit()) {
        arrive(station, first)
        visit.watered = pour(station)
        // Sans aucun seau, revenir dans une minute ne servirait à rien : la station attendra la récolte
        if (!visit.watered) ledger.failed(station)
    }

    /** Se place devant la station : à son home, ou à pied quand plusieurs stations partagent le même */
    private suspend fun arrive(station: String, first: Boolean) {
        val stop = controls.settings.stop(station)
        val pot = stop.pot ?: return teleport(stop.home, first)
        // Encore là depuis la station voisine : pas besoin de repasser par le home
        if (controls.home == stop.home && walkTo(station, pot)) return

        teleport(stop.home, first)
        // Le jeu reçoit encore les blocs autour du joueur
        if (!controls.waitUntil(LOADING_TICKS) { game.terrain.potAt(pot) != null }) throw StationFailure(msg("agribot.error.pot_gone", station))
        if (!walkTo(station, pot)) throw StationFailure(msg("agribot.error.pot_unreachable", station))
    }

    private suspend fun teleport(home: String, first: Boolean) {
        report(msg("agribot.task.teleport", home))
        if (!controls.teleport(home, first)) throw controls.teleportFailure(home)
    }

    /** @return false si le pot n'est plus là ou si aucun chemin n'y mène */
    private suspend fun walkTo(station: String, pot: Spot): Boolean {
        report(msg("agribot.task.walk", station))
        return game.terrain.potAt(pot) != null && walker.reach(Target.pot(pot))
    }

    private fun harvested(station: String, visit: Visit, at: Long = clock.millis()) {
        val plant = ledger.station(station).plant(controls.settings)
        stats.harvested(plant)
        ledger.harvested(station, at)
        visit.harvested = plant
    }

    private fun planted(station: String, plant: Plant, visit: Visit, at: Long = clock.millis()) {
        stats.planted(plant)
        ledger.planted(station, plant.id, at)
        visit.planted = plant
    }

    /** Des fruits prouvent que le dernier semis, resté sans réponse à cause d'une coupure, avait réussi */
    private fun confirmSowing(plant: Plant, station: String) {
        val record = ledger.station(station)
        if (record.sowingAt == 0L || record.isPlanted) return
        stats.planted(plant)
        ledger.planted(station, plant.id, record.sowingAt)
    }

    /** Clique sur la récolte, s'il y en a une, jusqu'à ce qu'elle disparaisse du menu ouvert */
    private suspend fun collect(): Crop {
        val menu = controls.chestMenu() ?: return Crop.UNSURE
        var melon = menu.chest.slotOf(Items.MELON)
            ?: return if (menu.chest.slotOf(Items.IRON_BARS) != null) Crop.GROWING else Crop.NONE
        repeat(controls.settings.limits.harvestAttempts) {
            controls.click(melon, Click.LEFT, ticks = 6)
            // Tant que le melon est sur le curseur, le serveur n'a pas encore répondu
            controls.waitUntil(TICKS_PER_SECOND) { controls.chestMenu()?.cursor == null }
            val chest = controls.chestMenu()?.chest ?: return Crop.UNSURE
            melon = chest.slotOf(Items.MELON) ?: return Crop.HARVESTED
        }
        return Crop.UNSURE
    }

    /**
     * Sème une graine, accroupi pour ne pas rouvrir le menu.
     * L'essai a lieu même si une plante semble pousser : une station occupée refuse la graine, et la garder prouve le refus.
     */
    private suspend fun sow(plant: Plant, station: String, crop: Crop, visit: Visit) {
        val record = ledger.station(station)
        val mayRefuse = crop == Crop.UNSURE || crop == Crop.GROWING && (record.isPlanted || record.sowingAt > 0)
        // Une boule de neige refusée par la station serait lancée et perdue
        if (mayRefuse && plant.seed == Items.SNOWBALL) return

        report(msg("agribot.task.plant", station))
        val before = seeds.count(plant)
        repeat(if (crop == Crop.HARVESTED) 2 else 1) {
            try {
                crouch()
                if (crop != Crop.GROWING) ledger.sowing(station)
                controls.useItem()
                controls.wait(4)
            } finally {
                game.sneak(false)
            }
            controls.wait(10)
            if (controls.waitUntil(TICKS_PER_SECOND) { seeds.count(plant) < before }) {
                // La station était vide : la récolte avait réussi sans que le serveur ait eu le temps de le montrer
                if (crop == Crop.UNSURE || record.isPlanted) harvested(station, visit)
                return planted(station, plant, visit)
            }
            if (game.menu != null) controls.closeMenu()
            seeds.select(plant)
        }
        ledger.seedRefused(station)
    }

    /**
     * Rien à récolter, et la station refuse la graine : une plante y pousse encore, si le menu ou la mémoire du mod le dit.
     * @param unanswered Heure du semis précédent, si une coupure en avait caché le résultat
     */
    private fun checkGrowth(plant: Plant, station: String, crop: Crop, unanswered: Long, visit: Visit) {
        if (unanswered > 0) {
            // Ce semis avait donc réussi. Et si la station n'était pas notée vide, la récolte d'avant avait réussi elle aussi.
            if (crop == Crop.GROWING && ledger.station(station).isPlanted) harvested(station, visit, unanswered)
            if (!ledger.station(station).isPlanted) planted(station, plant, visit, unanswered)
        }
        val record = ledger.station(station)
        if (crop == Crop.NONE && !record.isPlanted) return journal.warn("agribot.log.seed_refused", station)

        // La prévision était peut-être fausse
        val expected = record.readyAt(controls.settings, zone)
        if (expected != null && expected > clock.instant()) return
        visit.notReady = true
        ledger.notReady(station)
        journal.info("agribot.log.not_ready", station)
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
        controls.useItem()
        controls.waitUntil(5 * TICKS_PER_SECOND) { buckets.waterInHotbar() < before || controls.signals.stationFull || game.menu != null }
        // Le jeu vide le seau sans attendre le serveur, qui le remplit à nouveau s'il refuse
        controls.waitMs(controls.settings.timings.betweenBucketsMs)
        return buckets.waterInHotbar() < before
    }

    /** Verse dans la dernière station l'eau qui reste, sauf si elle est déjà pleine ou si le bot n'y est plus. */
    suspend fun pourLeftovers() {
        if (game.menu != null) controls.closeMenu()
        try {
            repeat(MAX_USELESS_POURS) {
                while (true) {
                    if (controls.home == null || controls.signals.stationFull || buckets.waterInHotbar() == 0) return
                    if (!pourOneBucket()) break
                }
            }
        } catch (_: StationFailure) {
            // Tant pis pour ce reste d'eau : la station a déjà reçu ce qu'il lui faut
        }
    }

    private companion object {
        const val FIRST_MENU_EXTRA_MS = 2000
        const val LOADING_TICKS = 5 * TICKS_PER_SECOND
        const val MAX_CROUCH_CHECKS = 25
        const val MAX_MENUS = 10
        const val MAX_USELESS_POURS = 5
    }
}
