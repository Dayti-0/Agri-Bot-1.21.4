package fr.nix.agribot.core.bot

import fr.nix.agribot.core.farm.Work
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.countOf
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.simulation.Farm
import fr.nix.agribot.core.simulation.FakeServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class FarmCycleTest {
    private fun farm(stations: Int = 5, latency: Int = 2, start: String = "2026-03-10T14:00"): Farm {
        val farm = Farm(start, latency)
        repeat(stations) { farm.server.addStation("st$it") }
        farm.server.give(0, Farm.seeds())
        farm.server.give(1, FakeServer.buckets(16))
        farm.configure()
        return farm
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 1, 3, 6, 10])
    fun `fait un premier tour complet puis attend la recolte`(latency: Int) {
        val farm = farm(latency = latency)
        assertTrue(farm.bot.start())
        farm.runUntil("premier tour") { farm.bot.phase == Phase.WAITING && farm.bot.plan != null }

        assertEquals(List(5) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
        assertTrue(farm.server.stations.all { it.isFull }) { farm.report() }
        assertEquals(1, farm.server.connections)
        assertEquals(listOf("login secret"), farm.server.commands.filter { it.startsWith("login") })
        assertEquals(listOf("st0", "st1", "st2", "st3", "st4"), farm.server.visits)
        assertEquals(Work.HARVEST, farm.bot.plan!!.work)
        assertNull(farm.server.serverAddress)
        assertTrue(farm.server.keysHeld.isEmpty())

        farm.nextSession()
        assertEquals(List(5) { 1 }, farm.server.stations.map { it.harvests }, farm.report())
        assertEquals(List(5) { 2 }, farm.server.stations.map { it.plantings }, farm.report())
        assertEquals(2, farm.server.connections)
    }

    @ParameterizedTest
    @ValueSource(strings = ["Brocoli", "Ame gelee"])
    fun `seme une station vide meme si son menu montre des barreaux de fer`(plant: String) {
        val farm = farm()
        farm.server.emptyShowsBars = true
        farm.sow(plant)
        farm.bot.start()
        farm.runUntil("premier tour") { farm.bot.phase == Phase.WAITING && farm.bot.plan != null }
        assertEquals(List(5) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `ne lance pas de boule de neige sur une plante qui pousse`() {
        val farm = farm()
        farm.sow("Ame gelee")
        farm.bot.start()
        farm.runUntil("premier tour") { farm.bot.phase == Phase.WAITING && farm.bot.plan != null }
        farm.bot.stop()
        farm.bot.start(everything = true)
        farm.runUntil("deuxième tour") { farm.bot.phase == Phase.WAITING && farm.bot.plan != null }
        assertEquals(10, farm.server.visits.size, farm.report())
        assertEquals(64 - 5, farm.server.carried.countOf("snowball"), farm.report())
    }

    private fun Farm.sow(plant: String) {
        server.plantSown = plant
        server.give(0, Item(Plants.all.first { it.id == plant }.seed, 64))
        configure { it.copy(crop = it.crop.copy(plant = plant)) }
    }

    @Test
    fun `tient plusieurs jours sans rater une recolte ni manquer d'eau`() {
        val farm = farm(stations = 8)
        farm.server.addChest("graines", *Array(27) { Farm.seeds() })
        farm.configure { it.copy(homes = it.homes.copy(seeds = "graines")) }
        farm.bot.start()
        farm.runUntil("premier tour") { farm.bot.phase == Phase.WAITING && farm.bot.plan != null }
        val end = farm.clock.millis() + 5L * 24 * 3600 * 1000
        var sessions = 0
        while (farm.clock.millis() < end) {
            farm.nextSession()
            sessions++
        }

        val growth = Plants.default.growthMinutes(farm.core.settings.crop.boost)
        val best = 5 * 24 * 60 / growth
        val harvests = farm.server.stations.map { it.harvests }
        assertTrue(harvests.all { it == harvests.first() }) { "récoltes inégales : $harvests" }
        assertTrue(harvests.first() >= best * 85 / 100) { "${harvests.first()} récoltes sur $best possibles en $sessions passages" }
        assertEquals(0, farm.server.stations.sumOf { it.dryMinutes }) { "des plantes ont manqué d'eau" }
        assertEquals(sessions + 1, farm.server.connections)
        assertFalse("agribot.log.error" in farm.journalKeys()) { farm.report() }
    }
}
