package fr.nix.agribot.core.bot

import fr.nix.agribot.core.NoticeKind
import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.countOf
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.simulation.FakeBlock
import fr.nix.agribot.core.simulation.FakePlace
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import fr.nix.agribot.core.walk.potCenter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Le bot cherche lui-même les stations autour d'un home. */
class SurveyTest {
    private val pots = Farm.HORSESHOE
    private val farm = Farm()
    private val server get() = farm.server

    init {
        // L'ordre dans lequel les stations ont été posées ne doit rien changer
        pots.sortedBy { (it.x * 7 + it.z * 13) % 11 }.forEach { server.addPot(it) }
        server.addPlace("ferme", Farm.HORSESHOE_HOME)
        server.give(0, Farm.seeds())
        server.give(1, FakeServer.buckets(16))
    }

    /** Un home devant l'un des pots, comme en a chaque station quand elles sont faites une par une */
    private fun addHome(name: String, pot: Spot) {
        val home = Position(pot.x + if (pot.x == 200) 2.5 else if (pot.x == 208) -1.5 else 0.5, 64.0, if (pot.z == 10) 8.5 else pot.z + 0.5)
        server.places[name] = FakePlace(home, pot.potCenter)
    }

    private fun arrive() {
        server.joinByHand("play.test.fr")
        farm.tick(60)
    }

    private fun findStations(home: String = "ferme") {
        arrive()
        assertTrue(farm.bot.perform(ManualAction.FindStations(home)))
        farm.runUntil("fin du repérage") { !farm.bot.isRunning }
    }

    private fun found(home: String = "ferme"): List<Spot> = farm.core.settings.stations.single { it.name == home }.pots.map { it.spot }

    @Test
    fun `trouve toutes les stations du U et les range dans l'ordre de la marche`() {
        farm.configure()
        findStations()
        assertNull(farm.bot.stopReason) { farm.report() }
        assertEquals(pots, found(), farm.report())
        assertEquals(listOf("ferme"), farm.homes())
        assertTrue(farm.notices.any { it.first == NoticeKind.SUCCESS && it.second.key == "agribot.action.find_stations" })
        // Il a regardé, sans rien semer, récolter ni arroser
        assertEquals(List(11) { Triple(0, 0, 0) }, server.stations.map { Triple(it.plantings, it.harvests, it.bucketsPoured) })
        assertTrue(server.keysHeld.isEmpty())
        assertNull(server.menu)
    }

    @Test
    fun `une fois les stations trouvees, le bot les fait toutes`() {
        farm.configure()
        findStations()
        server.disconnect()
        server.commands.clear()
        farm.bot.start()
        farm.runUntil("tour", maxMinutes = 60) { server.stations.all { it.plantings == 1 && it.bucketsPoured >= 8 } }
        assertEquals(listOf("ferme"), farm.homes())
    }

    @Test
    fun `ignore les pots de decoration, et leur laisse leur fleur`() {
        val flower = Spot(204, 64, 2)
        val empty = Spot(204, 64, 5)
        server.world.fillPot(flower, "poppy")
        server.world.fillPot(empty, null)
        farm.configure()
        findStations()
        assertEquals(pots, found(), farm.report())
        assertEquals("poppy", server.world.potAt(flower)?.plant, farm.report())
        assertNull(server.world.potAt(empty)!!.plant)
        assertEquals(0, server.carried.countOf("poppy"))
        assertFalse("agribot.log.flower_taken" in farm.journalKeys())
    }

    @Test
    fun `une barre d'objets sans case vide ne verse ni ne plante rien`() {
        for (slot in 1..8) server.give(slot, if (slot == 4) Item("poppy", 5) else FakeServer.waterBuckets(1))
        val empty = Spot(204, 64, 5)
        server.world.fillPot(empty, null)
        farm.configure()
        findStations()
        assertEquals(pots, found(), farm.report())
        assertEquals(List(11) { 0 to 0 }, server.stations.map { it.plantings to it.bucketsPoured })
        assertNull(server.world.potAt(empty)!!.plant)
        assertEquals(7, server.carried.countOf(Items.WATER_BUCKET))
    }

    @Test
    fun `ne prend pas les stations d'une autre ferme`() {
        val others = listOf(Spot(200, 64, 24), Spot(202, 64, 24))
        others.forEach { server.addPot(it) }
        farm.configure()
        findStations()
        assertEquals(pots, found(), farm.report())
    }

