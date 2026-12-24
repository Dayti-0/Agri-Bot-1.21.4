package fr.nix.agribot.gametest

import com.mojang.brigadier.arguments.StringArgumentType
import fr.nix.agribot.AgriBotClient
import fr.nix.agribot.action.ActionManager
import fr.nix.agribot.bot.AutoStartManager
import fr.nix.agribot.bot.BotCore
import fr.nix.agribot.bucket.BucketDepositPlan
import fr.nix.agribot.inventory.InventoryManager
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.minecraft.client.gui.screen.GameMenuScreen
import net.minecraft.client.gui.screen.ingame.HandledScreen
import net.minecraft.inventory.SimpleInventory
import net.minecraft.item.ItemStack
import net.minecraft.item.Items
import net.minecraft.screen.GenericContainerScreenHandler
import net.minecraft.screen.SimpleNamedScreenHandlerFactory
import net.minecraft.server.command.CommandManager
import net.minecraft.text.Text
import java.util.Collections

/**
 * Fait agir le mod dans un monde solo et sur un serveur local, jamais sur le vrai serveur.
 */
class JeuGameTest : FabricClientGameTest {
    /** Mots de passe recus par le serveur local */
    private val receivedPasswords: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** Homes demandes au serveur local */
    private val receivedHomes: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override fun runTest(context: ClientGameTestContext) = context.thenTitleScreen {
        context.runOnClient<RuntimeException> { prepareConfig() }
        recordCommand("login", receivedPasswords)
        recordCommand("home", receivedHomes)

        context.worldBuilder().create().use { world ->
            world.clientWorld.waitForChunksDownload()
            noPasswordInSingleplayer(context)
            depositKeepsOneBucketInHotbar(context) { action -> world.server.runOnServer<RuntimeException> { action(it) } }
        }

        context.worldBuilder().createServer().use { server ->
            server.connect().use { connection ->
                connection.clientWorld.waitForChunksDownload()
                passwordOnlyOnConfiguredServer(context)
            }
        }
    }

