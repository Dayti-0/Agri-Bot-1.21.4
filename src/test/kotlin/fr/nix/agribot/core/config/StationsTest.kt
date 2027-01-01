package fr.nix.agribot.core.config

import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** La liste des stations : seules avec leur home, ou à plusieurs autour du même. */
class StationsTest {
    private val a = Spot(0, 64, 0)
    private val b = Spot(2, 64, 0)
    private val c = Spot(4, 64, 0)
    private val d = Spot(6, 64, 0)

    private fun group(name: String, vararg pots: Spot) = Station(name, pots = pots.map { Pot(it) })

    @Test
    fun `chaque pot est une station, dans l'ordre de la liste`() {
        val settings = Settings(stations = listOf(
            Station("seule"),
            Station("ferme", pots = listOf(Pot(a), Pot(b, enabled = false), Pot(c))),
            Station("repos", enabled = false, pots = listOf(Pot(d))),
            group("serre", d),
        ))
        assertEquals(listOf("seule", "ferme 1", "ferme 3", "serre"), settings.activeStations)
        assertEquals(Stop("seule", "seule"), settings.stop("seule"))
        assertEquals(Stop("ferme 2", "ferme", b, enabled = false), settings.stop("ferme 2"))
        assertEquals(Stop("serre", "serre", d), settings.stop("serre"))
    }

    @Test
    fun `un groupe prend la place des stations qu'il remplace`() {
        val before = listOf(Station("x"), Station("st1"), Station("y"), Station("st2"))
        assertEquals(
            listOf(Station("x"), group("ferme", a, b), Station("y")),
            before.gathered("ferme", listOf(a, b), mapOf("st1" to a, "st2" to b)),
        )
        assertEquals(before + group("ferme", c), before.gathered("ferme", listOf(c), emptyMap()))
        assertEquals(listOf(group("ferme", a)), emptyList<Station>().gathered("ferme", listOf(a), emptyMap()))
    }

    @Test
    fun `un pot n'appartient qu'a un seul groupe`() {
        val before = listOf(group("ferme", a, b), group("serre", c), Station("seule"))
        assertEquals(listOf(group("ferme", a), group("cave", b, c), Station("seule")).toSet(), before.gathered("cave", listOf(b, c), emptyMap()).toSet())
    }

    @Test
    fun `chercher a nouveau garde le nom et les stations desactivees`() {
        val before = listOf(Station("Ferme", enabled = false, pots = listOf(Pot(a, enabled = false), Pot(b))))
        assertEquals(listOf(Station("Ferme", pots = listOf(Pot(c), Pot(a, enabled = false)))), before.gathered("ferme", listOf(c, a), emptyMap()))
    }

    @Test
    fun `une station garde son histoire quand elle change de nom, de numero ou de groupe`() {
        val before = listOf(Station("x"), group("ferme", a, b, c))
        // Renommée
        assertEquals(mapOf("z" to "z", "x" to "z", "ferme 1" to "ferme 1", "ferme 2" to "ferme 2", "ferme 3" to "ferme 3"), followStations(before, listOf(Station("z"), group("ferme", a, b, c))))
        assertEquals("champ 2", followStations(before, listOf(Station("x"), group("champ", a, b, c)))["ferme 2"])
        // Un pot de moins : les numéros suivants reculent
        val fewer = followStations(before, listOf(Station("x"), group("ferme", b, c)))
        assertEquals(mapOf("x" to "x", "ferme 2" to "ferme 1", "ferme 3" to "ferme 2"), fewer)
        // Devenue un pot du groupe
        assertEquals("ferme 4", followStations(before, listOf(group("ferme", a, b, c, d)), doubles = mapOf("x" to d))["x"])
        // Supprimée
        assertEquals(mapOf("x" to "x"), followStations(before, listOf(Station("x"))))
        // Deux stations qui échangent leur place restent elles-mêmes
        assertEquals(mapOf("x" to "x", "y" to "y"), followStations(listOf(Station("x"), Station("y")), listOf(Station("y"), Station("x"))))
    }

    @Test
    fun `la memoire de la ferme suit les reglages`() {
        val core = Farm().core
        fun save(vararg stations: Station) = core.save(core.settings.copy(stations = stations.toList()))
        save(Station("st1"), group("ferme", a, b, c))
        listOf("st1", "ferme 1", "ferme 2", "ferme 3").forEach { core.ledger.planted(it, "Plante de $it") }

        save(Station("st9"), group("ferme", c, a))
        assertEquals(
            mapOf("st9" to "Plante de st1", "ferme 1" to "Plante de ferme 3", "ferme 2" to "Plante de ferme 1"),
            core.ledger.memory.stations.mapValues { it.value.plant },
        )
        save()
        assertTrue(core.ledger.memory.stations.isEmpty())
    }
}
