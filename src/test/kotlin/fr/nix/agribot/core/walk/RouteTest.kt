package fr.nix.agribot.core.walk

import fr.nix.agribot.core.game.FlowerPot
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.random.Random

class RouteTest {
    private fun pot(x: Int, z: Int, y: Int = 64) = Spot(x, y, z)

    /** Un U ouvert vers les z positifs : une branche, le fond, l'autre branche */
    private val horseshoe = (6 downTo 0 step 2).map { pot(0, it) } + listOf(2, 4, 6).map { pot(it, 0) } + (2..6 step 2).map { pot(6, it) }

    @Test
    fun `suit le U d'un bout a l'autre, quel que soit l'ordre des pots`() {
        val start = Position(0.5, 64.0, 9.5)
        repeat(20) { seed ->
            assertEquals(horseshoe, shortestWalk(start, horseshoe.shuffled(Random(seed))))
        }
    }

    @Test
    fun `commence par le bout du U le plus proche du home`() {
        val start = Position(6.5, 64.0, 9.5)
        assertEquals(horseshoe.reversed(), shortestWalk(start, horseshoe))
    }

    @Test
    fun `depuis le fond du U, commence quand meme par un bout`() {
        // Partir du milieu obligerait à longer deux fois la même branche
        val walk = shortestWalk(Position(3.5, 64.0, 2.5), horseshoe)
        assertEquals(setOf(horseshoe.first(), horseshoe.last()), setOf(walk.first(), walk.last()))
    }

    @Test
    fun `une ou zero station`() {
        val start = Position(0.0, 64.0, 0.0)
        assertEquals(emptyList<Spot>(), shortestWalk(start, emptyList()))
        assertEquals(listOf(pot(3, 3)), shortestWalk(start, listOf(pot(3, 3))))
    }

    @Test
    fun `le groupe va de voisin en voisin, sans prendre la ferme d'a cote`() {
        val line = (0..30 step 5).map { FlowerPot(pot(it, 3)) }
        val otherFarm = listOf(FlowerPot(pot(3, 20)), FlowerPot(pot(5, 20)))
        assertEquals(line.toSet(), neighbours(Position(0.5, 64.0, 0.5), (line + otherFarm).shuffled(Random(1))).toSet())
    }

    @Test
    fun `sans pot tout pres du home, il n'y a pas de groupe`() {
        assertEquals(emptyList<FlowerPot>(), neighbours(Position(0.5, 64.0, 0.5), listOf(FlowerPot(pot(20, 0)))))
    }
}
