package fr.nix.agribot.core.farm

import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import fr.nix.agribot.core.walk.potCenter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Le joueur farme lui-même, bot arrêté : le mod regarde et retient ce qu'il voit. */
class FarmWatcherTest {
    private val farm = Farm()
    private val server get() = farm.server
    private val first = server.addStation("st1", planted = Plants.default, grownMinutes = 600)

    init {
        server.addStation("st2")
        server.addPlace("spawn")
        server.give(0, Farm.seeds())
        server.give(1, FakeServer.waterBuckets(16))
        farm.configure()
        server.joinByHand("play.test.fr")
        farm.tick(5)
    }

    private fun goTo(name: String) {
        server.command("home $name")
        farm.tick(30)
    }

    /** Les yeux changent de hauteur quand le joueur s'accroupit ou se relève : il remet le viseur sur le pot */
    private fun aimAtPot() {
        server.places[server.placeName]?.target?.let(server::lookAt)
        farm.tick()
    }

    private fun openStation() {
        server.select(8)
        aimAtPot()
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
        aimAtPot()
        server.useItem()
        farm.tick(3)
        server.sneak(false)
        farm.tick(10)
    }

    private fun water() {
        server.select(1)
        aimAtPot()
        repeat(12) {
            server.useItem()
            farm.tick(6)
        }
    }

    private fun record(name: String) = farm.core.ledger.station(name)

    /** Les gestes d'un joueur sur un pot du U, à portée de l'endroit où il se trouve */
    private fun aimAt(pot: Spot) {
        server.lookAt(pot.potCenter)
        farm.tick()
    }

    private fun plantIn(pot: Spot) {
        server.select(0)
        server.sneak(true)
        farm.tick(2)
        aimAt(pot)
        server.useItem()
        farm.tick(3)
        server.sneak(false)
        farm.tick(10)
    }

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
        server.onCommand = {}
        server.command("home st2")
        farm.tick(30)
        assertEquals("st2", farm.core.watcher.station)
    }

    @Test
    fun `reconnait la station meme si le serveur ne dit rien de son nom`() {
        server.confirmsTeleports = false
        server.command("home ST2")
        farm.tick(20)
        server.message("Téléportation effectuée, vous avez été téléporté")
        farm.tick(10)
        assertEquals("st2", farm.core.watcher.station) { farm.report() }
    }

    @Test
    fun `retient le dernier home, et l'endroit ou il mene`() {
        server.addPlace("Réserve", position = Position(40.5, 64.0, 40.5))
        assertNull(farm.core.watcher.lastHome)
        goTo("Réserve")
        farm.tick(10)
        assertEquals("Réserve" to Spot(40, 64, 40), lastHome(), farm.report())
        // Le nom d'une station est repris tel qu'il est écrit dans la liste
        goTo("ST2")
        farm.tick(10)
        assertEquals("st2", farm.core.watcher.lastHome?.name)
        goTo("inconnu")
        farm.tick(10)
        assertEquals("st2", farm.core.watcher.lastHome?.name)
    }

    @Test
    fun `un home sur un autre serveur du reseau est retenu une fois le joueur arrive`() {
        server.addPlace("lointain", position = Position(-60.5, 64.0, 40.5))
        server.remotePlaces["lointain"] = 10
        server.command("home lointain")
        farm.tick(90)
        assertEquals("lointain" to Spot(-61, 64, 40), lastHome(), farm.report())
    }

    /** Son nom, et le bloc où il mène : le joueur y tombe d'une poussière en arrivant */
    private fun lastHome() = farm.core.watcher.lastHome?.let { (name, place) -> name to place.up(0.01).spot }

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
    fun `autour d'un seul home, reconnait la station au pot clique`() {
        val pots = Farm.HORSESHOE
        pots.forEach { server.addPot(it) }
        server.addPlace("ferme", Farm.HORSESHOE_HOME.copy(x = 201.5, z = 4.5))
        farm.configure { it.copy(stations = it.stations + Station("ferme", pots = pots.map { pot -> Pot(pot) })) }
        goTo("ferme")
        assertNull(farm.core.watcher.station)

        plantIn(pots[1])
        assertEquals("ferme 2", farm.core.watcher.station)
        plantIn(pots[2])
        assertEquals(listOf(false, true, true, false), (1..4).map { record("ferme $it").isPlanted }, farm.report())

        // Le seau, debout, sur le même pot
        server.select(1)
        aimAt(pots[2])
        repeat(9) {
            server.useItem()
            farm.tick(6)
        }
        assertEquals(listOf(false, true), listOf(2, 3).map { record("ferme $it").wateredAt > 0 }, farm.report())

        // Une décoration n'est pas une station
        val flower = Spot(202, 64, 4)
        server.world.fillPot(flower, "poppy")
        server.select(8)
        aimAt(flower)
        server.useItem()
        farm.tick(5)
        assertNull(farm.core.watcher.station)
        assertEquals(2, farm.core.stats.stats.total.planted)
    }

    @Test
    fun `le bot ne refait pas ce que le joueur a fait`() {
        goTo("st1")
        harvest()
        plant()
        water()
        server.commands.clear()

        farm.bot.start()
        farm.runUntil("fin du passage") { farm.bot.plan?.reason == WaitReason.GROWTH }
        assertEquals(listOf("home st2"), server.commands.filter { it.startsWith("home") }) { farm.report() }
        assertEquals(1 to 1, first.harvests to first.plantings)
        assertTrue(record("st2").isPlanted) { farm.report() }
    }
}
