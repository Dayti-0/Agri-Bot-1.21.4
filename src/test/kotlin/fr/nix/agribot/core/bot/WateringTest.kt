package fr.nix.agribot.core.bot

import fr.nix.agribot.core.config.CropSettings
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.farm.Work
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.Duration

/** Plantes plus longues que l'eau, ou bien plus courtes. */
class WateringTest {
    @ParameterizedTest
    @CsvSource(
        "Iris Pyrobrase, blaze_powder, 300, 12",
        "Courgette, wheat_seeds, 380, 12",
        "Laitue, wheat_seeds, 300, 30",
        "Orchidee Abyssale, pumpkin_seeds, 620, 10",
    )
    fun `aucune station ne manque d'eau`(plant: String, seed: String, water: Int, sessions: Int) {
        val farm = Farm()
        repeat(4) { farm.server.addStation("st$it") }
        farm.server.give(0, Farm.seeds().copy(id = seed))
        farm.server.give(20, Farm.seeds().copy(id = seed))
        farm.server.give(3, FakeServer.buckets(16))
        farm.server.plantSown = plant
        farm.server.waterDuration = Duration.ofMinutes(water.toLong())
        farm.configure { it.copy(crop = CropSettings(plant, 29f, water)) }
        assertTrue(farm.bot.start())
        farm.runUntil("premier tour", maxMinutes = 120) { farm.bot.plan?.reason in setOf(WaitReason.GROWTH, WaitReason.WATER) }

        val works = mutableSetOf<Work>()
        repeat(sessions) {
            works += farm.bot.plan!!.work
            farm.nextSession()
        }
        assertEquals(listOf(0, 0, 0, 0), farm.server.stations.map { it.dryMinutes }, farm.report())
        assertTrue(farm.server.stations.all { it.harvests > 0 && it.plantings > it.harvests - 1 }) { farm.report() }
        assertEquals("Laitue" != plant, Work.WATER in works) { "$works" }
        assertTrue("agribot.log.station_failed" !in farm.journalKeys()) { farm.report() }
        // Un passage pour arroser ne compte pas comme une récolte manquée
        assertEquals(farm.server.stations.sumOf { it.harvests }, farm.core.stats.stats.total.harvested)
    }

    @Test
    fun `n'arrose pas ce que le joueur vient d'arroser lui-meme`() {
        val farm = Farm()
        repeat(2) { farm.server.addStation("st$it") }
        farm.server.give(0, Farm.seeds())
        farm.server.give(3, FakeServer.buckets(16))
        farm.server.plantSown = "Courgette"
        farm.server.waterDuration = Duration.ofMinutes(300)
        farm.configure { it.copy(crop = CropSettings("Courgette", 0f, 300)) }
        farm.bot.start()
        farm.runUntil("premier tour") { farm.bot.plan?.reason == WaitReason.WATER }
        farm.skipToDeparture()
        for (name in listOf("st0", "st1")) farm.core.ledger.watered(name)
        val visits = farm.server.visits.size
        farm.runUntil("nouveau départ", maxMinutes = 5) { !farm.bot.isActing && farm.bot.plan?.reason == WaitReason.WATER && farm.bot.plan!!.at > farm.clock.millis() + 60_000 }
        assertEquals(visits, farm.server.visits.size) { farm.report() }
    }
}
