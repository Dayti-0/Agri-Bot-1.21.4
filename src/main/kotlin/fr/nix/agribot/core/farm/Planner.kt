package fr.nix.agribot.core.farm

import fr.nix.agribot.core.config.Settings
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Décide quand revenir et pour quoi faire, à partir de l'état de chaque station.
 *
 * Les stations prêtes à peu près en même temps sont récoltées pendant le même passage. Une station décalée,
 * par exemple replantée à la main, a son propre passage : elle ne fait pas attendre toutes les autres.
 *
 * Les stations sont visitées l'une après l'autre : la dernière est atteinte bien après la première.
 * Le départ est choisi pour que chacune soit prête au moment où le bot y arrive.
 */
class Planner(private val zone: ZoneId) {
    /**
     * Prochain passage à faire quand il n'y a plus rien à faire tout de suite.
     * @param stations Noms des stations, dans l'ordre de visite
     */
    fun next(now: Instant, settings: Settings, stations: List<String>, record: (String) -> StationRecord): Plan {
        val harvest = nextHarvest(now, settings, stations, record)
            ?: (now + settings.plant.growth(settings.crop.boost) + harvestMargin(settings))
        val water = nextWatering(settings, stations, record)?.let { beforeRestart(now, it, settings, stations.size) }
        val plan = if (water != null && water < harvest) Plan(water.toEpochMilli(), Work.WATER, WaitReason.WATER)
        else Plan(harvest.toEpochMilli(), Work.HARVEST, WaitReason.GROWTH)
        return avoidRestart(plan.copy(at = maxOf(plan.at, (now + MIN_PAUSE).toEpochMilli())), settings)
    }

    /**
     * Départ de la prochaine récolte, ou null si aucune plantation n'est connue.
     * L'heure est déjà passée quand des stations attendent d'être récoltées.
     */
    fun nextHarvest(now: Instant, settings: Settings, stations: List<String>, record: (String) -> StationRecord): Instant? {
        val growing = stations.mapNotNull { name ->
            // Une station abandonnée à la dernière visite ne fait pas revenir le bot : elle est retentée avec les autres
            record(name).takeIf { it.failedAt == 0L }?.readyAt(settings, zone)
        }
        val first = growing.minOrNull() ?: return null

        var last = maxOf(first, now)
        for (ready in growing.sorted()) if (ready > last && Duration.between(last, ready) <= TOGETHER) last = ready
        return growing.filter { it <= last }
            .mapIndexed { index, ready -> ready - FASTEST_VISIT.multipliedBy(index.toLong()) }
            .max() + harvestMargin(settings)
    }

    /** Départ du prochain arrosage, ou null si l'eau suffit partout jusqu'à la fin de la pousse */
    fun nextWatering(settings: Settings, stations: List<String>, record: (String) -> StationRecord): Instant? =
        stations.withIndex().mapNotNull { (index, name) ->
            val station = record(name)
            val dry = station.dryAt(settings)
            val ready = station.readyAt(settings, zone)
            if (station.failedAt > 0 || dry == null || ready == null || dry >= ready) null
            else dry - WATER_MARGIN - SLOWEST_VISIT.multipliedBy(index.toLong())
        }.minOrNull()

    /** Stations à récolter en partant maintenant : prêtes quand le bot y arrivera, ou dont le mod ne sait rien */
    fun stationsToHarvest(now: Instant, settings: Settings, stations: List<String>, record: (String) -> StationRecord): List<String> {
        var arrival = now
        return stations.filter { name ->
            val ready = record(name).readyAt(settings, zone)
            val isDue = ready == null || ready + harvestMargin(settings) <= arrival
            if (isDue) arrival += FASTEST_VISIT
            isDue
        }
    }

    /** Stations à arroser pendant un arrosage : toutes celles qui manqueront d'eau, sauf si elles viennent d'être remplies */
    fun stationsToWater(now: Instant, settings: Settings, stations: List<String>, record: (String) -> StationRecord): List<String> =
        stations.filter { name ->
            val station = record(name)
            val almostFull = now - Duration.ofMinutes(settings.crop.waterMinutes / 10L)
            needsWater(now, settings, station) && Instant.ofEpochMilli(station.wateredAt) < almostFull
        }

    /**
     * Faut-il arroser cette station ? Oui si l'eau ne tient pas jusqu'à la fin de la pousse :
     * autant le faire tant que le bot est sur place.
     */
    fun needsWater(now: Instant, settings: Settings, record: StationRecord): Boolean {
        val dry = record.dryAt(settings) ?: return true
        val ready = record.readyAt(settings, zone) ?: (now + settings.plant.growth(settings.crop.boost))
        return dry - WATER_MARGIN < ready
    }

    /** Un arrosage qui tomberait pendant le redémarrage se fait juste avant, pour ne pas laisser les stations à sec */
    private fun beforeRestart(now: Instant, watering: Instant, settings: Settings, stations: Int): Instant {
        val restart = settings.restartWindow.currentAt(watering, zone) ?: return watering
        // Le temps de se connecter et de faire le tour des stations
        val early = restart.start - SLOWEST_VISIT.multipliedBy(stations + 2L)
        return if (early > now + MIN_PAUSE) early else watering
    }

    /** Repousse un départ qui tomberait pendant le redémarrage du serveur */
    fun avoidRestart(plan: Plan, settings: Settings): Plan {
        val restart = settings.restartWindow.currentAt(Instant.ofEpochMilli(plan.at), zone) ?: return plan
        // Une seconde de plus pour ne pas arriver juste avant la fin à cause d'un arrondi
        return plan.copy(at = restart.end.toEpochMilli() + 1000)
    }

    private fun harvestMargin(settings: Settings) = Duration.ofMinutes(settings.schedule.harvestMarginMinutes.toLong())

    companion object {
        /** Le bot ne repart jamais plus tôt : cela évite de se connecter en boucle si une prévision est fausse */
        val MIN_PAUSE: Duration = Duration.ofMinutes(1)

        /** Stations prêtes à moins de ce temps d'écart : récoltées pendant le même passage */
        val TOGETHER: Duration = Duration.ofMinutes(30)

        /** Marge sur la durée de l'eau : le serveur dit qu'une station est pleine à quelques minutes près */
        val WATER_MARGIN: Duration = Duration.ofMinutes(5)

        /** Une visite sans arrosage dure au moins ce temps : la dernière station peut avoir été semée bien après la première */
        val FASTEST_VISIT: Duration = Duration.ofSeconds(6)

        /** Une visite avec arrosage dure rarement plus : les dernières stations sont atteintes d'autant plus tard */
        val SLOWEST_VISIT: Duration = Duration.ofSeconds(45)
    }
}
