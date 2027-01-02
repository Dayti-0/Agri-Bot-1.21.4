package fr.nix.agribot.core.bot

import fr.nix.agribot.core.NoticeKind
import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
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

/** Le bot repère lui-même les coffres posés près des stations, et devine à quoi ils servent. */
class ChestSurveyTest {
    private val pots = Farm.HORSESHOE
    private val farm = Farm()
    private val server get() = farm.server
    private val bucketSpot = Spot(198, 64, 1)
    private val seedSpot = Spot(210, 64, 6)

    init {
        pots.forEach { server.addPot(it) }
        server.addPlace("ferme", Farm.HORSESHOE_HOME)
        server.give(0, Farm.seeds())
        server.give(1, FakeServer.buckets(16))
    }

    private fun perform(action: ManualAction) {
        if (server.serverAddress == null) {
            server.joinByHand("play.test.fr")
            farm.tick(60)
        }
        assertTrue(farm.bot.perform(action))
        farm.runUntil("fin du repérage") { !farm.bot.isRunning }
    }

    private fun findAll(home: String = "ferme") = perform(ManualAction.FindStations(home))
    private val found get() = farm.core.settings.chests
    private fun known(vararg chests: Chest) = farm.core.save(farm.core.settings.copy(chests = chests.toList()))

    @Test
    fun `reconnait un coffre a ce qu'il contient, en meme temps que les stations`() {
        server.putChest(bucketSpot, items = arrayOf(Item("dirt", 3), FakeServer.waterBuckets(2), FakeServer.buckets(13)))
        server.putChest(seedSpot, items = arrayOf(Farm.seeds()))
        server.putChest(Spot(204, 64, 12), items = arrayOf(Item("cobblestone", 64)))
        farm.configure()
        findAll()
        assertNull(farm.bot.stopReason) { farm.report() }
        assertEquals(setOf(Chest("ferme", bucketSpot, buckets = true), Chest("ferme", seedSpot, seeds = true)), found.toSet(), farm.report())
        assertEquals(pots, farm.core.settings.stations.single().pots.map { it.spot })
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
        assertEquals(2, farm.journalKeys().count { it == "agribot.log.chest_found" })
        assertNull(server.menu)
        assertTrue(server.keysHeld.isEmpty())
    }

    @Test
    fun `un seul coffre pour tout`() {
        server.putChest(bucketSpot, items = arrayOf(FakeServer.buckets(1), Farm.seeds()))
        farm.configure()
        findAll()
        assertEquals(listOf(Chest("ferme", bucketSpot, buckets = true, seeds = true)), found, farm.report())
    }

    @Test
    fun `sans aucun seau range, le coffre vide le plus proche les attend`() {
        val far = Spot(212, 64, 14)
        server.putChest(far)
        server.putChest(bucketSpot)
        server.putChest(seedSpot, items = arrayOf(Farm.seeds()))
        farm.configure()
        findAll()
        assertEquals(setOf(Chest("ferme", bucketSpot, buckets = true), Chest("ferme", seedSpot, seeds = true)), found.toSet(), farm.report())
    }

    @Test
    fun `un coffre vide reste libre si les seaux ont deja le leur`() {
        server.putChest(bucketSpot)
        server.putChest(Spot(212, 64, 9), items = arrayOf(FakeServer.buckets(15)))
        farm.configure()
        findAll()
        assertEquals(listOf(Spot(212, 64, 9)), found.map { it.spot }, farm.report())
    }

    @Test
    fun `un coffre vide par un entonnoir n'est pas choisi, celui qui recoit les seaux l'est`() {
        server.putChest(bucketSpot)
        server.world.put(FakeBlock.HOPPER, bucketSpot.copy(y = 63))
        farm.configure()
        perform(ManualAction.FindStations("ferme"))
        assertEquals(emptyList<Chest>(), found, farm.report())

        server.putChest(Spot(199, 64, 1), items = arrayOf(FakeServer.buckets(15)))
        perform(ManualAction.FindChests("ferme"))
        assertEquals(listOf(Chest("ferme", Spot(199, 64, 1), buckets = true)), found, farm.report())
    }

    @Test
    fun `les graines d'une autre plante comptent si leur nom est ecrit dessus`() {
        server.putChest(bucketSpot, items = arrayOf(Item("pumpkin_seeds", 64, label = listOf("Graines d'Oignon"))))
        server.putChest(seedSpot, items = arrayOf(Item("pumpkin_seeds", 64)))
        farm.configure()
        findAll()
        assertEquals(listOf(Chest("ferme", bucketSpot, seeds = true)), found, farm.report())
        assertTrue("agribot.log.seeds_seen" in farm.journalKeys()) { farm.report() }
    }

    @Test
    fun `un coffre loin des stations ne lui est pas destine`() {
        server.putChest(Spot(224, 64, 6), items = arrayOf(FakeServer.buckets(16)))
        farm.configure()
        findAll()
        assertEquals(emptyList<Chest>(), found, farm.report())
    }

    @Test
    fun `un choix du joueur n'est jamais remis en cause`() {
        val far = Spot(222, 64, 6)
        server.putChest(bucketSpot, items = arrayOf(FakeServer.buckets(16)))
        server.putChest(seedSpot, items = arrayOf(Item("dirt", 64)))
        server.putChest(far, items = arrayOf(Farm.seeds()))
        farm.configure()
        val ignored = Chest("ferme", bucketSpot)
        val chosen = Chest("ferme", seedSpot, buckets = true)
        val distant = Chest("ferme", far, seeds = true)
        known(ignored, chosen, distant)
        findAll()
        assertEquals(listOf(ignored, chosen, distant), found, farm.report())
    }

