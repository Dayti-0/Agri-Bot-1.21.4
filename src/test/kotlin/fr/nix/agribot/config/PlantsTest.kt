package fr.nix.agribot.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

class PlantsTest {
    @Test
    fun `chaque plante a un temps de croissance et un prix`() {
        for (name in PlantEconomics.getNames()) assertNotNull(Plants.get(name), name)
        assertEquals(Plants.getNames().size, PlantEconomics.getNames().size)
    }

    @Test
    fun `le boost ne s'applique qu'a la tige quand il y a plusieurs fruits`() {
        assertEquals(50 + 3 * 10, PlantData(100, 10, 3, "melon_seeds").tempsTotalCroissance(100f))
        assertEquals(55, PlantData(100, 10, 1, "melon_seeds").tempsTotalCroissance(100f))
        assertEquals(110, PlantData(100, 10, 1, "melon_seeds").tempsTotalCroissance(-20f))
    }

    @Test
    fun `les nombres s'affichent pareil dans toutes les langues`() {
        val language = Locale.getDefault()
        try {
            Locale.setDefault(Locale.FRANCE)
            assertEquals("1 234 567", StatsConfig().formatNumber(1_234_567))
            assertEquals("1 234,5", StatsConfig().formatNumber(1234.5))
        } finally {
            Locale.setDefault(language)
        }
    }

    @Test
    fun `le profit par heure tient compte du boost`() {
        val ranking = PlantEconomics.getAllSortedByProfitPerHour(0f)
        assertEquals(PlantEconomics.getNames().size, ranking.size)
        assertEquals(ranking.sortedByDescending { it.second }, ranking)

        val economics = PlantEconomics.get("Brocoli")!!
        val hours = Plants.get("Brocoli")!!.tempsTotalCroissance(0f) / 60.0
        assertEquals(economics.profit / hours, PlantEconomics.getProfitPerHour("Brocoli", 0f)!!, 0.001)
        assertTrue(PlantEconomics.getProfitPerHour("Brocoli", 100f)!! > PlantEconomics.getProfitPerHour("Brocoli", 0f)!!)
    }
}
