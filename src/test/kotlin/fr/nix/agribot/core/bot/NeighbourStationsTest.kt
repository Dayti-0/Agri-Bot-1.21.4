package fr.nix.agribot.core.bot

import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.simulation.FakeBlock
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** Des stations en U autour d'un seul home : le bot les fait toutes à pied. */
class NeighbourStationsTest {
    private val pots = Farm.HORSESHOE

    /** @param alone Stations seules, avec chacune son home, visitées avant le U */
    private fun farm(alone: Int = 0, latency: Int = 2, seeds: Int = 64): Farm {
        val farm = Farm(latency = latency)
        repeat(alone) { farm.server.addStation("st$it") }
        pots.forEach { farm.server.addPot(it) }
        farm.server.addPlace("ferme", Farm.HORSESHOE_HOME)
        farm.server.give(0, Farm.seeds(seeds))
        farm.server.give(1, FakeServer.buckets(16))
        farm.configure { it.copy(stations = it.stations + Station("ferme", pots = pots.map { pot -> Pot(pot) })) }
        return farm
    }

    private fun Farm.finishTour() = runUntil("fin du tour", maxMinutes = 300) { bot.plan?.reason in setOf(WaitReason.GROWTH, WaitReason.WATER) }

    private fun Farm.startAndPlant(stations: Int) {
        assertTrue(bot.start())
        runUntil("$stations stations semées") { server.stations.count { it.plant != null } == stations }
    }

