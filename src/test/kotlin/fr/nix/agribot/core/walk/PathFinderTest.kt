package fr.nix.agribot.core.walk

import fr.nix.agribot.core.bot.TickScript
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.simulation.FakeBlock
import fr.nix.agribot.core.simulation.FakeWorld
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PathFinderTest {
    private val world = FakeWorld()
    private val start = Position(0.5, 64.0, 0.5)

    private fun path(to: Spot, from: Position = start, overPots: Boolean = false, blocked: Set<Spot> = emptySet()): List<Position>? =
        waypoints(to, from, overPots, blocked)?.map { it.place }

    private fun waypoints(to: Spot, from: Position = start, overPots: Boolean = false, blocked: Set<Spot> = emptySet()): List<Waypoint>? {
        val goal = Position(to.x + 0.5, to.y.toDouble(), to.z + 0.5)
        var path: List<Waypoint>? = null
        val script = TickScript()
        script.start {
            path = PathFinder(world, overPots, blocked, rest = script::nextTick).find(from, { it.flatDistanceTo(goal) }) { it.spot == to }
        }
        var ticks = 0
        while (script.isRunning) {
            script.tick()
            assertTrue(ticks++ < 1000)
        }
        return path
    }

    private fun Position.near(x: Double, y: Double, z: Double) = distanceTo(Position(x, y, z)) < 0.01

    @Test
    fun `sans obstacle, va tout droit`() {
        val path = path(Spot(7, 64, 3))
        assertEquals(listOf(Position(7.5, 64.0, 3.5)), path)
    }

    @Test
    fun `contourne un mur sans le froler`() {
        world.put(FakeBlock.STONE, -3..3, 64..65, 3..3)
        val path = path(Spot(0, 64, 6))!!
        assertTrue(path.size > 1)
        // Le joueur fait 0,6 bloc de large : il passe à côté du mur, jamais dedans
        (listOf(start) + path).zipWithNext { from, to ->
            for (step in 0..100) {
                val x = from.x + (to.x - from.x) * step / 100
                val z = from.z + (to.z - from.z) * step / 100
                assertTrue(z < 2.7 || z > 4.3 || x < -3.3 || x > 4.3) { "$x $z sur $path" }
            }
        }
    }

    /** Une pièce fermée, coupée en deux par un mur en z = 3 */
    private fun room() {
        for (x in listOf(-5, 5)) world.put(FakeBlock.STONE, x..x, 64..66, -3..9)
        for (z in listOf(-3, 3, 9)) world.put(FakeBlock.STONE, -5..5, 64..66, z..z)
    }

    private fun dig(x: IntRange, y: IntRange, z: IntRange) {
        for (a in x) for (b in y) for (c in z) world.remove(Spot(a, b, c))
    }

    @Test
    fun `passe par une ouverture d'un bloc, si elle est assez haute`() {
        room()
        assertNull(path(Spot(0, 64, 6)))
        dig(4..4, 64..64, 3..3)
        assertNull(path(Spot(0, 64, 6)))
        dig(4..4, 65..65, 3..3)
        assertNotNull(path(Spot(0, 64, 6)))
    }

    @Test
    fun `une barriere se contourne mais ne se franchit pas`() {
        room()
        dig(-4..4, 64..66, 3..3)
        world.put(FakeBlock.FENCE, -4..4, 64..64, 3..3)
        assertNull(path(Spot(0, 64, 6)))
        dig(4..4, 64..64, 3..3)
        assertNotNull(path(Spot(0, 64, 6)))
    }

    @Test
    fun `monte une dalle sans sauter`() {
        room()
        dig(-4..4, 64..66, 3..3)
        world.put(FakeBlock.SLAB, -4..4, 64..64, 3..8)
        assertEquals(listOf(Position(0.5, 64.5, 6.5)), path(Spot(0, 64, 6)))
    }

    @Test
    fun `monte un bloc en sautant, et en redescend`() {
        room()
        dig(-4..4, 64..66, 3..3)
        world.put(FakeBlock.STONE, -4..4, 64..64, 3..8)
        val path = path(Spot(0, 65, 6))!!
        assertTrue(path.last().near(0.5, 65.0, 6.5)) { "$path" }
        // Il s'arrête juste devant la marche : c'est de là qu'il saute
        assertTrue(path.any { it.near(0.5, 64.0, 2.5) }) { "$path" }
        assertNotNull(path(Spot(0, 64, 0), from = Position(0.5, 65.0, 6.5)))

        // Un plafond juste au-dessus de la tête empêche de sauter
        world.put(FakeBlock.STONE, -4..4, 66..66, -2..2)
        assertNull(path(Spot(0, 65, 6)))
    }

    @Test
    fun `n'escalade pas deux blocs`() {
        room()
        dig(-4..4, 66..66, 3..3)
        world.put(FakeBlock.STONE, -4..4, 64..65, 4..8)
        assertNull(path(Spot(0, 66, 6)))
    }

    @Test
    fun `ne marche ni dans la lave ni sur une case deja refusee`() {
        world.put(FakeBlock.LAVA, -3..3, 63..63, 3..3)
        world.put(FakeBlock.LAVA, -3..3, 64..64, 3..3)
        assertTrue(path(Spot(0, 64, 6))!!.size > 1)
        assertTrue(path(Spot(6, 64, 0), blocked = setOf(Spot(3, 64, 0)))!!.size > 1)
    }

    @Test
    fun `longe un fosse sans passer au-dessus`() {
        world.dig(1..9, 60..63, -3..0)
        // Le joueur a le droit de dépasser un peu, tant que son milieu reste au-dessus du sol
        fun isAboveGround(x: Double, z: Double) = z > 0.89 || x < 1.11 || x > 9.89
        for (z in 1..3) {
            val path = path(Spot(12, 64, z))!!
            (listOf(start) + path).zipWithNext { from, to ->
                for (step in 0..200) {
                    val x = from.x + (to.x - from.x) * step / 200
                    assertTrue(isAboveGround(x, from.z + (to.z - from.z) * step / 200)) { "$x sur $path" }
                }
            }
        }
    }

    @Test
    fun `s'ecarte de la lave, sauf s'il n'y a pas d'autre chemin`() {
        world.put(FakeBlock.LAVA, 2..4, 64..64, 1..1)
        val path = path(Spot(6, 64, 0))!!
        assertTrue(path.any { it.z < 0 }) { "$path" }

        // Entre un mur et la lave, il reste au milieu, de case en case
        for (z in listOf(-1, 2)) world.put(FakeBlock.STONE, -30..30, 64..65, z..z)
        val narrow = waypoints(Spot(6, 64, 0))!!
        assertTrue(narrow.all { it.place.z == 0.5 } && narrow.size >= 5) { "$narrow" }
        assertEquals((1..5).toList(), narrow.filter { it.isRisky }.map { it.place.spot.x })
    }

    @Test
    fun `a cote de la lave, monte une marche mais n'en descend pas`() {
        room()
        dig(-4..4, 64..66, 3..3)
        world.put(FakeBlock.STONE, -4..4, 64..64, 3..8)
        assertNotNull(path(Spot(0, 64, 0), from = Position(0.5, 65.0, 6.5)))
        // Des flaques tout le long de la marche, sauf au milieu
        for (x in listOf(-4..-1, 1..4)) world.put(FakeBlock.LAVA, x, 64..64, 2..2)
        assertNotNull(path(Spot(0, 65, 6)))
        assertNull(path(Spot(0, 64, 0), from = Position(0.5, 65.0, 6.5)))
    }

    @Test
    fun `contourne les pots, sauf s'il n'y a pas d'autre chemin`() {
        world.put(FakeBlock.POT, Spot(0, 64, 3))
        assertTrue(path(Spot(0, 64, 6))!!.size > 1)

        room()
        dig(0..0, 64..66, 3..3)
        world.put(FakeBlock.POT, Spot(0, 64, 3))
        assertNull(path(Spot(0, 64, 6)))
        assertNotNull(path(Spot(0, 64, 6), overPots = true))
    }
}