    @Test
    fun `signale les pots hors d'atteinte et garde les autres`() {
        for (x in 206..210) for (z in 0..4) if (x == 206 || x == 210 || z == 0 || z == 4) server.world.put(FakeBlock.STONE, x..x, 64..66, z..z)
        // Le mur occupe la place d'un pot voisin
        server.world.put(FakeBlock.POT, Spot(208, 64, 4))
        farm.configure()
        findStations()
        assertTrue(pots.last() !in found()) { farm.report() }
        assertTrue(found().size >= 9) { farm.report() }
        assertTrue("agribot.log.pots_unreachable" in farm.journalKeys())
    }

    @Test
    fun `retire les homes devenus inutiles, et garde ce que le mod sait de chaque station`() {
        val names = pots.indices.map { "st${it + 1}" }
        names.forEachIndexed { index, name -> addHome(name, pots[index]) }
        server.addStation("isolee")
        farm.configure { it.copy(stations = (names + "isolee").map { name -> Station(name) }) }
        names.forEach { farm.core.ledger.planted(it, "Brocoli"); farm.tick(20) }
        farm.core.ledger.watered("isolee")
        val before = names.map { farm.core.ledger.station(it) }

        findStations(home = "st1")
        assertEquals(listOf("st1", "isolee"), farm.core.settings.stations.map { it.name }, farm.report())
        assertEquals(pots, found("st1"), farm.report())
        assertEquals(before, pots.indices.map { farm.core.ledger.station("st1 ${it + 1}") })
        assertTrue(farm.core.ledger.station("isolee").wateredAt > 0)
        // Une fois chaque pot rattaché à son home, inutile d'aller voir les autres
        assertEquals(names, farm.homes(), farm.report())
        assertTrue("agribot.log.homes_replaced" in farm.journalKeys())
    }

    @Test
    fun `une station desactivee le reste dans le groupe`() {
        addHome("st5", pots[4])
        farm.configure { it.copy(stations = listOf(Station("ferme", pots = pots.take(3).map { pot -> Pot(pot, enabled = pot != pots[1]) }), Station("st5", enabled = false))) }
        findStations()
        assertEquals(listOf("ferme"), farm.core.settings.stations.map { it.name })
        assertEquals(List(11) { it != 1 && it != 4 }, farm.core.settings.stations.single().pots.map { it.enabled }, farm.report())
    }

    @Test
    fun `depuis un autre home, le groupe change de home sans doublon`() {
        addHome("fond", pots[5])
        farm.configure { it.copy(stations = listOf(Station("ferme", pots = pots.map { pot -> Pot(pot) }))) }
        farm.core.ledger.planted("ferme 3", "Brocoli")
        findStations(home = "fond")
        assertEquals(listOf("fond"), farm.core.settings.stations.map { it.name })
        assertEquals(pots.toSet(), found("fond").toSet())
        val name = farm.core.settings.stops.single { it.pot == pots[2] }.name
        assertTrue(farm.core.ledger.station(name).isPlanted) { "$name\n${farm.report()}" }
    }

    @Test
    fun `sans station autour du home, rien ne change et le joueur sait pourquoi`() {
        server.addPlace("ailleurs")
        farm.configure { it.copy(stations = listOf(Station("st1"))) }
        findStations(home = "ailleurs")
        assertEquals("agribot.error.no_station_around", farm.bot.stopReason?.key, farm.report())
        assertEquals(listOf(Station("st1")), farm.core.settings.stations)
        assertEquals(NoticeKind.WARNING, farm.notices.last().first)
    }

    @Test
    fun `un home inconnu donne la reponse du serveur`() {
        farm.configure()
        findStations(home = "perdu")
        assertEquals("agribot.error.teleport_refused", farm.bot.stopReason?.key, farm.report())
        assertTrue(farm.core.settings.stations.isEmpty())
    }

    @Test
    fun `arrete en plein reperage, il ne garde rien et relache tout`() {
        farm.configure()
        arrive()
        farm.bot.perform(ManualAction.FindStations("ferme"))
        farm.runUntil("marche") { "walk FORWARD" in server.keysHeld }
        farm.bot.stop()
        farm.tick(20)
        assertTrue(server.keysHeld.isEmpty())
        assertTrue(farm.core.settings.stations.isEmpty())
        assertFalse(farm.bot.isRunning)
    }

    @Test
    fun `attend l'arrivee des blocs avant de compter les pots`() {
        server.blocksDelay = 80
        farm.configure()
        findStations()
        assertEquals(pots, found(), farm.report())
    }
}
