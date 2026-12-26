package fr.nix.agribot.core.bot

import fr.nix.agribot.core.config.Homes
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.countBuckets
import fr.nix.agribot.core.game.countOf
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

/** Seaux et graines : coffres, réserve, inventaire encombré. */
class SuppliesTest {
    private fun farm(start: String = "2026-03-10T14:00", stations: Int = 2): Farm {
        val farm = Farm(start)
        repeat(stations) { farm.server.addStation("st$it") }
        farm.server.give(0, Farm.seeds())
        farm.configure()
        return farm
    }

    private fun Farm.tour() {
        assertTrue(bot.start())
        runUntil("fin du tour", maxMinutes = 120) { bot.plan?.reason in setOf(WaitReason.GROWTH, WaitReason.WATER) || !bot.isRunning }
    }

    private fun Farm.homes(homes: Homes) = core.save(core.settings.copy(homes = homes))
    private fun Array<Item?>.buckets() = toList().countBuckets()
    private val Farm.buckets get() = server.carried.countBuckets()

    @Test
    fun `le matin, garde un seul seau et depose les autres`() {
        val farm = farm(start = "2026-03-10T08:00")
        val chest = farm.server.addChest("coffre")
        farm.homes(Homes(buckets = "coffre"))
        farm.server.give(3, FakeServer.buckets(16))
        farm.tour()
        assertEquals(1, farm.buckets, farm.report())
        assertEquals(15, chest.buckets())
        assertNull(farm.server.heldOnCursor)
        assertTrue(farm.server.stations.all { it.plantings == 1 && it.isFull }) { farm.report() }
    }

    @Test
    fun `reprend ses seaux l'apres-midi`() {
        val farm = farm()
        val chest = farm.server.addChest("coffre", FakeServer.buckets(15))
        farm.homes(Homes(buckets = "coffre"))
        farm.server.give(3, FakeServer.buckets(1))
        farm.tour()
        assertEquals(16, farm.buckets, farm.report())
        assertEquals(0, chest.buckets())
    }

    @ParameterizedTest
    @CsvSource("0,16", "1,15", "5,11", "15,1", "16,0")
    fun `prend exactement le nombre de seaux qui manque`(carried: Int, missing: Int) {
        val farm = farm()
        val chest = farm.server.addChest("coffre", FakeServer.buckets(16), FakeServer.buckets(16))
        farm.homes(Homes(buckets = "coffre"))
        if (carried > 0) farm.server.give(3, FakeServer.buckets(carried))
        farm.tour()
        assertEquals(16, farm.buckets, farm.report())
        assertEquals(32 - missing, chest.buckets())
        assertNull(farm.server.heldOnCursor)
    }

    @Test
    fun `complete avec le coffre de secours`() {
        val farm = farm()
        val main = farm.server.addChest("coffre", FakeServer.buckets(3))
        val backup = farm.server.addChest("secours", Item("dirt"), FakeServer.buckets(16))
        farm.homes(Homes(buckets = "coffre", backup = "secours"))
        farm.tour()
        assertEquals(16, farm.buckets, farm.report())
        assertEquals(0, main.buckets())
        assertEquals(3, backup.buckets())
    }

    @Test
    fun `depose les seaux en trop dans le coffre de secours`() {
        val farm = farm()
        val main = farm.server.addChest("coffre")
        val backup = farm.server.addChest("secours")
        farm.homes(Homes(buckets = "coffre", backup = "secours"))
        farm.server.give(2, FakeServer.buckets(16))
        farm.server.give(20, FakeServer.waterBuckets(4))
        farm.tour()
        assertEquals(16, farm.buckets, farm.report())
        assertEquals(0, main.buckets())
        assertEquals(4, backup.buckets())
    }

    @Test
    fun `un coffre a seaux inaccessible n'empeche pas de farmer`() {
        val farm = farm()
        farm.server.addChest("coffre", FakeServer.buckets(15))
        farm.server.closedPlaces += "coffre"
        farm.homes(Homes(buckets = "coffre"))
        farm.server.give(3, FakeServer.buckets(1))
        farm.tour()
        assertTrue("agribot.log.chest_unreachable" in farm.journalKeys())
        assertTrue(farm.server.stations.all { it.plantings == 1 && it.isFull }) { farm.report() }
        assertEquals(1, farm.server.connections)
    }

    @Test
    fun `sans aucun seau, plante quand meme et ne revient pas en boucle pour arroser`() {
        val farm = farm()
        farm.tour()
        assertTrue(farm.server.stations.all { it.plantings == 1 })
        assertTrue("agribot.log.no_bucket" in farm.journalKeys())
        assertTrue(farm.bot.plan!!.at - farm.clock.millis() > 60 * 60_000) { farm.report() }
    }

