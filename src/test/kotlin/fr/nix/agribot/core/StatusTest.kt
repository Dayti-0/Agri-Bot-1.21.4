package fr.nix.agribot.core

import fr.nix.agribot.core.bot.ManualAction
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.farm.Stage
import fr.nix.agribot.core.farm.StationStatus
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class StatusTest {
    private val farm = Farm()
    private val status get() = farm.core.status()

    init {
        repeat(3) { farm.server.addStation("st$it") }
        farm.server.give(0, Farm.seeds())
        farm.server.give(1, FakeServer.buckets(16))
        farm.configure()
    }

    @Test
    fun `suit tout un passage`() {
        assertEquals("agribot.status.ready", status.title.key)
        farm.bot.start()
        farm.tick(2)
        assertEquals("agribot.status.connecting", status.title.key)
        assertNotNull(status.detail)

        val seen = linkedSetOf<String>()
        val progress = mutableListOf<Float>()
        farm.runUntil("fin du passage") {
            seen += status.title.toString()
            if (farm.bot.isActing) status.progress?.let { progress += it }
            farm.bot.plan?.reason == WaitReason.GROWTH
        }
        assertTrue(seen.containsAll((1..3).map { "agribot.status.harvest($it, 3)" })) { "$seen" }
        assertEquals(progress.sorted(), progress)

        assertEquals("agribot.wait.growth", status.title.key)
        assertEquals(farm.bot.plan!!.at, status.until)
        assertTrue(status.progress!! < 0.05f)
        farm.clock.advance(Duration.ofMinutes(Plants.default.growthMinutes(29f) / 2L))
        assertEquals(0.5f, status.progress!!, 0.05f)
    }

    @Test
    fun `dit ce que le joueur doit faire`() {
        farm.core.save(farm.core.settings, Secrets())
        assertEquals("agribot.status.setup", status.title.key)
        assertEquals("agribot.problem.no_password", status.detail?.key)
        assertFalse(farm.bot.start())
        assertEquals("agribot.problem.no_password", farm.bot.obstacle?.key)

        // Une fois le réglage corrigé, l'essai raté ne laisse aucune trace
        farm.configure()
        assertNull(farm.bot.obstacle)
        assertEquals("agribot.status.ready", status.title.key)
        farm.server.captcha = true
        farm.bot.start()
        farm.runUntil("captcha") { farm.bot.attention != null }
        assertEquals("agribot.status.attention" to "agribot.attention.captcha", status.title.key to status.detail?.key)
        farm.bot.pause()
        assertEquals("agribot.status.paused", status.title.key)
    }

    @Test
    fun `dit pourquoi le bot s'est arrete, jusqu'a ce que le joueur l'ait lu`() {
        farm.server.refusesConnection = "Vous êtes banni de ce serveur"
        farm.bot.start()
        farm.runUntil("arrêt") { !farm.bot.isRunning }
        assertEquals("agribot.status.stopped" to Tone.ERROR, status.title.key to status.tone)
        assertEquals("agribot.error.refused", status.detail?.key)

        farm.bot.forgetStopReason()
        assertEquals("agribot.status.ready", status.title.key)
    }

    @Test
    fun `une action isolee a son propre etat`() {
        farm.server.joinByHand("play.test.fr")
        farm.bot.perform(ManualAction.FillBuckets)
        farm.tick(3)
        assertEquals("agribot.status.manual", status.title.key)
    }

    @Test
    fun `le mode assistant annonce la prochaine recolte`() {
        farm.core.save(farm.core.settings.copy(mode = Mode.ASSISTANT))
        // La touche « démarrer » n'y fait rien, et ne cache pas ce que l'assistant a à dire
        assertFalse(farm.bot.start())
        assertEquals("agribot.problem.assistant_mode", farm.bot.obstacle?.key)
        assertEquals("agribot.status.assistant", status.title.key)
        for (name in farm.core.settings.activeStations) {
            farm.core.ledger.planted(name, "Brocoli")
            farm.core.ledger.watered(name)
        }
        assertEquals("agribot.wait.growth", status.title.key)
        farm.clock.advance(Duration.ofHours(8))
        assertEquals("agribot.status.harvest_ready", status.title.key)
        assertNull(status.until)
    }

    @Test
    fun `etape de chaque station`() {
        val ledger = farm.core.ledger
        fun station(name: String = "st0") = StationStatus.of(name, ledger.station(name), farm.core.settings, farm.clock.instant(), farm.zone)
        assertEquals(Stage.UNKNOWN, station().stage)
        assertNull(station().water)

        ledger.planted("st0", "Brocoli")
        ledger.watered("st0")
        assertEquals(Stage.GROWING, station().stage)
        assertEquals("Brocoli", station().plant?.id)
        farm.clock.advance(Duration.ofMinutes(Plants.default.growthMinutes(29f) / 2L))
        assertEquals(0.5f, station().growth, 0.01f)
        assertEquals(1 - Plants.default.growthMinutes(29f) / 2f / 720, station().water!!, 0.01f)

        farm.clock.advance(Duration.ofHours(12))
        assertEquals(Stage.READY, station().stage)
        ledger.harvested("st0")
        assertEquals(Stage.EMPTY, station().stage)
        ledger.failed("st0")
        assertEquals(Stage.FAILED, station().stage)

        ledger.planted("st1", "Iris Pyrobrase")
        ledger.watered("st1")
        farm.clock.advance(Duration.ofHours(13))
        assertTrue(station("st1").isDry)
    }
}
