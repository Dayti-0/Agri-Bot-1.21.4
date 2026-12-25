package fr.nix.agribot.core.plant

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlantsTest {
    private fun plant(stem: Int, fruit: Int, fruits: Int) = Plant("x", "x", "melon_seeds", stem, fruit, fruits, 10.0, 30.0)

    @Test
    fun `les 26 plantes de la version precedente sont la, sans doublon`() {
        assertEquals(26, Plants.all.size)
        assertEquals(26, Plants.all.map { it.id }.toSet().size)
        for (plant in Plants.all) {
            assertTrue(plant.growthMinutes(0f) > 0 && plant.cost > 0 && plant.revenue > 0, plant.id)
            assertTrue(plant.seed.isNotBlank() && ':' !in plant.seed, plant.id)
        }
        assertEquals("Brocoli", Plants.default.id)
    }

    @Test
    fun `le boost ne s'applique qu'a la tige quand il y a plusieurs fruits`() {
        assertEquals(50 + 3 * 10, plant(100, 10, 3).growthMinutes(100f))
        assertEquals(55, plant(100, 10, 1).growthMinutes(100f))
        assertEquals(110, plant(100, 10, 1).growthMinutes(-20f))
    }

    @Test
    fun `une pousse n'est jamais annoncee trop courte`() {
        // 100 / 1,29 = 77,5 minutes
        assertEquals(78, plant(100, 0, 1).growthMinutes(29f))
    }

    @Test
    fun `classement par profit horaire`() {
        val ranking = PlantBook().byProfitPerHour(29f)
        assertEquals(26, ranking.size)
        assertEquals(ranking.sortedByDescending { it.profitPerHour(29f) }, ranking)
        assertEquals((12600.0 - 1292.5) / (360 / 60.0), Plants.default.profitPerHour(0f), 0.001)
        assertTrue(Plants.default.profitPerHour(100f) > Plants.default.profitPerHour(0f))
    }

    @Test
    fun `les prix du joueur remplacent ceux du mod`() {
        val book = PlantBook(mapOf("Zucchini" to PlantPrice(90.0, 1125.0), "Inconnue" to PlantPrice(1.0, 1.0)))
        assertEquals(1035.0, book.find("Zucchini")!!.profit)
        assertEquals(Plants.find("Ail"), book.find("Ail"))
        assertEquals(26, book.plants.size)
    }
}