    /** Ajoute au serveur local une commande a un argument, et note ce qu'elle recoit */
    private fun recordCommand(name: String, received: MutableList<String>) {
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            dispatcher.register(
                CommandManager.literal(name).then(
                    CommandManager.argument("texte", StringArgumentType.word()).executes {
                        received.add(StringArgumentType.getString(it, "texte"))
                        1
                    }
                )
            )
        }
    }

    private fun startBotAfterConnection(context: ClientGameTestContext) {
        context.runOnClient<RuntimeException> { AutoStartManager.setAutoStartEnabled(true) }
        context.waitTicks(80)
    }

    private fun noPasswordInSingleplayer(context: ClientGameTestContext) {
        startBotAfterConnection(context)
        check(!AgriBotClient.config.botEnabled, "le bot ne doit pas demarrer en solo")
        checkEquals(emptyList<String>(), receivedPasswords.toList(), "mots de passe recus en solo")
    }

    private fun passwordOnlyOnConfiguredServer(context: ClientGameTestContext) {
        // Le joueur est sur un autre serveur que celui de la configuration
        startBotAfterConnection(context)
        check(!AgriBotClient.config.botEnabled, "le demarrage automatique doit etre annule")
        context.runOnClient<RuntimeException> {
            AgriBotClient.config.botEnabled = true
            BotCore.startSession()
        }
        context.waitTicks(20)
        context.runOnClient<RuntimeException> { AgriBotClient.stopEverything() }
        checkEquals(emptyList<String>(), receivedPasswords.toList(), "mots de passe recus par un autre serveur")

        // Le serveur de la configuration est maintenant celui du joueur
        val address = context.computeOnClient<String, RuntimeException> { it.currentServerEntry!!.address }
        setServerAddress(address)
        startBotAfterConnection(context)
        checkEquals(listOf("mot-de-passe-de-test"), receivedPasswords.toList(), "mots de passe recus par le bon serveur")

        // La session commence: premiere station, ou coffre de seaux selon l'heure
        // (de 5h40 a 6h40, le bot se deconnecte pour laisser le serveur redemarrer)
        if (AgriBotClient.config.isServerRestartPeriod()) {
            context.runOnClient<RuntimeException> { AgriBotClient.stopEverything() }
            return
        }
        context.waitTicks(120)
        check(receivedHomes.firstOrNull() in listOf("station1", "coffre"), "premier home demande: $receivedHomes")

        // Arret depuis le menu pause
        context.setScreen { GameMenuScreen(true) }
        context.waitTicks(3)
        context.takeScreenshot("menu-pause")
        context.clickScreenButton("Stop AgriBot")
        context.waitTicks(3)
        context.runOnClient<RuntimeException> {
            check(!AgriBotClient.isRunning() && !AgriBotClient.config.botEnabled, "le bot doit etre arrete")
            check(it.player != null, "le joueur doit rester connecte")
            check(it.currentScreen!!.button("Stop AgriBot") == null, "Stop AgriBot doit disparaitre")
        }
        context.setScreen { null }
        setServerAddress(NO_SERVER)
    }

    private fun depositKeepsOneBucketInHotbar(
        context: ClientGameTestContext,
        onServer: ((net.minecraft.server.MinecraftServer) -> Unit) -> Unit
    ) {
        val chest = SimpleInventory(27)
        onServer { server ->
            val player = server.playerManager.playerList.first()
            player.inventory.setStack(0, ItemStack(Items.BUCKET, 16))
            player.inventory.setStack(9, ItemStack(Items.WATER_BUCKET))
            player.openHandledScreen(SimpleNamedScreenHandlerFactory({ syncId, inventory, _ ->
                GenericContainerScreenHandler.createGeneric9x3(syncId, inventory, chest)
            }, Text.literal("Coffre")))
        }
        context.waitForScreen(HandledScreen::class.java)
        context.waitTicks(5)

        val plan = context.computeOnClient<BucketDepositPlan, RuntimeException> {
            checkEquals(17, InventoryManager.countBucketsInPlayerInventoryInChestMenu(), "seaux avant depot")
            checkEquals(0, InventoryManager.findEmptySlotInChest(), "premier slot vide du coffre")
            checkEquals(-1, InventoryManager.findFirstBucketSlotInChest(), "coffre sans seau")
            BucketDepositPlan.create(InventoryManager.findBucketStacksInChestMenu(), toKeep = 1)
        }

        // Memes clics que le bot
        fun click(action: () -> Unit) {
            context.runOnClient<RuntimeException> { action() }
            context.waitTicks(2)
        }
        plan.wholeStacks.forEach { slot -> click { ActionManager.shiftClickSlot(slot) } }
        val partial = plan.partialStack!!
        val chestSlot = context.computeOnClient<Int, RuntimeException> { InventoryManager.findEmptySlotInChest() }
        click { ActionManager.leftClickSlot(partial.slotIndex) }
        repeat(partial.count) { click { ActionManager.rightClickSlot(chestSlot) } }
        click { ActionManager.leftClickSlot(partial.slotIndex) }
        context.runOnClient<RuntimeException> {
            checkEquals(1, InventoryManager.countBucketsInPlayerInventoryInChestMenu(), "seaux gardes")
            check(InventoryManager.isCursorEmpty(), "la souris ne doit plus rien tenir")
        }
        click { ActionManager.closeScreen() }
        context.waitTicks(5)

        onServer { server ->
            val player = server.playerManager.playerList.first()
            checkEquals(1, player.inventory.getStack(0).count, "seaux dans la hotbar, cote serveur")
            checkEquals(16, (0 until 27).sumOf { chest.getStack(it).count }, "seaux dans le coffre, cote serveur")
            check(player.currentScreenHandler === player.playerScreenHandler, "le coffre doit etre ferme cote serveur")
        }
    }
}