    @Test
    fun `utilise les seaux restes dans l'inventaire`() {
        val farm = farm()
        farm.server.give(22, FakeServer.buckets(16))
        farm.tour()
        assertTrue(farm.server.stations.all { it.isFull }) { farm.report() }
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 4, 16])
    fun `arrose quel que soit le nombre de seaux`(count: Int) {
        val farm = farm()
        farm.server.give(3, FakeServer.buckets(count))
        farm.tour()
        assertTrue(farm.server.stations.all { it.isFull }) { farm.report() }
        assertEquals(count, farm.buckets)
    }

    @Test
    fun `s'arrete de verser quand le serveur refuse l'eau sans l'annoncer`() {
        val farm = farm()
        farm.server.announcesFull = false
        farm.server.give(3, FakeServer.buckets(16))
        farm.tour()
        assertTrue("agribot.log.full_not_announced" in farm.journalKeys())
        assertTrue(farm.server.stations.all { it.isFull && it.plantings == 1 }) { farm.report() }
        assertEquals(1, farm.server.connections)
    }

    @Test
    fun `signale que la commande eau ne marche plus`() {
        val farm = farm()
        farm.server.eauWorks = false
        farm.server.give(3, FakeServer.buckets(16))
        farm.bot.start()
        farm.runUntil("erreur", maxMinutes = 10) { farm.bot.plan?.reason == WaitReason.ERROR }
        assertEquals("agribot.error.refill", farm.bot.plan?.detail?.key)
    }

    @Test
    fun `prend des graines dans la reserve de l'inventaire avant d'aller au coffre`() {
        val farm = farm()
        val chest = farm.server.addChest("graines", Farm.seeds())
        farm.homes(Homes(buckets = "", seeds = "graines"))
        farm.server.give(0, null)
        farm.server.give(30, Farm.seeds(10))
        farm.server.give(3, FakeServer.buckets(16))
        farm.tour()
        assertTrue(farm.server.stations.all { it.plantings == 1 }) { farm.report() }
        assertEquals(8, farm.server.carried.countOf("wheat_seeds"))
        assertEquals(64, chest.toList().countOf("wheat_seeds"))
    }

    @Test
    fun `remplit sa reserve au coffre a graines sans envahir la barre d'objets`() {
        val farm = farm()
        farm.server.addChest("graines", *Array(27) { Farm.seeds() })
        farm.homes(Homes(buckets = "", seeds = "graines"))
        farm.server.give(0, null)
        farm.server.give(3, FakeServer.buckets(16))
        farm.tour()
        val stacks = farm.server.carried.withIndex().filter { it.value?.id == "wheat_seeds" }
        assertEquals(1, stacks.count { it.index < 9 }, farm.report())
        assertEquals(5, stacks.count { it.index >= 9 })
        assertTrue(farm.server.stations.all { it.plantings == 1 && it.isFull }) { farm.report() }
    }

    @Test
    fun `barre d'objets pleine, il fait de la place sans rien perdre`() {
        val farm = farm()
        for (slot in 0..8) farm.server.give(slot, Item("cobblestone", 64))
        farm.server.give(4, FakeServer.buckets(16))
        farm.server.give(12, Farm.seeds(10))
        farm.tour()
        assertTrue(farm.server.stations.all { it.plantings == 1 && it.isFull }) { farm.report() }
        assertEquals(8 * 64, farm.server.carried.countOf("cobblestone"))
    }

    @Test
    fun `coffre a graines vide, il s'arrete et l'explique`() {
        val farm = farm()
        farm.server.addChest("graines", Item("dirt", 64))
        farm.homes(Homes(buckets = "", seeds = "graines"))
        farm.server.give(0, null)
        farm.tour()
        assertEquals("agribot.error.seed_chest_empty", farm.bot.stopReason?.key, farm.report())
    }

    @Test
    fun `actions isolees depuis le panneau`() {
        val farm = farm()
        val chest = farm.server.addChest("coffre", FakeServer.buckets(16))
        farm.server.addChest("graines", Farm.seeds())
        farm.homes(Homes(buckets = "coffre", seeds = "graines"))
        farm.server.joinByHand("play.test.fr")

        fun perform(action: ManualAction) {
            assertTrue(farm.bot.perform(action))
            farm.runUntil("fin de l'action", maxMinutes = 5) { !farm.bot.isRunning }
            assertNull(farm.bot.stopReason) { farm.report() }
            assertEquals("play.test.fr", farm.server.serverAddress)
        }
        perform(ManualAction.AdjustBuckets)
        assertEquals(16, farm.buckets)
        assertEquals(0, chest.buckets())
        perform(ManualAction.FillBuckets)
        assertEquals(16, farm.server.carried.countOf("water_bucket"))
        perform(ManualAction.FetchSeeds)
        assertEquals(128, farm.server.carried.countOf("wheat_seeds"))
        perform(ManualAction.VisitStation("st1"))
        assertEquals(listOf(0, 1), farm.server.stations.map { it.plantings })
        assertEquals(0, farm.server.connections)
    }

    @Test
    fun `une action isolee impossible est expliquee`() {
        val farm = farm()
        farm.server.joinByHand("play.test.fr")
        assertTrue(farm.bot.perform(ManualAction.FillBuckets))
        farm.runUntil("fin de l'action") { !farm.bot.isRunning }
        assertEquals("agribot.error.no_empty_bucket", farm.bot.stopReason?.key)
        assertEquals(listOf("agribot.action.fill_buckets"), farm.notices.map { it.second.key })
        farm.server.disconnect()
        assertTrue(!farm.bot.perform(ManualAction.FillBuckets))
    }
}