    private fun Farm.checkEverythingDoneOnce(plantings: Int = 1) {
        assertEquals(List(server.stations.size) { plantings }, server.stations.map { it.plantings }, report())
        assertTrue(server.stations.all { it.bucketsPoured >= 8 }) { report() }
        assertEquals(0, server.body.burns) { "brûlures, ${report()}" }
        assertTrue(server.keysHeld.isEmpty()) { report() }
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 1, 3, 6, 10])
    fun `un seul home suffit pour tout le U`(latency: Int) {
        val farm = farm(latency = latency)
        assertTrue(farm.bot.start())
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
        assertTrue("agribot.log.station_failed" !in farm.journalKeys()) { farm.report() }

        farm.nextSession()
        farm.checkEverythingDoneOnce(plantings = 2)
        assertEquals(List(pots.size) { 1 }, farm.server.stations.map { it.harvests }, farm.report())
        assertEquals(listOf("ferme", "ferme"), farm.homes(), farm.report())
        assertEquals(2, farm.server.connections)
        assertEquals(22, farm.core.stats.stats.total.planted)
    }

    @Test
    fun `suit le U dans l'ordre des reglages, sans revenir sur ses pas`() {
        val farm = farm()
        val order = mutableListOf<Int>()
        farm.server.afterSowing = { order.add(farm.server.stations.indexOfFirst { it.plant != null && farm.server.stations.indexOf(it) !in order }) }
        farm.bot.start()
        farm.finishTour()
        assertEquals(pots.indices.toList(), order)
    }

    @Test
    fun `les stations seules gardent leur home`() {
        val farm = farm(alone = 2)
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("st0", "st1", "ferme"), farm.homes(), farm.report())
        assertEquals((0..1).map { "st$it" } + (1..11).map { "ferme $it" }, farm.core.settings.activeStations)
    }

    @Test
    fun `une station desactivee est laissee de cote`() {
        val farm = farm()
        farm.configure { it.copy(stations = listOf(Station("ferme", pots = pots.mapIndexed { index, pot -> Pot(pot, enabled = index != 4) }))) }
        farm.bot.start()
        farm.finishTour()
        assertEquals(List(11) { if (it == 4) 0 else 1 }, farm.server.stations.map { it.plantings }, farm.report())
        assertEquals(listOf("ferme"), farm.homes())
    }

    @Test
    fun `contourne un mur, une barriere, une marche et de la lave`() {
        val farm = farm()
        val world = farm.server.world
        // Un muret au milieu du U, ouvert au fond
        world.put(FakeBlock.STONE, 204..204, 64..65, -10..6)
        // Une barrière le long de la branche gauche, et une flaque de lave au fond
        world.put(FakeBlock.FENCE, 201..201, 64..64, 1..5)
        world.put(FakeBlock.LAVA, 203..204, 63..64, 8..8)
        // La branche droite est sur une estrade d'un bloc
        world.put(FakeBlock.STONE, 206..210, 63..63, 0..9)
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 2, 3])
    fun `longe un fosse sans y tomber`(border: Int) {
        val farm = farm()
        // Un fossé au milieu du U, bordé d'un chemin plus ou moins large
        farm.server.world.dig(200 + border + 1..208 - border - 1, 60..63, 1..10 - border - 1)
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
        assertTrue(farm.server.body.highestFall < 1) { "chute de ${farm.server.body.highestFall} blocs" }
    }

    @Test
    fun `monte sur une estrade pour atteindre une station`() {
        val farm = farm()
        farm.server.world.put(FakeBlock.STONE, 212..216, 64..64, 0..12)
        val high = Spot(215, 65, 6)
        farm.server.addPot(high)
        farm.configure { it.copy(stations = listOf(Station("ferme", pots = (pots + high).map { pot -> Pot(pot) }))) }
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
        assertTrue(farm.server.jumps > 0)
    }

    @ParameterizedTest
    @ValueSource(doubles = [1.0, 1.4, 2.0])
    fun `monte une marche entre deux flaques de lave`(speed: Double) {
        val farm = farm()
        val world = farm.server.world
        world.put(FakeBlock.STONE, 212..216, 64..64, 0..12)
        for (x in 211..217) for (z in -1..13) if (x == 211 || x == 217 || z == -1 || z == 13) world.put(FakeBlock.LAVA, Spot(x, 64, z))
        world.remove(Spot(211, 64, 6))
        val high = Spot(215, 65, 10)
        farm.server.addPot(high)
        farm.server.body.speed = speed
        farm.configure { it.copy(stations = listOf(Station("ferme", pots = (pots + high).map { pot -> Pot(pot) }))) }
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 15, 30, 45, 60, 75, 90, 120, 150, 200])
    fun `apres une deconnexion, repasse une fois par le home et reprend ou il en etait`(ticks: Int) {
        val farm = farm()
        farm.startAndPlant(stations = 4)
        farm.tick(ticks)
        farm.server.kick("Timed out")
        farm.tick(2)
        assertTrue(farm.server.keysHeld.isEmpty()) { farm.report() }
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme", "ferme"), farm.homes(), farm.report())
        assertEquals(2, farm.server.connections)
    }

    @Test
    fun `renvoye au hub ou emmene par un event, il revient finir le U`() {
        val farm = farm()
        farm.startAndPlant(stations = 3)
        farm.server.sendToHub()
        farm.runUntil("retour") { farm.server.stations.count { it.plant != null } == 6 }
        farm.server.startEvent("Vous avez été téléporté à l'event !")
        farm.tick(10)
        assertEquals(WaitReason.EVENT, farm.bot.plan?.reason, farm.report())
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme", "ferme", "ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `marcher n'est pas pris pour un event, meme apres une annonce vague`() {
        val farm = farm()
        farm.startAndPlant(stations = 1)
        repeat(20) {
            farm.server.message("Téléportation des joueurs vers l'arène dans 5 minutes")
            farm.tick(100)
        }
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(1, farm.server.connections, farm.report())
    }

    @Test
    fun `va chercher des graines au coffre puis reprend le U`() {
        val farm = farm(seeds = 5)
        farm.server.addChest("graines", Farm.seeds())
        val settings = farm.core.settings
        farm.core.save(settings.copy(homes = settings.homes.copy(seeds = "graines")))
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme", "graines", "ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `une station qui ne repond pas n'empeche pas les autres`() {
        val farm = farm()
        farm.server.closedBlocks += pots[5]
        farm.bot.start()
        farm.finishTour()
        assertEquals(List(11) { if (it == 5) 0 else 1 }, farm.server.stations.map { it.plantings }, farm.report())
        assertEquals(1, farm.core.stats.stats.recent.last().skipped, farm.report())
        // À chaque nouvel essai, il repart du home
        assertEquals(List(4) { "ferme" }, farm.homes(), farm.report())
    }

    @Test
    fun `un pot retire ou inaccessible est signale, et les autres sont faits`() {
        val farm = farm()
        farm.server.world.remove(pots[2])
        // Une station emmurée, sauf par le haut
        for (x in 199..203) for (z in 5..9) if (x == 199 || x == 203 || z == 5 || z == 9) farm.server.world.put(FakeBlock.STONE, x..x, 64..66, z..z)
        farm.bot.start()
        farm.finishTour()
        val causes = farm.journal.entries.filter { it.text.key == "agribot.log.station_failed" }.map { it.text.toString() }
        assertTrue(causes.any { "pot_gone(ferme 3)" in it }) { farm.report() }
        assertTrue(causes.any { "pot_unreachable(ferme 4)" in it }) { farm.report() }
        assertEquals(List(11) { if (it in 2..3) 0 else 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `attend que le jeu ait recu les blocs autour du home`() {
        val farm = farm()
        farm.server.blocksDelay = 90
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `un joueur qui vole redescend en douceur avant de marcher`() {
        val farm = farm()
        farm.bot.start()
        farm.runUntil("arrivée au home") { farm.server.placeName == "ferme" }
        farm.server.body.put(Farm.HORSESHOE_HOME.up(5.0))
        farm.server.body.isFlying = true
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
        assertTrue(farm.server.body.highestFall < 1) { "chute de ${farm.server.body.highestFall} blocs" }
    }

    @ParameterizedTest
    @ValueSource(doubles = [0.5, 1.3, 1.82, 2.5])
    fun `marche aussi avec un effet de vitesse ou de lenteur`(speed: Double) {
        val farm = farm()
        farm.server.body.speed = speed
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `un home en l'air le laisse d'abord tomber`() {
        val farm = farm()
        farm.bot.start()
        farm.runUntil("arrivée au home") { farm.server.placeName == "ferme" }
        farm.server.body.put(Farm.HORSESHOE_HOME.up(2.0))
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `bouscule en chemin, il retrouve son pot`() {
        val farm = farm()
        farm.startAndPlant(stations = 2)
        repeat(12) {
            farm.runUntil("marche") { "walk FORWARD" in farm.server.keysHeld || farm.bot.plan != null }
            val position = farm.server.position ?: return@repeat
            farm.server.body.put(Position(position.x + 0.8, position.y, position.z - 0.6))
            farm.tick(40)
        }
        farm.finishTour()
        farm.checkEverythingDoneOnce()
    }

    @Test
    fun `une pause pendant la marche relache les touches, puis il repart du home`() {
        val farm = farm()
        farm.startAndPlant(stations = 2)
        farm.runUntil("marche") { "walk FORWARD" in farm.server.keysHeld }
        farm.bot.pause()
        farm.tick(5)
        assertEquals(Phase.PAUSED, farm.bot.phase)
        assertTrue(farm.server.keysHeld.isEmpty()) { farm.report() }
        farm.tick(200)
        farm.bot.resume()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
        assertEquals(1, farm.server.connections)
    }

    @Test
    fun `arrete pendant la marche, il relache les touches`() {
        val farm = farm()
        farm.startAndPlant(stations = 2)
        farm.runUntil("marche") { "walk FORWARD" in farm.server.keysHeld }
        farm.bot.stop()
        assertTrue(farm.server.keysHeld.isEmpty())
        assertNull(farm.bot.task)
    }

    @Test
    fun `visite a la demande une seule station du U`() {
        val farm = farm()
        farm.server.joinByHand("play.test.fr")
        farm.tick(5)
        assertTrue(farm.bot.perform(ManualAction.VisitStation("ferme 7")))
        farm.runUntil("fin") { !farm.bot.isRunning }
        assertNull(farm.bot.stopReason) { farm.report() }
        assertEquals(List(11) { if (it == 6) 1 else 0 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `sur un vrai pot de fleurs, le seau ne se vide qu'a la reponse du serveur`() {
        val farm = farm()
        farm.server.predictsWater = false
        farm.bot.start()
        farm.finishTour()
        farm.checkEverythingDoneOnce()
    }
}
