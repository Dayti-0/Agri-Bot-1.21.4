package fr.nix.agribot.core.bot

import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.Homes
import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.countBuckets
import fr.nix.agribot.core.game.countOf
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Coffres posés près des stations : le bot y va à pied. */
class NearChestsTest {
    private val pots = Farm.HORSESHOE
    private val bucketSpot = Spot(198, 64, 1)
    private val seedSpot = Spot(210, 64, 6)
    private val walledSpot = Spot(204, 64, 14)

    /** Une ferme en U, avec un seul home */
    private fun farm(start: String = "2026-03-10T14:00", seeds: Int = 64, buckets: Int = 16): Farm {
        val farm = Farm(start)
        pots.forEach { farm.server.addPot(it) }
        farm.server.addPlace("ferme", Farm.HORSESHOE_HOME)
        if (seeds > 0) farm.server.give(0, Farm.seeds(seeds))
        if (buckets > 0) farm.server.give(1, FakeServer.buckets(buckets))
        return farm
    }

    private fun Farm.use(vararg chests: Chest, homes: Homes = Homes(buckets = "")) =
        configure { it.copy(stations = listOf(Station("ferme", pots = pots.map { pot -> Pot(pot) })), chests = chests.toList(), homes = homes) }

    private fun Farm.tour() {
        assertTrue(bot.start())
        runUntil("fin du tour", maxMinutes = 120) { bot.plan?.reason in setOf(WaitReason.GROWTH, WaitReason.WATER) || !bot.isRunning }
    }

    private fun Array<Item?>.buckets() = toList().countBuckets()
    private val Farm.buckets get() = server.carried.countBuckets()
    private val Farm.isDone get() = server.stations.all { it.plantings == 1 && it.isFull }

    @Test
    fun `le matin il range ses seaux a pied, et les reprend l'apres-midi`() {
        val farm = farm(start = "2026-03-10T08:00")
        val chest = farm.server.putChest(bucketSpot)
        farm.use(Chest("ferme", bucketSpot, buckets = true))
        farm.tour()
        assertEquals(1 to 15, farm.buckets to chest.buckets(), farm.report())
        assertNull(farm.server.heldOnCursor)
        assertTrue(farm.isDone) { farm.report() }
        // Un seul /home pour tout le passage
        assertEquals(listOf("ferme"), farm.homes(), farm.report())

        farm.nextSession()
        assertEquals(16 to 0, farm.buckets to chest.buckets(), farm.report())
        assertEquals(listOf("ferme", "ferme"), farm.homes(), farm.report())
        assertTrue(farm.server.stations.all { it.harvests == 1 }) { farm.report() }
        assertEquals(0, farm.server.body.burns)
    }

