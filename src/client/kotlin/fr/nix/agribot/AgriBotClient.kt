package fr.nix.agribot

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.journal.JournalEntry
import fr.nix.agribot.core.journal.JournalFile
import fr.nix.agribot.core.journal.Level
import fr.nix.agribot.game.BackgroundWriter
import fr.nix.agribot.game.MinecraftGame
import fr.nix.agribot.game.toSpot
import fr.nix.agribot.ui.ChestButtons
import fr.nix.agribot.ui.Hud
import fr.nix.agribot.ui.Keys
import fr.nix.agribot.ui.Notices
import fr.nix.agribot.ui.ScreenButtons
import fr.nix.agribot.ui.kit.tr
import fr.nix.agribot.ui.panel.AgriScreen
import fr.nix.agribot.ui.panel.Tab
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.rendering.v1.HudLayerRegistrationCallback
import net.fabricmc.fabric.api.client.rendering.v1.IdentifiedLayer
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.screen.Screen
import net.minecraft.util.ActionResult
import net.minecraft.util.Identifier
import org.slf4j.LoggerFactory
import java.time.Clock

/** Point d'entrée du mod : assemble le cœur et l'interface, puis les relie aux événements du jeu. */
object AgriBotClient : ClientModInitializer {
    private val logger = LoggerFactory.getLogger("agribot")
    private val client: MinecraftClient get() = MinecraftClient.getInstance()

    lateinit var core: AgriCore
        private set

    private lateinit var game: MinecraftGame
    private lateinit var keys: Keys

    /** Pour le mixin qui empêche le bot de courir */
    @JvmStatic
    val isBotWalking: Boolean get() = game.isWalking

    override fun onInitializeClient() {
        val client = client
        val writer = BackgroundWriter()
        val journal = Journal(Clock.systemUTC())
        game = MinecraftGame(client, isPanel = { it is AgriScreen })
        core = AgriCore(FabricLoader.getInstance().configDir, game, Notices(client) { core.settings.alerts }, journal, writer = writer)

        keys = Keys(client, core) { openPanel(null) }
        val hud = Hud(client, core)
        HudLayerRegistrationCallback.EVENT.register { layers ->
            layers.attachLayerBefore(IdentifiedLayer.CHAT, Identifier.of("agribot", "status")) { context, counter -> hud.render(context, counter.getTickDelta(true)) }
        }
        ScreenButtons(client, core, ::openPanel).register()
        ChestButtons(client, core).register()

        ClientTickEvents.START_CLIENT_TICK.register { game.tick() }
        ClientTickEvents.END_CLIENT_TICK.register {
            keys.tick()
            core.tick()
            hud.tick()
        }
        ClientPlayConnectionEvents.JOIN.register { handler, _, _ -> game.onJoin(handler.getConnection()) }
        // Sans expéditeur, c'est peut-être le serveur qui parle
        ClientReceiveMessageEvents.CHAT.register { message, _, sender, _, _ -> core.onMessage(message.string, fromPlayer = sender != null) }
        ClientReceiveMessageEvents.GAME.register { message, overlay -> if (!overlay) core.onMessage(message.string, fromPlayer = false) }
        ClientSendMessageEvents.COMMAND.register { core.onCommand(it) }
        UseBlockCallback.EVENT.register { _, world, _, hit ->
            // En solo, le serveur du jeu passe aussi par ici
            if (world.isClient) core.onUse(hit.blockPos.toSpot())
            ActionResult.PASS
        }

        ClientLifecycleEvents.CLIENT_STARTED.register { writeJournal(journal, writer) }
        ClientLifecycleEvents.CLIENT_STOPPING.register { writer.finish() }
    }

    /** @param tab Page à montrer, ou la dernière ouverte */
    fun openPanel(parent: Screen?, tab: Tab? = null) = client.setScreen(AgriScreen(core, parent, keys.open, tab ?: AgriScreen.lastTab))

    /**
     * Écrit aussi le journal dans le fichier du mod et dans celui du jeu.
     * Les traductions ne sont prêtes qu'à la fin du lancement : les premières lignes attendent jusque-là.
     */
    private fun writeJournal(journal: Journal, writer: BackgroundWriter) {
        val file = JournalFile(core.folder.resolve("journal.log"), core.zone)
        fun write(entry: JournalEntry) {
            val text = core.secrets.redact(entry.text.tr())
            when (entry.level) {
                Level.INFO -> logger.info(text)
                Level.WARN -> logger.warn(text)
                Level.ERROR -> logger.error(text)
            }
            writer.execute { file.append(entry.time, entry.level, text) }
        }
        journal.entries.forEach(::write)
        journal.sink = ::write
    }
}
