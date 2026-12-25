package fr.nix.agribot.core.farm

import fr.nix.agribot.core.NoticeKind
import fr.nix.agribot.core.Notifier
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.msg
import java.time.Clock
import java.time.Instant

/** En mode assistant, prévient le joueur quand une récolte est prête ou que l'eau va manquer. */
class FarmReminder(
    private val settings: () -> Settings,
    private val ledger: FarmLedger,
    private val planner: Planner,
    private val notifier: Notifier,
    private val clock: Clock,
) {
    private var harvestAt: Instant? = null
    private var waterAt: Instant? = null

    /** À appeler de temps en temps, une fois par seconde suffit */
    fun check() {
        val settings = settings()
        val stations = settings.activeStations
        val now = clock.instant()

        // Une heure qui passe du futur au passé déclenche un seul rappel
        val harvest = planner.nextHarvest(now, settings, stations, ledger::station)
        if (isDue(harvestAt, now) && harvest == harvestAt) {
            notifier.notify(NoticeKind.SUCCESS, msg("agribot.notice.harvest_ready"), msg("agribot.notice.harvest_ready.text", settings.plant.name), callPlayer = true)
        }
        harvestAt = harvest?.takeIf { it > now }

        val water = planner.nextWatering(settings, stations, ledger::station)
        if (isDue(waterAt, now) && water == waterAt) {
            notifier.notify(NoticeKind.WARNING, msg("agribot.notice.water_low"), msg("agribot.notice.water_low.text"), callPlayer = true)
        }
        waterAt = water?.takeIf { it > now }
    }

    private fun isDue(expected: Instant?, now: Instant) = expected != null && expected <= now
}
