package fr.nix.agribot.gametest

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.Homes
import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.farm.FarmMemory
import fr.nix.agribot.core.farm.StationRecord
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.stats.FarmStats
import fr.nix.agribot.core.stats.PlantTotals
import fr.nix.agribot.core.stats.SessionSummary
import fr.nix.agribot.core.storage.JsonStore
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Le mod après quelques semaines d'utilisation, avec ses propres fichiers et une horloge arrêtée.
 * Il ne sert qu'à photographier l'interface.
 *
 * @param isGrowing Toutes les stations poussent encore : une fois démarré, le bot attend
 */
fun demoFarm(game: Game, isGrowing: Boolean): AgriCore {
    val clock = Clock.fixed(Instant.parse("2026-12-26T13:20:00Z"), ZoneId.of("Europe/Paris"))
    fun ago(minutes: Int) = clock.instant().minus(Duration.ofMinutes(minutes.toLong())).toEpochMilli()

    val horseshoe = (2..8 step 2).map { Spot(0, 64, it) } + (2..6 step 2).map { Spot(it, 64, 10) } + (8 downTo 2 step 2).map { Spot(8, 64, it) }
    val stations = (1..4).map { Station("station$it") } + Station("ferme", pots = horseshoe.mapIndexed { index, pot -> Pot(pot, enabled = index != 7) }) + Station("serre_du_fond")
    val names = stations.flatMap { it.stops }.map { it.name }
    val records = names.mapIndexed { index, name ->
        val growing = StationRecord("Brocoli", plantedAt = ago(140 - index), harvestedAt = ago(141 - index), wateredAt = ago(140 - index))
        name to when {
            isGrowing -> growing
            index == 3 -> growing.copy(plantedAt = ago(200), harvestedAt = ago(100))
            index == 5 -> growing.copy(wateredAt = ago(800))
            index == 8 -> growing.copy(failedAt = ago(5))
            index == 9 -> StationRecord()
            index == 10 -> StationRecord("Iris Pyrobrase", plantedAt = ago(500), harvestedAt = ago(501), wateredAt = ago(400))
            else -> growing
        }
    }.toMap()
    val sessions = (0 until 34).map { index ->
        val isLoss = index in 8..11
        val start = ago((34 - index) * 340)
        SessionSummary(start, start + 11 * 60_000, if (isLoss) "Zucchini" else "Brocoli", 15, 15, if (index % 2 == 0) 15 else 0, 0, if (isLoss) -9450.0 else 90_000.0 + index * 7919 % 45_000)
    }
    val plants = mapOf(
        "Brocoli" to PlantTotals(1240, 1238, 15_624_000.0, 1_600_115.0),
        "Zucchini" to PlantTotals(12, 12, 1350.0, 10_800.0),
        "Orchidee Abyssale" to PlantTotals(96, 97, 1_165_536.0, 698_400.0),
    )

    val folder = Files.createTempDirectory("agribot-demo")
    val chests = listOf(Chest("ferme", Spot(-2, 64, 1), buckets = true), Chest("ferme", Spot(10, 64, 6), seeds = true), Chest("serre_du_fond", Spot(-1280, -12, 2047)))
    folder.write("settings.json", Settings(stations = stations, chests = chests, homes = Homes("coffre", "coffre2", "graines", "")))
    folder.write("secrets.json", Secrets(PASSWORD, "cle-api-inventee"))
    folder.write("memory.json", FarmMemory(records))
    folder.write("stats.json", FarmStats(since = ago(40 * 24 * 60), sessions = 134, plants = plants, recent = sessions))

    val journal = Journal(clock)
    journal.info("agribot.log.started", 15, "Brocoli")
    journal.info("agribot.log.connecting", "play.survivalworld.fr")
    journal.info("agribot.log.arrived")
    names.take(4).forEach { journal.info("agribot.log.watered", it, 7) }
    journal.warn("agribot.log.station_failed", "ferme 1", 1, 3, msg("agribot.error.pot_hidden"))
    names.drop(4).take(8).forEach { journal.info("agribot.log.watered", it, 7) }
    journal.error("agribot.log.error", msg("agribot.error.hub_menu"))
    return AgriCore(folder, game, { _, _, _, _ -> }, journal, clock, clock.zone)
}

private fun Path.write(name: String, value: Any) {
    val file = resolve("agribot").resolve(name)
    Files.createDirectories(file.parent)
    Files.writeString(file, JsonStore.GSON.toJson(value))
}
