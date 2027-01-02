package fr.nix.agribot.core

import fr.nix.agribot.core.bot.BotListener
import fr.nix.agribot.core.bot.FarmBot
import fr.nix.agribot.core.bot.Neighbourhood
import fr.nix.agribot.core.chat.AutoReply
import fr.nix.agribot.core.chat.ChatText
import fr.nix.agribot.core.chat.MistralAi
import fr.nix.agribot.core.chat.ReplyAi
import fr.nix.agribot.core.config.ChestsFound
import fr.nix.agribot.core.config.LegacyImport
import fr.nix.agribot.core.config.Problem
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.findProblems
import fr.nix.agribot.core.config.followHomes
import fr.nix.agribot.core.config.followStations
import fr.nix.agribot.core.config.gathered
import fr.nix.agribot.core.config.repaired
import fr.nix.agribot.core.farm.ChestPicker
import fr.nix.agribot.core.farm.FarmLedger
import fr.nix.agribot.core.farm.FarmMemory
import fr.nix.agribot.core.farm.FarmWatcher
import fr.nix.agribot.core.farm.Planner
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.server.Identification
import fr.nix.agribot.core.server.ServerAddress
import fr.nix.agribot.core.server.ServerSignals
import fr.nix.agribot.core.stats.FarmStats
import fr.nix.agribot.core.stats.StatsBook
import fr.nix.agribot.core.stats.repaired
import fr.nix.agribot.core.storage.JsonStore
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.time.Clock
import java.time.ZoneId
import java.util.concurrent.Executor

/**
 * Toutes les pièces du mod, assemblées. L'interface et le jeu passent par ici.
 * À utiliser seulement depuis le thread du jeu.
 *
 * @param configFolder Dossier config du jeu
 * @param writer Exécute les écritures de fichiers
 */
