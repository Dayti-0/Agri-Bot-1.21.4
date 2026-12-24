package fr.nix.agribot.gametest

import fr.nix.agribot.AgriBotClient
import fr.nix.agribot.bot.PreConnectionTimer
import fr.nix.agribot.config.AgriConfig
import fr.nix.agribot.config.StatsConfig
import fr.nix.agribot.gui.AutoResponseScreen
import fr.nix.agribot.gui.ConfigScreen
import fr.nix.agribot.gui.StatsScreen
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.screen.TitleScreen
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen

/**
 * Ouvre les ecrans du mod dans le vrai client et verifie leurs boutons et leurs champs.
 */
class EcransGameTest : FabricClientGameTest {
    override fun runTest(context: ClientGameTestContext) = context.thenTitleScreen {
        context.runOnClient<RuntimeException> { prepareConfig() }
        damagedConfigKeepsItsBackup(context)
        layoutsFitEveryWindow(context)
        configKeepsWhatIsTyped(context)
        statsNeedTwoClicksToReset(context)
        stopCancelsTheConnectionTimer(context)
    }

    private fun damagedConfigKeepsItsBackup(context: ClientGameTestContext) = context.runOnClient<RuntimeException> {
        val folder = FabricLoader.getInstance().configDir.toFile()
        AgriBotClient.config.save()  // Le backup contient maintenant la configuration complete
        folder.resolve("agribot.json").writeText("{ fichier coupe")
        val restored = AgriConfig.load()
        checkEquals("mot-de-passe-de-test", restored.loginPassword, "mot de passe restaure")
        checkEquals(listOf("station1"), restored.getActiveStations(), "stations restaurees")
        useConfig(restored)
        checkEquals("{ fichier coupe", folder.resolve("agribot.json.corrompu").readText(), "copie du fichier illisible")
    }

    private fun layoutsFitEveryWindow(context: ClientGameTestContext) {
        val screens = listOf<Pair<String, () -> Screen>>(
            "config" to { ConfigScreen(null) },
            "auto-reponse" to { AutoResponseScreen(null) },
            "stats" to { StatsScreen(null) },
        )
        // Taille de la fenetre et taille d'interface (0 = automatique, la plus grande)
        for ((width, height, scale) in listOf(Triple(854, 480, 0), Triple(1920, 1080, 0), Triple(1920, 1080, 3), Triple(1920, 1080, 2))) {
            context.input.resizeWindow(width, height)
            context.runOnClient<RuntimeException> {
                it.options.guiScale.value = scale
                it.onResolutionChanged()
            }
            for ((name, screen) in screens) {
                context.setScreen { screen() }
                context.waitTicks(3)
                context.takeScreenshot("$name-${width}x$height-$scale")
                context.runOnClient<RuntimeException> { it.currentScreen!!.checkLayout(name) }
            }
        }
        context.runOnClient<RuntimeException> { it.options.guiScale.value = 0 }
        context.input.resizeWindow(854, 480)
    }

    private fun configKeepsWhatIsTyped(context: ClientGameTestContext) {
        val password = "p".repeat(50)
        context.setScreen { ConfigScreen(TitleScreen()) }
        context.runOnClient<RuntimeException> { client ->
            val screen = client.currentScreen!!
            screen.field("Password").text = password
            screen.field("Boost").text = "29,5"
            screen.field("Coffre").text = " coffre2 "
            screen.field("Station 1").text = "station-b"
        }
        context.clickScreenButton(">")
        // Aller-retour vers un autre ecran, puis changement de taille
        context.clickScreenButton("Stats")
        context.clickScreenButton("Fermer")
        context.input.resizeWindow(1280, 720)
        context.waitTicks(3)
        // Faire defiler jusqu'a la fin: les stations cachees sont gardees aussi
        context.runOnClient<RuntimeException> { client ->
            repeat(40) { client.currentScreen!!.mouseScrolled(0.0, 0.0, 0.0, -1.0) }
            check(client.currentScreen!!.widgets().any { it.message.string == "Station 30" }, "la station 30 doit etre visible")
        }
        val plantBefore = AgriBotClient.config.selectedPlant
        context.clickScreenButton("Sauvegarder")
        context.runOnClient<RuntimeException> {
            val config = AgriBotClient.config
            checkEquals(password, config.loginPassword, "mot de passe")
            checkEquals(29.5f, config.growthBoost, "boost")
            checkEquals("coffre2", config.homeCoffre, "coffre")
            checkEquals(listOf("station-b"), config.getActiveStations(), "stations")
            check(config.selectedPlant != plantBefore, "la plante choisie doit etre gardee")
        }
        context.input.resizeWindow(854, 480)
    }

    private fun statsNeedTwoClicksToReset(context: ClientGameTestContext) {
        context.runOnClient<RuntimeException> {
            StatsConfig.get().recordStation("Brocoli")
            StatsConfig.get().incrementSessionCount("Brocoli")
        }
        context.setScreen { StatsScreen(null) }
        context.waitTicks(2)
        context.takeScreenshot("stats-remplies")
        context.clickScreenButton("Reinitialiser")
        checkEquals(1, StatsConfig.get().totalSessions, "sessions apres un clic")
        context.clickScreenButton("Tout effacer ?")
        checkEquals(0, StatsConfig.get().totalSessions, "sessions apres deux clics")
    }

    private fun stopCancelsTheConnectionTimer(context: ClientGameTestContext) {
        context.setScreen { MultiplayerScreen(TitleScreen()) }
        context.waitTicks(3)
        context.runOnClient<RuntimeException> { check(it.currentScreen!!.button("Stop") == null, "Stop doit etre cache") }

        AgriBotClient.config.startupDelayMinutes = 10
        context.clickScreenButton("AgriBot")
        context.waitTicks(3)
        context.takeScreenshot("serveurs-minuteur")
        context.runOnClient<RuntimeException> {
            check(PreConnectionTimer.isActive, "le minuteur doit tourner")
            check(it.currentScreen!!.button("Stop") != null, "Stop doit etre visible")
        }
        context.clickScreenButton("Stop")
        context.waitTicks(2)
        context.runOnClient<RuntimeException> {
            check(!PreConnectionTimer.isActive, "le minuteur doit etre annule")
            check(it.currentScreen!!.button("Stop") == null, "Stop doit disparaitre")
        }
        AgriBotClient.config.startupDelayMinutes = 0
    }
}
