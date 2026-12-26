package fr.nix.agribot.core.journal

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReportTest {
    private val farm = Farm()

    @Test
    fun `le rapport dit tout sauf les secrets`() {
        farm.server.addStation("serre")
        farm.server.give(0, Farm.seeds())
        farm.server.give(1, FakeServer.buckets(16))
        farm.configure()
        farm.core.save(farm.core.settings, farm.core.secrets.copy(mistralApiKey = "cle-mistral-1234"))
        farm.bot.start()
        farm.nextSession()
        // Même recopiés dans un message, les secrets ne sortent pas
        farm.journal.warn("Réponse du serveur : /login ${farm.server.password} refusé, cle-mistral-1234")

        val report = farm.core.diagnostic(listOf("AgriBot 2.0.0"), Msg::toString)

        for (expected in listOf("AgriBot 2.0.0", "serre", "Brocoli", "agribot.log.watered", "WAITING", farm.server.address)) {
            assertTrue(expected in report) { "$expected absent de :\n$report" }
        }
        assertFalse(farm.server.password in report)
        assertFalse("cle-mistral-1234" in report)
    }

    @Test
    fun `sans reglages, le rapport dit ce qui manque`() {
        farm.core.save(farm.core.settings.copy(stations = emptyList()), Secrets())
        val report = farm.core.diagnostic(emptyList(), Msg::toString)
        assertTrue("A corriger: agribot.problem.no_station" in report) { report }
        assertTrue("A corriger: agribot.problem.no_password" in report) { report }
    }
}
