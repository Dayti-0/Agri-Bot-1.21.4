package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.config.Limits
import fr.nix.agribot.core.config.ScheduleSettings
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Timings
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Field
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tr

/** Serveur, mot de passe, et tout ce qui règle les attentes du bot. */
class ConnectionPage(panel: AgriScreen) : Page(panel) {
    private var showsDetails = false

    override fun version() = showsDetails

    override fun build() = column {
        card(tr("agribot.connection.server"), Icon.CONNECTION) {
            setting("agribot.connection.address", addressField(), width = 150)
            setting("agribot.connection.login", toggle("agribot.connection.login", { it.server.useLogin }) { copy(server = server.copy(useLogin = it)) })
            val password = passwordField()
            setting("agribot.connection.password", password, revealButton(password), width = 150)
        }
        card(tr("agribot.restart"), Icon.CLOCK) {
            setting("agribot.restart.avoid", toggle("agribot.restart.avoid", { it.schedule.avoidRestart }) { copy(schedule = schedule.copy(avoidRestart = it)) })
            setting(
                "agribot.restart.hours",
                clockField("agribot.restart.hours", { it.schedule.restartStart }) { copy(schedule = schedule.copy(restartStart = it)) },
                clockField("agribot.restart.hours", { it.schedule.restartEnd }) { copy(schedule = schedule.copy(restartEnd = it)) },
                width = CLOCKS,
            )
        }
        card(tr("agribot.pauses"), Icon.PAUSE) {
            schedule("agribot.pauses.margin", 0..120, { it.harvestMarginMinutes }) { copy(harvestMarginMinutes = it) }
            schedule("agribot.pauses.event", 1..1440, { it.eventPauseMinutes }) { copy(eventPauseMinutes = it) }
            schedule("agribot.pauses.not_ready", 1..1440, { it.notReadyPauseMinutes }) { copy(notReadyPauseMinutes = it) }
            schedule("agribot.pauses.reconnect", 5..3600, { it.reconnectPauseSeconds }) { copy(reconnectPauseSeconds = it) }
            setting("agribot.pauses.auto_recovery", toggle("agribot.pauses.auto_recovery", { it.limits.autoRecovery }) { copy(limits = limits.copy(autoRecovery = it)) })
        }
        details()
    }

    private fun addressField() = Field(tr("agribot.connection.address"), { settings.server.address }, 128) { text ->
        val address = text.trim()
        val isValid = address.isNotEmpty() && address.none { it.isWhitespace() }
        if (isValid) edit { it.copy(server = it.server.copy(address = address)) }
        isValid
    }

    private fun passwordField() = Field(tr("agribot.connection.password"), { core.secrets.password }, 100, tr("agribot.connection.password.empty"), isSecret = true) { text ->
        val password = text.trim()
        // /login n'accepte qu'un seul mot
        val isValid = password.none { it.isWhitespace() }
        if (isValid) core.save(settings, core.secrets.copy(password = password))
        isValid
    }

    /** Réglages rarement utiles, cachés tant que le joueur ne les demande pas */
    private fun BlockList.details() {
        val switch = Button({ tr(if (showsDetails) "agribot.button.hide" else "agribot.button.show") }, if (showsDetails) Icon.UP else Icon.DOWN, ButtonStyle.QUIET) { showsDetails = !showsDetails }
        card(tr("agribot.details"), Icon.SETTINGS, action = switch) {
            paragraph { tr("agribot.details.hint") }
            if (!showsDetails) return@card
            timing("after_teleport", MILLIS, { it.afterTeleportMs }) { copy(afterTeleportMs = it) }
            timing("first_station", MILLIS, { it.firstStationExtraMs }) { copy(firstStationExtraMs = it) }
            timing("far_teleport", MILLIS, { it.farTeleportExtraMs }) { copy(farTeleportExtraMs = it) }
            timing("menu_settle", MILLIS, { it.menuSettleMs }) { copy(menuSettleMs = it) }
            timing("between_stations", MILLIS, { it.betweenStationsMs }) { copy(betweenStationsMs = it) }
            timing("between_buckets", MILLIS, { it.betweenBucketsMs }) { copy(betweenBucketsMs = it) }
            timing("teleport_timeout", 1..600, { it.teleportTimeoutSeconds }) { copy(teleportTimeoutSeconds = it) }
            timing("refill_timeout", 1..600, { it.bucketRefillTimeoutSeconds }) { copy(bucketRefillTimeoutSeconds = it) }
            limit("menu_attempts", 1..100, { it.menuAttempts }) { copy(menuAttempts = it) }
            limit("chest_attempts", 1..100, { it.chestAttempts }) { copy(chestAttempts = it) }
            limit("harvest_attempts", 1..100, { it.harvestAttempts }) { copy(harvestAttempts = it) }
            limit("station_failures", 1..100, { it.stationFailures }) { copy(stationFailures = it) }
            limit("buckets_per_station", 1..1000, { it.bucketsPerStation }) { copy(bucketsPerStation = it) }
            limit("error_retry", 1..3600, { it.errorRetrySeconds }) { copy(errorRetrySeconds = it) }
        }
    }

    private fun BlockList.schedule(key: String, range: IntRange, value: (ScheduleSettings) -> Int, change: ScheduleSettings.(Int) -> ScheduleSettings) =
        number(key, range, { value(it.schedule) }) { copy(schedule = schedule.change(it)) }

    private fun BlockList.timing(name: String, range: IntRange, value: (Timings) -> Int, change: Timings.(Int) -> Timings) =
        number("agribot.details.$name", range, { value(it.timings) }) { copy(timings = timings.change(it)) }

    private fun BlockList.limit(name: String, range: IntRange, value: (Limits) -> Int, change: Limits.(Int) -> Limits) =
        number("agribot.details.$name", range, { value(it.limits) }) { copy(limits = limits.change(it)) }

    private fun BlockList.number(key: String, range: IntRange, value: (Settings) -> Int, change: Settings.(Int) -> Settings) =
        setting(key, numberField(key, range, value, change), width = 60)

    private companion object {
        val MILLIS = 0..60_000
    }
}
