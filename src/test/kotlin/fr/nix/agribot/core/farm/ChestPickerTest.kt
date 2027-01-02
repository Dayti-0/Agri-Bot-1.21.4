package fr.nix.agribot.core.farm

import fr.nix.agribot.core.bot.ManualAction
import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.ChestRole
import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import fr.nix.agribot.core.walk.chestCenter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Le joueur ouvre un coffre et dit au bot à quoi il sert. */
class ChestPickerTest {
    private val farm = Farm()
    private val server get() = farm.server
    private val picker get() = farm.core.chestPicker
    private val chests get() = farm.core.settings.chests
    private val spot = Spot(300, 64, 303)

    init {
        server.addPlace("reserve", Position(300.5, 64.0, 300.5))
        server.putChest(spot)
        farm.configure()
        server.joinByHand("play.test.fr")
        farm.tick(5)
    }

    private fun goTo(name: String) {
        server.command("home $name")
        farm.tick(40)
    }

    private fun open(chest: Spot = spot) {
        server.select(8)
        server.lookAt(chest.chestCenter)
        farm.tick()
        server.useItem()
        farm.tick(10)
    }

    private fun close() {
        server.closeMenu()
        farm.tick(5)
    }

    @Test
    fun `un clic donne un role au coffre ouvert, un autre le retire`() {
        goTo("reserve")
        assertNull(picker.opened)
        open()
        assertEquals(spot, picker.opened?.spot, farm.report())
        assertEquals("reserve", picker.home)
        assertFalse(picker.has(ChestRole.BUCKETS))

        picker.toggle(ChestRole.BUCKETS)
        assertEquals(listOf(Chest("reserve", spot, buckets = true)), chests)
        assertTrue(picker.has(ChestRole.BUCKETS))
        picker.toggle(ChestRole.SEEDS)
        assertEquals(listOf(Chest("reserve", spot, buckets = true, seeds = true)), chests)
        picker.toggle(ChestRole.BUCKETS)
        picker.toggle(ChestRole.SEEDS)
        // Il reste dans la liste : le repérage ne le reprendra pas
        assertEquals(listOf(Chest("reserve", spot)), chests)

        close()
        assertNull(picker.opened)
        picker.toggle(ChestRole.BUCKETS)
        assertEquals(listOf(Chest("reserve", spot)), chests)
    }

    @Test
    fun `le choix est enregistre et le bot s'en sert`() {
        server.addStation("st1")
        server.give(0, Farm.seeds())
        farm.configure()
        goTo("reserve")
        open()
        picker.toggle(ChestRole.BUCKETS)
        close()
        server.give(1, FakeServer.buckets(16))
        server.give(2, FakeServer.buckets(5))
        farm.restartGame()
        assertEquals(listOf(Chest("reserve", spot, buckets = true)), chests)

        server.commands.clear()
        farm.bot.start()
        farm.runUntil("fin du passage") { farm.bot.plan?.reason == WaitReason.GROWTH }
        assertTrue("agribot.log.buckets_moved" in farm.journalKeys()) { farm.report() }
        assertEquals(listOf("reserve", "st1"), farm.homes(), farm.report())
    }

    @Test
    fun `sans home connu a proximite, rien a choisir`() {
        server.addPlace("loin", Position(330.5, 64.0, 303.5))
        open()
        assertNull(picker.home)
        goTo("loin")
        // Le joueur marche du home jusqu'au coffre : trop loin pour le bot
        server.body.put(Position(300.5, 64.0, 300.5))
        open()
        assertEquals(spot, picker.opened?.spot, farm.report())
        assertNull(picker.home)
        picker.toggle(ChestRole.BUCKETS)
        assertEquals(emptyList<Chest>(), chests)
    }

    @Test
    fun `pres d'un groupe de stations, son home est trouve sans aucun trajet`() {
        val pots = listOf(Spot(296, 64, 300), Spot(304, 64, 300))
        pots.forEach { server.addPot(it) }
        server.addPlace("ferme", Position(320.5, 64.0, 300.5))
        farm.configure { it.copy(stations = listOf(Station("ferme", pots = pots.map { pot -> Pot(pot) }))) }
        goTo("reserve")
        open()
        // « ferme 2 » est à cinq blocs, le home « reserve » à trois : le plus proche l'emporte
        assertEquals("reserve", picker.home, farm.report())
        close()
        returnTo(Position(302.5, 64.0, 302.5))
        open()
        assertEquals("ferme", picker.home, farm.report())
    }

    /** Comme si le joueur s'était reconnecté là où il était : aucun /home depuis */
    private fun returnTo(place: Position) {
        farm.restartGame()
        server.joinByHand("play.test.fr")
        farm.tick(5)
        server.body.put(place)
        farm.tick(5)
    }

    @Test
    fun `un menu qui ne vient pas d'un coffre n'en est pas un`() {
        server.addStation("st1")
        farm.configure()
        goTo("st1")
        server.lookAt(server.places.getValue("st1").target)
        farm.tick()
        server.useItem()
        farm.tick(10)
        assertTrue(server.menu != null)
        assertNull(picker.opened)
    }

    @Test
    fun `un menu ouvert longtemps apres le clic ne vient pas de ce coffre`() {
        goTo("reserve")
        server.closedBlocks += spot
        open()
        assertNull(server.menu)
        farm.tick(80)
        server.openMenuByCommand()
        farm.tick(10)
        assertTrue(server.menu != null)
        assertNull(picker.opened)
    }

    @Test
    fun `un coffre ouvert par le bot ne montre aucun bouton`() {
        server.putChest(spot, items = arrayOf(FakeServer.buckets(3)))
        goTo("reserve")
        farm.bot.perform(ManualAction.FindChests("reserve"))
        farm.runUntil("coffre ouvert") { server.menu != null }
        farm.tick(3)
        assertNull(picker.opened)
        farm.runUntil("fin du repérage") { !farm.bot.isRunning }
        assertEquals(listOf(Chest("reserve", spot, buckets = true)), chests, farm.report())
    }

    @Test
    fun `sur un autre serveur, rien n'est propose`() {
        server.joinByHand("mc.autre.fr")
        goTo("reserve")
        open()
        assertTrue(server.menu != null)
        assertNull(picker.opened)
    }

    @Test
    fun `un grand coffre se reconnait a ses deux moities`() {
        val second = spot.copy(x = 301)
        server.putChest(spot, second)
        farm.core.save(farm.core.settings.copy(chests = listOf(Chest("reserve", second, seeds = true))))
        goTo("reserve")
        open()
        assertTrue(picker.has(ChestRole.SEEDS))
        picker.toggle(ChestRole.BUCKETS)
        assertEquals(listOf(Chest("reserve", second, buckets = true, seeds = true)), chests)
    }
}
