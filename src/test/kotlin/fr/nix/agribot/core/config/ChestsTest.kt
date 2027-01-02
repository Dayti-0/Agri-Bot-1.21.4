package fr.nix.agribot.core.config

import com.google.gson.Gson
import fr.nix.agribot.core.game.Container
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** Liste des coffres posés près des stations. */
class ChestsTest {
    private val a = Spot(1, 64, 1)
    private val b = Spot(5, 64, 1)
    private val c = Spot(9, 64, 1)

    @Test
    fun `les coffres voisins passent avant ceux qui ont leur propre home`() {
        val settings = Settings(
            chests = listOf(Chest("ferme", a, seeds = true), Chest("ferme", b, buckets = true), Chest("ferme", c), Chest("autre", Spot(0, 0, 0), buckets = true, seeds = true)),
            homes = Homes(buckets = "coffre", backup = "secours", seeds = "graines"),
        )
        assertEquals(listOf("5 64 1", "0 0 0", "coffre", "secours"), settings.bucketDepots.map { it.name })
        assertEquals(listOf("1 64 1", "0 0 0", "graines"), settings.seedDepots.map { it.name })
        assertEquals(listOf("5 64 1", "0 0 0", "coffre", "secours"), settings.depotsForExtraBuckets(untilLater = true).map { it.name })
        assertEquals(listOf("5 64 1", "0 0 0", "secours", "coffre"), settings.depotsForExtraBuckets(untilLater = false).map { it.name })
        assertEquals(emptyList<Depot>(), Settings(homes = Homes(buckets = "")).bucketDepots)
    }

    @Test
    fun `un nouveau reperage remplace les coffres connus sans changer leur ordre`() {
        val known = listOf(Chest("ferme", a, buckets = true), Chest("ferme", b, seeds = true))
        val found = ChestsFound(listOf(Chest("ferme", c, seeds = true), Chest("fond", a, buckets = true)), gone = setOf(b))
        assertEquals(listOf(Chest("fond", a, buckets = true), Chest("ferme", c, seeds = true)), known.gathered(found))
        assertEquals(known, known.gathered(ChestsFound(emptyList())))
    }

    @Test
    fun `un grand coffre se retrouve par l'une ou l'autre de ses moities`() {
        val known = listOf(Chest("ferme", b, seeds = true))
        assertEquals(known[0], known.at(Container(listOf(a, b))))
        assertEquals(null, known.at(Container(listOf(a))))
    }

    @Test
    fun `un home renomme dans la liste des stations l'est aussi pour ses coffres`() {
        val farm = Farm()
        farm.configure { it.copy(stations = listOf(Station("ferme", pots = listOf(Pot(Spot(0, 64, 0)))), Station("seule")), chests = listOf(Chest("ferme", a), Chest("seule", b), Chest("ailleurs", c))) }
        fun rename(change: (List<Station>) -> List<Station>): List<String> {
            farm.core.save(farm.core.settings.copy(stations = change(farm.core.settings.stations)))
            return farm.core.settings.chests.map { it.home }
        }
        assertEquals(listOf("champ", "seule", "ailleurs"), rename { stations -> stations.map { if (it.name == "ferme") it.copy(name = "champ") else it } })
        assertEquals(listOf("champ", "isolee", "ailleurs"), rename { stations -> stations.map { if (it.name == "seule") it.copy(name = "isolee") else it } })
        // Changer l'ordre ou retirer une station ne renomme rien
        assertEquals(listOf("champ", "isolee", "ailleurs"), rename { it.reversed() })
        assertEquals(listOf("champ", "isolee", "ailleurs"), rename { it.drop(1) })
    }

    @Test
    fun `un fichier d'une version precedente n'a aucun coffre voisin et garde ses homes`() {
        val farm = Farm()
        farm.folder.resolve("agribot").createDirectories().resolve("settings.json").writeText("""{"version": 2, "stations": [{"name": "st1", "enabled": true}], "homes": {"buckets": "coffre2"}}""")
        farm.restartGame()
        assertEquals(emptyList<Chest>(), farm.core.settings.chests)
        assertEquals("coffre2", farm.core.settings.homes.buckets)
    }

    @Test
    fun `un fichier abime ne fait perdre que les coffres invalides`() {
        val repairs = mutableListOf<String>()
        val settings = Gson().fromJson(
            """{"chests": [{"home": " ferme ", "x": 1, "y": 64, "z": 1, "buckets": true}, null, {"x": 5, "y": 64, "z": 1}, {"home": "ferme", "x": 1, "y": 64, "z": 1, "seeds": true}, {"home": "ferme", "x": 9, "y": 64, "z": 1}]}""",
            Settings::class.java,
        ).repaired(repairs)
        assertEquals(listOf(Chest("ferme", a, buckets = true), Chest("ferme", c)), settings.chests)
        assertTrue(repairs.any { it.startsWith("chests: 5 -> 2") }) { repairs.toString() }
    }

    @Test
    fun `les coffres sont enregistres dans le fichier`() {
        val farm = Farm()
        farm.configure { it.copy(chests = listOf(Chest("ferme", a, buckets = true))) }
        assertTrue("\"chests\"" in farm.folder.resolve("agribot/settings.json").readText())
        farm.restartGame()
        assertEquals(listOf(Chest("ferme", a, buckets = true)), farm.core.settings.chests)
    }
}
