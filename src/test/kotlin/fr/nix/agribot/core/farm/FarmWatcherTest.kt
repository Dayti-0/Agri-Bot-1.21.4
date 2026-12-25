package fr.nix.agribot.core.farm

import fr.nix.agribot.core.NoticeKind
import fr.nix.agribot.core.config.CropSettings
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** Mode assistant : le joueur farme lui-même, le mod regarde et prévient. */
class FarmWatcherTest {
    private val farm = Farm()
    private val server get() = farm.server
    private val first = server.addStation("st1", planted = Plants.default, grownMinutes = 600)

    init {
        server.addStation("st2")
        server.addPlace("spawn")
        server.give(0, Farm.seeds())
        server.give(1, FakeServer.waterBuckets(16))
        farm.configure { it.copy(mode = Mode.ASSISTANT) }
        server.joinByHand("play.test.fr")
        farm.tick(5)
    }

    /** Tape /home comme le joueur : la commande passe aussi par le mod */
    private fun goTo(name: String) {
        farm.core.onCommand("home $name")
        server.command("home $name")
        farm.tick(30)
    }

    private fun openStation() {
        server.select(8)
        server.useItem()
        farm.tick(10)
    }

    private fun harvest() {
        openStation()
        server.click(server.menu!!.chest.slotOf(Items.MELON)!!, Click.LEFT)
        farm.tick(10)
        server.closeMenu()
        farm.tick(10)
    }

    private fun plant() {
        server.select(0)
        server.sneak(true)
        farm.tick(2)
        server.useItem()
        farm.tick(3)
        server.sneak(false)
        farm.tick(10)
    }

    private fun water() {
        server.select(1)
        repeat(12) {
            server.useItem()
            farm.tick(6)
        }
    }

    private fun record(name: String) = farm.core.ledger.station(name)

    @Test
    fun `suit une recolte, une plantation et un arrosage faits a la main`() {
        goTo("st1")
        assertEquals("st1", farm.core.watcher.station)
        harvest()
        assertEquals(1, first.harvests)
        assertTrue(record("st1").harvestedAt > 0) { farm.report() }
        plant()
        assertEquals("Brocoli", record("st1").plant)
        assertTrue(record("st1").isPlanted) { farm.report() }
        water()
        assertTrue(record("st1").wateredAt > 0) { farm.report() }

        val totals = farm.core.stats.stats.total
        assertEquals(1, totals.harvested)
        assertEquals(1, totals.planted)
        assertFalse(record("st2").isPlanted)
        // Le mod n'a envoyé aucune commande de lui-même
        assertEquals(listOf("home st1"), server.commands)
    }

    @Test
    fun `ouvrir la station sans recolter ne compte pas`() {
        goTo("st1")
        openStation()
        server.closeMenu()
        farm.tick(10)
        openStation()
        server.closeMenu()
        farm.tick(10)
        assertEquals(0, record("st1").harvestedAt)
        assertEquals(0, farm.core.stats.stats.total.harvested)
    }

    @Test
    fun `loin d'une station, rien n'est compte`() {
        goTo("spawn")
        assertNull(farm.core.watcher.station)
        // Jeter ou poser une graine en étant accroupi
        server.select(0)
        server.sneak(true)
        farm.tick(2)
        server.give(0, Farm.seeds(63))
        farm.tick(5)
        assertEquals(0, farm.core.stats.stats.total.planted)

        goTo("st2")
        server.startEvent(null)
        farm.tick(10)
        assertNull(farm.core.watcher.station)
    }

    @Test
    fun `reconnait la station au message du serveur, meme sans avoir vu la commande`() {
        server.command("home st2")
        farm.tick(30)
        assertEquals("st2", farm.core.watcher.station)
    }

    @Test
    fun `reconnait la station meme si le serveur ne dit rien de son nom`() {
        server.confirmsTeleports = false
        farm.core.onCommand("home ST2")
        server.command("home st2")
        farm.tick(20)
        server.message("Téléportation effectuée, vous avez été téléporté")
        farm.tick(10)
        assertEquals("st2", farm.core.watcher.station) { farm.report() }
    }

    @Test
    fun `sur un autre serveur, ne regarde rien`() {
        server.joinByHand("mc.autre.fr")
        goTo("st1")
        assertNull(farm.core.watcher.station)
    }

    @Test
    fun `replanter sans avoir vu la recolte la compte quand meme`() {
        goTo("st2")
        plant()
        assertEquals(1, farm.core.stats.stats.total.planted) { farm.report() }
        assertEquals(0, farm.core.stats.stats.total.harvested)
        // Récoltée pendant que le mod ne regardait pas
        server.stations[1].harvest()
        plant()
        assertEquals(2, farm.core.stats.stats.total.planted)
        assertEquals(1, farm.core.stats.stats.total.harvested)
    }

    @Test
    fun `previent quand la recolte est prete, une seule fois`() {
        goTo("st2")
        plant()
        water()
        fun reminders() = farm.notices.count { it.second.key == "agribot.notice.harvest_ready" }
        farm.tick(40)
        assertEquals(0, reminders())
        farm.clock.advance(Duration.ofMinutes(Plants.default.growthMinutes(29f) + 5L))
        farm.tick(60)
        assertEquals(1, reminders())
        farm.clock.advance(Duration.ofHours(3))
        farm.tick(60)
        assertEquals(1, reminders())
        assertFalse(farm.bot.isRunning)
    }

    @Test
    fun `previent avant que l'eau manque`() {
        farm.configure { it.copy(mode = Mode.ASSISTANT, crop = CropSettings("Courgette", 0f, 300)) }
        server.plantSown = "Courgette"
        goTo("st2")
        plant()
        water()
        farm.tick(40)
        farm.clock.advance(Duration.ofMinutes(299))
        farm.tick(40)
        assertEquals(listOf("agribot.notice.water_low"), farm.notices.filter { it.first == NoticeKind.WARNING }.map { it.second.key })
    }

    @Test
    fun `le bot refuse de demarrer en mode assistant`() {
        assertFalse(farm.bot.start())
        farm.tick(100)
        assertFalse(farm.bot.isRunning)
        assertEquals(emptyList<String>(), server.commands)
    }
}
