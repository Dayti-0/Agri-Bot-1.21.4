package fr.nix.agribot.gametest

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext

/** Tous les tests en jeu : ./gradlew runClientGameTest. Les captures vont dans build/run/clientGameTest/screenshots. */
class AgriBotGameTest : FabricClientGameTest {
    override fun runTest(context: ClientGameTestContext) {
        context.onClient { resetMod() }
        PanelGameTest().play(context)
        FarmGameTest().play(context)
        context.endOfScenarios()
    }
}
