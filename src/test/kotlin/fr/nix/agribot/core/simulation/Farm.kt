package fr.nix.agribot.core.simulation

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.NoticeKind
import fr.nix.agribot.core.bot.Phase
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.journal.Journal
import org.junit.jupiter.api.Assertions.assertTrue
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/** Le mod complet branché sur un serveur simulé. */
class Farm(
    start: String = "2026-03-10T14:00",
    latency: Int = 2,
    val folder: Path = Files.createTempDirectory("agribot-test"),
) {
    val zone: ZoneId = ZoneId.of("Europe/Paris")
    val clock = FakeClock(LocalDateTime.parse(start).atZone(zone).toInstant(), zone)
    val server = FakeServer(clock, zone, latency)
    val journal = Journal(clock, capacity = 5000)
    val notices = mutableListOf<Pair<NoticeKind, Msg>>()

    var core = newCore()
        private set
    val bot get() = core.bot

    private fun newCore() = AgriCore(folder, server, { kind, title, _, _ -> notices.add(kind to title) }, journal, clock, zone)
        .also { core ->
            server.onMessage = { core.onMessage(it, fromPlayer = false) }
            server.onCommand = core::onCommand
            server.onUse = core::onUse
        }

    /** Ferme et relance le jeu : seule la mémoire enregistrée reste */
    fun restartGame() {
        server.disconnect()
        core = newCore()
    }

    fun configure(change: (Settings) -> Settings = { it }) {
        val stations = server.places.filterValues { it.station != null }.keys.map { Station(it) }
        val settings = Settings(
            server = core.settings.server.copy(address = server.address),
            stations = stations,
            homes = core.settings.homes.copy(buckets = "", seeds = ""),
        )
        core.save(change(settings), Secrets(password = server.password))
    }

    fun tick(count: Int = 1) = repeat(count) {
        clock.advance(TICK)
        server.tick()
        core.tick()
    }

    fun runUntil(what: String, maxMinutes: Int = 60, condition: () -> Boolean) {
        repeat(maxMinutes * 60 * 20) {
            if (condition()) return
            tick()
        }
        assertTrue(condition()) { "Toujours pas après $maxMinutes min : $what\n${report()}" }
    }

    /** Laisse passer le temps jusqu'au départ prévu, puis travaille jusqu'à la pause suivante */
    fun nextSession() {
        skipToDeparture()
        runUntil("départ") { bot.isActing }
        runUntil("fin du passage", maxMinutes = 120) { !bot.isActing }
    }

    fun skipToDeparture() {
        runUntil("attente") { bot.phase == Phase.WAITING && bot.plan != null }
        val wait = bot.plan!!.at - clock.millis() - 1000
        if (wait > 0) {
            // Par petits bonds : le serveur simulé fait pousser les plantes minute par minute
            clock.advance(Duration.ofMillis(wait))
        }
    }

    fun journalKeys(): List<String> = journal.entries.map { it.text.key }

    /** Homes demandés par le bot, dans l'ordre */
    fun homes(): List<String> = server.commands.filter { it.startsWith("home ") }.map { it.removePrefix("home ") }

    fun report(): String = "phase=${bot.phase} tâche=${bot.task} plan=${bot.plan} arrêt=${bot.stopReason} attention=${bot.attention}\n" +
        journal.entries.takeLast(25).joinToString("\n") { "${it.time.atZone(zone).toLocalTime()} ${it.level} ${it.text}" }

    companion object {
        /** Onze pots de fleurs en U, dans l'ordre où un joueur les longe */
        val HORSESHOE: List<Spot> = (2..8 step 2).map { Spot(200, 64, it) } + (202..206 step 2).map { Spot(it, 64, 10) } + (8 downTo 2 step 2).map { Spot(208, 64, it) }

        /** Un home à l'entrée du U */
        val HORSESHOE_HOME = Position(202.5, 64.0, 0.5)

        val TICK: Duration = Duration.ofMillis(50)

        fun seeds(count: Int = 64) = Item("wheat_seeds", count)
    }
}
