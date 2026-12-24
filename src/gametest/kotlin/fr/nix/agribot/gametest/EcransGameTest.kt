package fr.nix.agribot.gametest

import fr.nix.agribot.gui.ConfigScreen
import fr.nix.agribot.gui.StatsScreen
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.gui.screen.TitleScreen
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen

/**
 * Ouvre les ecrans du mod dans le vrai client et prend une capture de chacun.
 */
class EcransGameTest : FabricClientGameTest {
    override fun runTest(context: ClientGameTestContext) {
        context.setScreen { MultiplayerScreen(TitleScreen()) }
        context.waitTicks(5)
        context.takeScreenshot("serveurs")
        context.setScreen { ConfigScreen(null) }
        context.waitTicks(5)
        context.takeScreenshot("config")
        context.setScreen { StatsScreen(null) }
        context.waitTicks(5)
        context.takeScreenshot("stats")
    }
}
