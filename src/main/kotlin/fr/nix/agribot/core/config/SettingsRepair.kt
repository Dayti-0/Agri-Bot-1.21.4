package fr.nix.agribot.core.config

import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.plant.PlantPrice
import fr.nix.agribot.core.plant.Plants

/**
 * Remplace chaque valeur invalide par une valeur sûre, sans toucher aux autres.
 * Un fichier modifié à la main peut contenir n'importe quoi, y compris des valeurs nulles
 * là où Kotlin n'en attend pas.
 *
 * @param repairs Reçoit une ligne par correction
 */
@Suppress("USELESS_ELVIS", "UNCHECKED_CAST", "SENSELESS_COMPARISON", "UNNECESSARY_SAFE_CALL")
fun Settings.repaired(repairs: MutableList<String>): Settings {
    val default = Settings()

    fun int(name: String, value: Int, range: IntRange, fallback: Int): Int {
        if (value in range) return value
        repairs.add("$name: $value -> $fallback")
        return fallback
    }

    fun texts(name: String, values: List<String>, fallback: List<String>): List<String> {
        val kept = (values as List<String?>).filterNotNull().filter { it.isNotBlank() }
        if (kept.size == values.size) return values
        repairs.add("$name: ${values.size - kept.size} texte(s) vide(s)")
        return kept.ifEmpty { fallback }
    }

    val boost = if (crop.boost.isFinite() && crop.boost in 0f..Settings.MAX_BOOST) crop.boost else {
        repairs.add("crop.boost: ${crop.boost} -> ${default.crop.boost}")
        default.crop.boost
    }
    val plant = if (Plants.find(crop.plant) != null) crop.plant else {
        repairs.add("crop.plant: '${crop.plant}' -> ${default.crop.plant}")
        default.crop.plant
    }
    // La durée connue juste en dessous : arroser trop tôt vaut mieux que trop tard
    val water = if (crop.waterMinutes in Settings.WATER_DURATIONS) crop.waterMinutes else {
        val nearest = Settings.WATER_DURATIONS.lastOrNull { it <= crop.waterMinutes } ?: Settings.WATER_DURATIONS.first()
        repairs.add("crop.waterMinutes: ${crop.waterMinutes} -> $nearest")
        nearest
    }

    val knownPots = mutableSetOf<Spot>()
    val validStations = (stations as List<Station?>).filterNotNull()
        .map { Station((it.name ?: "").trim(), it.enabled, (it.pots as List<Pot?>?).orEmpty().filterNotNull()) }
        .filter { it.name.isNotEmpty() }
        .distinctBy { it.name.lowercase() }
        .take(Settings.MAX_STATIONS)
        .map { station -> station.copy(pots = station.pots.take(Settings.MAX_POTS).filter { knownPots.add(it.spot) }) }
    if (validStations.size != stations.size) {
        repairs.add("stations: ${stations.size} -> ${validStations.size} (vides ou en double)")
    }

    val knownChests = mutableSetOf<Spot>()
    val validChests = (chests as List<Chest?>).filterNotNull()
        .map { it.copy(home = (it.home ?: "").trim()) }
        .filter { it.home.isNotEmpty() && knownChests.add(it.spot) }
        .take(Settings.MAX_CHESTS)
    if (validChests.size != chests.size) repairs.add("chests: ${chests.size} -> ${validChests.size} (sans home ou en double)")

    val day = 0..(24 * 60 - 1)
    val delay = 0..60_000
    val attempts = 1..100
    val validPrices = (prices as Map<String, PlantPrice?>).filter { (id, price) ->
        Plants.find(id) != null && price != null && listOf(price.cost, price.revenue).all { it.isFinite() && it >= 0 }
    } as Map<String, PlantPrice>
    if (validPrices.size != prices.size) repairs.add("prices: ${prices.size - validPrices.size} prix invalide(s)")

    return Settings(
        version = Settings.VERSION,
        server = server.copy(address = server.address.trim().ifEmpty { default.server.address }),
        crop = CropSettings(plant, boost, water),
        stations = validStations,
        chests = validChests,
        homes = Homes(homes.buckets.trim(), homes.backup.trim(), homes.seeds.trim(), homes.movement.trim()),
        buckets = buckets.copy(
            target = int("buckets.target", buckets.target, 1..16, default.buckets.target),
            singleStart = int("buckets.singleStart", buckets.singleStart, day, default.buckets.singleStart),
            singleEnd = int("buckets.singleEnd", buckets.singleEnd, day, default.buckets.singleEnd),
        ),
        schedule = schedule.copy(
            restartStart = int("schedule.restartStart", schedule.restartStart, day, default.schedule.restartStart),
            restartEnd = int("schedule.restartEnd", schedule.restartEnd, day, default.schedule.restartEnd),
            harvestMarginMinutes = int("schedule.harvestMarginMinutes", schedule.harvestMarginMinutes, 0..120, default.schedule.harvestMarginMinutes),
            eventPauseMinutes = int("schedule.eventPauseMinutes", schedule.eventPauseMinutes, 1..1440, default.schedule.eventPauseMinutes),
            notReadyPauseMinutes = int("schedule.notReadyPauseMinutes", schedule.notReadyPauseMinutes, 1..1440, default.schedule.notReadyPauseMinutes),
            reconnectPauseSeconds = int("schedule.reconnectPauseSeconds", schedule.reconnectPauseSeconds, 5..3600, default.schedule.reconnectPauseSeconds),
        ),
        timings = Timings(
            afterTeleportMs = int("timings.afterTeleportMs", timings.afterTeleportMs, delay, default.timings.afterTeleportMs),
            menuSettleMs = int("timings.menuSettleMs", timings.menuSettleMs, delay, default.timings.menuSettleMs),
            firstStationExtraMs = int("timings.firstStationExtraMs", timings.firstStationExtraMs, delay, default.timings.firstStationExtraMs),
            farTeleportExtraMs = int("timings.farTeleportExtraMs", timings.farTeleportExtraMs, delay, default.timings.farTeleportExtraMs),
            betweenStationsMs = int("timings.betweenStationsMs", timings.betweenStationsMs, delay, default.timings.betweenStationsMs),
            betweenBucketsMs = int("timings.betweenBucketsMs", timings.betweenBucketsMs, delay, default.timings.betweenBucketsMs),
            teleportTimeoutSeconds = int("timings.teleportTimeoutSeconds", timings.teleportTimeoutSeconds, 1..600, default.timings.teleportTimeoutSeconds),
            bucketRefillTimeoutSeconds = int("timings.bucketRefillTimeoutSeconds", timings.bucketRefillTimeoutSeconds, 1..600, default.timings.bucketRefillTimeoutSeconds),
        ),
        limits = limits.copy(
            menuAttempts = int("limits.menuAttempts", limits.menuAttempts, attempts, default.limits.menuAttempts),
            chestAttempts = int("limits.chestAttempts", limits.chestAttempts, attempts, default.limits.chestAttempts),
            harvestAttempts = int("limits.harvestAttempts", limits.harvestAttempts, attempts, default.limits.harvestAttempts),
            stationFailures = int("limits.stationFailures", limits.stationFailures, attempts, default.limits.stationFailures),
            bucketsPerStation = int("limits.bucketsPerStation", limits.bucketsPerStation, 1..1000, default.limits.bucketsPerStation),
            errorRetrySeconds = int("limits.errorRetrySeconds", limits.errorRetrySeconds, 1..3600, default.limits.errorRetrySeconds),
        ),
        autoReply = autoReply.copy(
            windowSeconds = int("autoReply.windowSeconds", autoReply.windowSeconds, 0..3600, default.autoReply.windowSeconds),
            username = autoReply.username.trim(),
            damnFriends = texts("autoReply.damnFriends", autoReply.damnFriends, emptyList()),
        ),
        alerts = alerts,
        hud = hud.copy(corner = hud.corner ?: default.hud.corner),
        serverTexts = serverTexts.copy(
            stationFull = serverTexts.stationFull.ifBlank { default.serverTexts.stationFull },
            teleported = serverTexts.teleported.ifBlank { default.serverTexts.teleported },
            ownTeleport = serverTexts.ownTeleport.ifBlank { default.serverTexts.ownTeleport },
            forcedTeleport = texts("serverTexts.forcedTeleport", serverTexts.forcedTeleport, default.serverTexts.forcedTeleport),
            maybeForcedTeleport = texts("serverTexts.maybeForcedTeleport", serverTexts.maybeForcedTeleport, emptyList()),
            teleportRequest = texts("serverTexts.teleportRequest", serverTexts.teleportRequest, emptyList()),
        ),
        prices = validPrices,
    )
}
