package fr.nix.agribot.core.stats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChartScaleTest {
    @Test
    fun `les graduations sont rondes et contiennent toutes les valeurs`() {
        val scale = ChartScale(listOf(12_600.0, 87_300.0, 45_000.0))
        assertEquals(listOf(0.0, 50_000.0, 100_000.0), scale.ticks)
        assertEquals(0.873, scale.position(87_300.0), 1e-9)
    }

    @Test
    fun `les pertes passent sous zero`() {
        val scale = ChartScale(listOf(300.0, -120.0))
        assertEquals(listOf(-200.0, 0.0, 200.0, 400.0), scale.ticks)
        assertTrue(scale.position(-120.0) < scale.position(0.0))
    }

    @Test
    fun `des valeurs nulles ou absentes donnent un axe utilisable`() {
        for (values in listOf(emptyList(), listOf(0.0), listOf(0.0, 0.0))) {
            val scale = ChartScale(values)
            assertEquals(0.0, scale.min)
            assertTrue(scale.max > 0)
            assertEquals(0.0, scale.position(0.0))
        }
    }

    @Test
    fun `que des pertes`() {
        val scale = ChartScale(listOf(-787.5, -100.0))
        assertEquals(0.0, scale.max)
        assertEquals(listOf(-1000.0, -500.0, 0.0), scale.ticks)
    }
}