class AgriCore(
    configFolder: Path,
    val game: Game,
    notifier: Notifier,
    val journal: Journal,
    val clock: Clock = Clock.systemUTC(),
    val zone: ZoneId = ZoneId.systemDefault(),
    writer: Executor = Executor { it.run() },
    ai: ReplyAi? = null,
) {
    val folder: Path = configFolder.resolve("agribot")
    val legacy = LegacyImport(configFolder, journal)

    private val settingsStore = JsonStore(folder.resolve("settings.json"), Settings::class.java, journal, writer = writer, defaults = ::Settings, repair = Settings::repaired)
    private val secretsStore = JsonStore(folder.resolve("secrets.json"), Secrets::class.java, journal, secret = true, writer = writer, defaults = ::Secrets)
    private val statsStore = JsonStore(folder.resolve("stats.json"), FarmStats::class.java, journal, writer = writer, defaults = ::FarmStats, repair = FarmStats::repaired)
    private val memoryStore = JsonStore(folder.resolve("memory.json"), FarmMemory::class.java, journal, writer = writer, defaults = ::FarmMemory)

    /** Le mod n'avait encore aucun réglage au lancement du jeu */
    val isFirstLaunch: Boolean = !settingsStore.exists()

    var settings: Settings = settingsStore.load()
        private set
    var secrets: Secrets = secretsStore.load()
        private set

    val stats = StatsBook(statsStore, clock)
    val ledger = FarmLedger(memoryStore, clock)
    val planner = Planner(zone)
    val signals = ServerSignals { settings.serverTexts }
    private val identification = Identification(game, clock)

    val autoReply = AutoReply(
        settings = { settings.autoReply },
        accountName = game::playerName,
        ai = ai ?: MistralAi({ secrets.apiKey }),
        send = { if (isOnServer) game.say(it) },
        onBotQuestion = { line ->
            notifier.notify(NoticeKind.WARNING, msg("agribot.notice.bot_question"), msg("agribot.notice.bot_question.text", line.author, line.text), callPlayer = true)
        },
        journal = journal,
        clock = clock,
    )

    val bot = FarmBot(
        game, { settings }, { secrets }, signals, identification, ledger, stats, planner, journal, notifier,
        object : BotListener {
            override fun onConnecting() = autoReply.onConnecting()
            override fun onArrived() = autoReply.onArrived()
            override fun onLeft() = autoReply.reset()
            override fun onStationsFound(found: Neighbourhood) = gather(found)
            override fun onChestsFound(found: ChestsFound) = save(settings.copy(chests = settings.chests.gathered(found)))
        },
        clock, zone,
    )

    val watcher = FarmWatcher(game, { settings }, signals, ledger, stats, journal)
    val chestPicker = ChestPicker(game, { settings }, watcher::lastHome) { save(settings.copy(chests = it)) }

    init {
        if (isFirstLaunch) importOldFiles()
    }

    /** Le joueur est sur le serveur configuré, au hub ou en jeu */
    val isOnServer: Boolean get() = game.link == Link.ONLINE && ServerAddress.same(game.serverAddress, settings.server.address)

    val problems: List<Problem> get() = findProblems(settings, secrets)

    private fun importOldFiles() {
        val old = legacy.read()
        if (old != null) {
            val repairs = mutableListOf<String>()
            settings = old.settings.repaired(repairs)
            repairs.forEach { journal.warn("agribot.log.file_repaired", "agribot.json", it) }
            secrets = old.secrets
            secretsStore.save(secrets)
            if (!old.stats.isEmpty) stats.replace(old.stats)
            journal.info("agribot.log.imported", settings.stations.size)
        }
        settingsStore.save(settings)
    }

    /** Applique et enregistre de nouveaux réglages. */
    fun save(newSettings: Settings, newSecrets: Secrets = secrets) = save(newSettings, newSecrets, doubles = emptyMap())

    private fun save(newSettings: Settings, newSecrets: Secrets, doubles: Map<String, Spot>) {
        val repairs = mutableListOf<String>()
        val repaired = newSettings.repaired(repairs)
        repairs.forEach { journal.warn("agribot.log.setting_fixed", it) }
        val valid = repaired.copy(chests = repaired.chests.followHomes(settings.stations, repaired.stations, doubles))
        ledger.renameStations(followStations(settings.stations, valid.stations, doubles))
        if (valid != settings) settingsStore.save(valid)
        if (newSecrets != secrets) secretsStore.save(newSecrets)
        settings = valid
        secrets = newSecrets
    }

    /** Enregistre les stations et les coffres trouvés autour d'un home. Ce que le mod sait déjà d'eux les suit. */
    private fun gather(found: Neighbourhood) {
        val stations = settings.stations.gathered(found.home, found.pots, found.doubles)
        save(settings.copy(stations = stations, chests = settings.chests.gathered(found.chests)), secrets, found.doubles)
        val removed = found.doubles.keys.filter { !it.equals(found.home, ignoreCase = true) }
        if (removed.isNotEmpty()) journal.info("agribot.log.homes_replaced", found.home, removed.joinToString())
    }

    /**
     * Message affiché dans le chat.
     * @param fromPlayer Message signé d'un joueur, et non une annonce du serveur
     */
    fun onMessage(text: String, fromPlayer: Boolean) = guarded("message") {
        val line = ChatText.parse(text)
        // Un joueur qui écrit « téléportation » dans le chat ne doit pas arrêter le bot
        if (!fromPlayer && (line == null || !game.isPlayerListed(line.author))) {
            val message = ChatText.withoutColors(text)
            signals.onServerMessage(message)
            identification.onServerMessage(message)
        }
        if (line != null) autoReply.onMessage(line)
    }

    /** Commande envoyée par le joueur ou par le bot, sans le « / » */
    fun onCommand(command: String) = guarded("command") {
        identification.onCommand(command)
        if (!bot.isActing) watcher.onCommand(command)
    }

    /** Clic droit du joueur ou du bot sur un bloc */
    fun onUse(block: Spot) = guarded("use") {
        if (bot.isActing) return@guarded
        watcher.onUse(block)
        chestPicker.onUse(block)
    }

    /** À appeler à chaque tick du jeu */
    fun tick() {
        guarded("bot") { bot.tick() }
        guarded("autoReply") { autoReply.tick() }
        guarded("watcher") { if (bot.isActing) watcher.reset() else watcher.tick() }
        guarded("chestPicker") { if (bot.isActing || !isOnServer) chestPicker.reset() else chestPicker.tick() }
    }

    private val brokenParts = mutableSetOf<String>()

    /** Une erreur du mod ne doit jamais faire planter le jeu. Elle est écrite une fois, pas à chaque tick. */
    private inline fun guarded(part: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            if (brokenParts.add(part)) {
                logger.error("Erreur dans {}", part, e)
                journal.error("agribot.log.crash", "$part: $e")
            }
        }
    }

    private companion object {
        val logger = LoggerFactory.getLogger("agribot")
    }
}