    @Test
    fun `oublie un coffre qui n'est plus la, et garde ceux d'une autre ferme`() {
        val elsewhere = Chest("autre", Spot(500, 64, 500), buckets = true)
        farm.configure()
        known(Chest("ferme", bucketSpot, buckets = true), elsewhere)
        findAll()
        assertEquals(listOf(elsewhere), found, farm.report())
        assertTrue("agribot.log.chests_gone" in farm.journalKeys())
    }

    @Test
    fun `un coffre emmure ou verrouille est signale, et garde son role`() {
        val walled = Spot(204, 64, 14)
        server.putChest(walled, items = arrayOf(FakeServer.buckets(16)))
        server.world.wallIn(walled)
        server.putChest(seedSpot, items = arrayOf(Farm.seeds()))
        server.closedBlocks += seedSpot
        farm.configure()
        known(Chest("ferme", seedSpot, seeds = true))
        findAll()
        assertEquals(listOf(Chest("ferme", seedSpot, seeds = true)), found, farm.report())
        assertEquals(1, farm.journalKeys().count { it == "agribot.log.chests_unreachable" }, farm.report())
        assertEquals(11, farm.core.settings.stations.single().pots.size)
    }

    @Test
    fun `du haut d'une terrasse d'ou il ne sait pas redescendre, il repasse par le home`() {
        // Le bot monte une marche au ras de la lave, mais n'en descend pas
        val world = server.world
        world.put(FakeBlock.STONE, 212..224, 64..64, 0..12)
        for (x in 211..225) for (z in -1..13) if (x == 211 || x == 225 || z == -1 || z == 13) world.put(FakeBlock.LAVA, Spot(x, 64, z))
        world.remove(Spot(211, 64, 6))
        val high = listOf(Spot(213, 65, 8), Spot(218, 65, 6))
        high.forEach { server.addPot(it) }
        val seeds = Spot(204, 64, 12)
        server.putChest(bucketSpot, items = arrayOf(FakeServer.buckets(16)))
        server.putChest(seeds, items = arrayOf(Farm.seeds()))
        farm.configure()
        findAll()
        assertEquals(pots + high, farm.core.settings.stations.single().pots.map { it.spot }, farm.report())
        assertEquals(setOf(Chest("ferme", bucketSpot, buckets = true), Chest("ferme", seeds, seeds = true)), found.toSet(), farm.report())
        assertEquals(listOf("ferme", "ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `un petit coffre connu devenu grand n'est pas compte deux fois`() {
        val second = bucketSpot.copy(z = 0)
        server.putChest(second, bucketSpot, items = arrayOf(FakeServer.buckets(16)))
        farm.configure()
        known(Chest("ferme", bucketSpot, buckets = true))
        findAll()
        assertEquals(listOf(Chest("ferme", bucketSpot, buckets = true)), found, farm.report())
    }

    @Test
    fun `cherche seulement les coffres autour d'une station seule`() {
        server.addStation("st1")
        val spot = Spot(server.pots.keys.last().x + 2, 64, 3)
        server.putChest(spot, items = arrayOf(FakeServer.buckets(16)))
        farm.configure()
        perform(ManualAction.FindChests("st1"))
        assertNull(farm.bot.stopReason) { farm.report() }
        assertEquals(listOf(Chest("st1", spot, buckets = true)), found, farm.report())
        assertEquals(listOf(Station("st1")), farm.core.settings.stations)
        assertTrue(farm.notices.any { it.first == NoticeKind.SUCCESS && it.second.key == "agribot.action.find_chests" })
    }

    @Test
    fun `aucun coffre utile, le joueur sait quoi faire`() {
        server.putChest(bucketSpot, items = arrayOf(Item("dirt", 64)))
        farm.configure()
        perform(ManualAction.FindChests("ferme"))
        assertEquals("agribot.error.no_chest_around", farm.bot.stopReason?.key, farm.report())
        assertEquals(emptyList<Chest>(), found)
    }

    @Test
    fun `les coffres suivent les homes qui disparaissent`() {
        val pot = pots.first()
        server.places["st1"] = FakePlace(Position(pot.x + 2.5, 64.0, pot.z + 0.5), pot.potCenter)
        server.putChest(Spot(222, 64, 14), items = arrayOf(FakeServer.buckets(3)))
        farm.configure { it.copy(stations = listOf(Station("st1"))) }
        known(Chest("st1", Spot(222, 64, 14), buckets = true))
        findAll()
        assertEquals(listOf("ferme"), farm.core.settings.stations.map { it.name }, farm.report())
        assertEquals(listOf(Chest("ferme", Spot(222, 64, 14), buckets = true)), found, farm.report())
    }

    @Test
    fun `les seaux en main ne sont ni verses ni ranges pendant la recherche`() {
        for (slot in 1..8) server.give(slot, FakeServer.waterBuckets(1))
        val chest = server.putChest(bucketSpot, items = arrayOf(FakeServer.buckets(1)))
        farm.configure()
        findAll()
        assertEquals(1, chest.filterNotNull().sumOf { it.count })
        assertEquals(8, server.carried.filterNotNull().count { it.id == "water_bucket" }, farm.report())
        assertFalse("agribot.log.crash" in farm.journalKeys())
    }
}