    @Test
    fun `complete ses seaux avec ceux du coffre, et n'en prend pas trop`() {
        val farm = farm(buckets = 5)
        val chest = farm.server.putChest(bucketSpot, items = arrayOf(FakeServer.buckets(16), FakeServer.buckets(4)))
        farm.use(Chest("ferme", bucketSpot, buckets = true))
        farm.tour()
        assertEquals(16 to 9, farm.buckets to chest.buckets(), farm.report())
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `un coffre voisin passe avant celui qui a son propre home`() {
        val farm = farm(buckets = 0)
        val near = farm.server.putChest(bucketSpot, items = arrayOf(FakeServer.buckets(10)))
        val far = farm.server.addChest("coffre", FakeServer.buckets(16))
        farm.use(Chest("ferme", bucketSpot, buckets = true), homes = Homes(buckets = "coffre"))
        farm.tour()
        assertEquals(Triple(16, 0, 10), Triple(farm.buckets, near.buckets(), far.buckets()), farm.report())
        assertEquals(listOf("ferme", "coffre", "ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `a court de graines en plein tour, il en reprend a pied et continue`() {
        val farm = farm(seeds = 4)
        val chest = farm.server.putChest(seedSpot, items = arrayOf(Farm.seeds(), Farm.seeds()))
        farm.use(Chest("ferme", seedSpot, seeds = true))
        farm.tour()
        assertTrue(farm.isDone) { farm.report() }
        assertEquals(128 + 4 - 11, farm.server.carried.countOf("wheat_seeds") + chest.toList().countOf("wheat_seeds"))
        assertEquals(listOf("ferme"), farm.homes(), farm.report())
    }

    @Test
    fun `des graines reparties dans plusieurs coffres`() {
        val farm = farm(seeds = 0)
        val other = Spot(211, 64, 2)
        farm.server.putChest(seedSpot, items = arrayOf(Farm.seeds(3)))
        farm.server.putChest(other, items = arrayOf(Farm.seeds(20)))
        farm.use(Chest("ferme", seedSpot, seeds = true), Chest("ferme", other, seeds = true))
        farm.tour()
        assertTrue(farm.isDone) { farm.report() }
        assertEquals(1, farm.journalKeys().count { it == "agribot.log.seeds_taken" }, farm.report())
    }

    @Test
    fun `dans un coffre ou toutes les graines se ressemblent, il prend celles de sa plante`() {
        fun named(plant: String, count: Int) = Item("wheat_seeds", count, label = listOf("Graine de $plant", "Station de Croissance"))
        val farm = farm(seeds = 0)
        val chest = farm.server.putChest(seedSpot, items = arrayOf(named("Chou", 64), named("Laitue", 64), named("Brocoli", 64)))
        farm.use(Chest("ferme", seedSpot, seeds = true))
        farm.tour()
        assertTrue(farm.isDone) { farm.report() }
        assertEquals(setOf("Brocoli"), farm.server.stations.map { it.plant?.id }.toSet())
        assertEquals(listOf("Graine de Chou", "Graine de Laitue"), chest.filterNotNull().map { it.label.first() }, farm.report())
    }

    @Test
    fun `des graines au nom d'une autre plante ne servent pas, et le journal le dit`() {
        val farm = farm(seeds = 0)
        farm.server.putChest(seedSpot, items = arrayOf(Item("wheat_seeds", 64, label = listOf("Graine de Chou"))))
        farm.use(Chest("ferme", seedSpot, seeds = true))
        farm.tour()
        assertEquals("agribot.error.seed_chest_empty", farm.bot.stopReason?.key, farm.report())
        assertTrue("agribot.log.other_seeds" in farm.journalKeys()) { farm.report() }
        assertTrue(farm.server.stations.all { it.plantings == 0 })
    }

    @Test
    fun `un grand coffre se remplit aussi dans sa deuxieme moitie`() {
        val farm = farm(start = "2026-03-10T08:00")
        val dirt = Array(30) { Item("dirt", 64) }
        val chest = farm.server.putChest(bucketSpot, bucketSpot.copy(z = 2), items = dirt)
        farm.use(Chest("ferme", bucketSpot.copy(z = 2), buckets = true))
        farm.tour()
        assertEquals(1 to 15, farm.buckets to chest.buckets(), farm.report())
        assertEquals(30 * 64, chest.toList().countOf("dirt"))
    }

    @Test
    fun `sans case vide, il complete les piles de seaux du coffre`() {
        val farm = farm(start = "2026-03-10T08:00", buckets = 12)
        val items = Array(27) { if (it == 20) FakeServer.buckets(3) else Item("dirt", 64) }
        val chest = farm.server.putChest(bucketSpot, items = items)
        farm.use(Chest("ferme", bucketSpot, buckets = true))
        farm.tour()
        assertEquals(1 to 14, farm.buckets to chest.buckets(), farm.report())
        assertNull(farm.server.heldOnCursor)
    }

    @Test
    fun `un coffre emmure ou disparu n'empeche pas de farmer`() {
        val farm = farm(start = "2026-03-10T08:00")
        farm.server.putChest(walledSpot)
        farm.server.world.wallIn(walledSpot)
        farm.use(Chest("ferme", walledSpot, buckets = true), Chest("ferme", bucketSpot, buckets = true))
        farm.tour()
        assertEquals(16, farm.buckets, farm.report())
        assertTrue(farm.isDone) { farm.report() }
        assertEquals(2, farm.journalKeys().count { it == "agribot.log.chest_unreachable" }, farm.report())
        assertTrue("agribot.log.buckets_left" in farm.journalKeys()) { farm.report() }
        assertEquals(1, farm.server.connections)
    }

    @Test
    fun `un coffre protege par le serveur laisse la place au suivant`() {
        val farm = farm(start = "2026-03-10T08:00")
        farm.server.putChest(bucketSpot)
        farm.server.closedBlocks += bucketSpot
        val far = farm.server.addChest("coffre")
        farm.use(Chest("ferme", bucketSpot, buckets = true), homes = Homes(buckets = "coffre"))
        farm.tour()
        assertEquals(1 to 15, farm.buckets to far.buckets(), farm.report())
        assertTrue(farm.isDone) { farm.report() }
        assertFalse("agribot.log.buckets_left" in farm.journalKeys()) { farm.report() }
    }

    @Test
    fun `fonctionne aussi quand chaque station a son propre home`() {
        val farm = Farm("2026-03-10T08:00")
        repeat(3) { farm.server.addStation("st$it") }
        farm.server.give(0, Farm.seeds())
        farm.server.give(1, FakeServer.buckets(16))
        val spot = Spot(107, 64, 2)
        val chest = farm.server.putChest(spot)
        farm.configure { it.copy(chests = listOf(Chest("st1", spot, buckets = true))) }
        farm.tour()
        assertEquals(1 to 15, farm.buckets to chest.buckets(), farm.report())
        assertTrue(farm.isDone) { farm.report() }
        assertEquals(listOf("st1", "st0", "st1", "st2"), farm.homes(), farm.report())
    }

    @Test
    fun `les blocs arrivent apres le joueur, le coffre aussi`() {
        val farm = farm(start = "2026-03-10T08:00")
        farm.server.blocksDelay = 60
        val chest = farm.server.putChest(bucketSpot)
        farm.use(Chest("ferme", bucketSpot, buckets = true))
        farm.tour()
        assertEquals(1 to 15, farm.buckets to chest.buckets(), farm.report())
        assertFalse("agribot.log.chest_unreachable" in farm.journalKeys()) { farm.report() }
    }

    @Test
    fun `actions isolees depuis le panneau`() {
        val farm = farm(seeds = 0, buckets = 1)
        val buckets = farm.server.putChest(bucketSpot, items = arrayOf(FakeServer.buckets(15)))
        farm.server.putChest(seedSpot, items = arrayOf(Farm.seeds()))
        farm.use(Chest("ferme", bucketSpot, buckets = true), Chest("ferme", seedSpot, seeds = true))
        farm.server.joinByHand("play.test.fr")
        for (action in listOf(ManualAction.AdjustBuckets, ManualAction.FetchSeeds)) {
            assertTrue(farm.bot.perform(action))
            farm.runUntil("fin de l'action", maxMinutes = 5) { !farm.bot.isRunning }
            assertNull(farm.bot.stopReason) { farm.report() }
        }
        assertEquals(16 to 0, farm.buckets to buckets.buckets())
        assertEquals(64, farm.server.carried.countOf("wheat_seeds"))
        assertTrue(farm.server.keysHeld.isEmpty())
    }

    @Test
    fun `une station retiree pendant la connexion ne fait pas verser l'eau sur un coffre`() {
        val farm = farm(start = "2026-03-10T14:00", buckets = 0)
        farm.server.give(1, FakeServer.waterBuckets(16))
        farm.server.give(2, FakeServer.buckets(4))
        val chest = farm.server.putChest(bucketSpot)
        farm.use(Chest("ferme", bucketSpot, buckets = true))
        farm.bot.start()
        farm.runUntil("connexion") { farm.bot.phase == Phase.CONNECTING }
        farm.core.save(farm.core.settings.copy(stations = listOf(Station("ferme", enabled = false, pots = pots.map { Pot(it) }))))
        farm.runUntil("fin du passage") { !farm.bot.isActing }
        assertEquals(16 to 4, farm.server.carried.countOf("water_bucket") + farm.server.carried.countOf("bucket") to chest.buckets(), farm.report())
        assertNull(farm.server.menu)
    }
}
