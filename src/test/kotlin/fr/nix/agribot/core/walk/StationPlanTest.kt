package fr.nix.agribot.core.walk

import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class StationPlanTest {
    private fun plan(pots: List<Spot>, width: Int = 300) = StationPlan(pots, width, 17, 13)

    private fun StationPlan.check(width: Int) {
        assertTrue(tiles.all { it.x >= 0 && it.x + tileWidth <= width && it.y >= 0 && it.y + tileHeight <= height }) { "$tiles sur $width x $height" }
        for ((index, a) in tiles.withIndex()) for (b in tiles.drop(index + 1)) {
            assertTrue(abs(a.x - b.x) >= tileWidth || abs(a.y - b.y) >= tileHeight) { "$a et $b se chevauchent" }
        }
    }

    @Test
    fun `montre le U tel qu'il est, avec ses numeros`() {
        val pots = Farm.HORSESHOE
        val plan = plan(pots)
        plan.check(300)
        assertTrue(plan.hasNumbers)
        // La branche ouest à gauche, et le fond, au sud, en bas
        assertTrue(plan.tiles[0].x < plan.tiles[10].x)
        assertEquals(plan.tiles[0].y, plan.tiles[10].y)
        assertTrue(plan.tiles[5].y > plan.tiles[0].y)
    }

    @Test
    fun `un groupe en longueur est couche, sans etre retourne`() {
        // Une ligne vers le sud, avec un pot de plus à l'est du premier
        val pots = (0..20 step 2).map { Spot(0, 64, it) } + Spot(2, 64, 0)
        val plan = plan(pots)
        plan.check(300)
        assertTrue(plan.height < 60) { "${plan.height}" }
        // Le sud est à droite : l'est est donc en haut
        assertTrue(plan.tiles[10].x > plan.tiles[0].x)
        assertTrue(plan.tiles.last().y < plan.tiles[0].y)
    }

    @Test
    fun `beaucoup de stations serrees tiennent quand meme, sans numero`() {
        val pots = (0..40).map { Spot(it, 64, 0) }
        val plan = plan(pots, width = 200)
        plan.check(200)
        assertFalse(plan.hasNumbers)
    }

    @Test
    fun `une seule station, ou deux tres eloignees`() {
        plan(listOf(Spot(5, 64, 5))).check(300)
        val plan = plan(listOf(Spot(0, 64, 0), Spot(48, 64, 0)))
        plan.check(300)
        assertTrue(plan.hasNumbers)
    }

    @Test
    fun `un plan par etage quand des stations sont superposees`() {
        val ground = listOf(Spot(0, 64, 0), Spot(2, 64, 0))
        assertEquals(listOf(ground), StationPlan.floors(ground))
        assertEquals(listOf(ground + Spot(4, 65, 0)), StationPlan.floors(ground + Spot(4, 65, 0)))
        val above = ground.map { it.copy(y = 68) }
        assertEquals(listOf(ground, above), StationPlan.floors(above + ground))
    }
}
