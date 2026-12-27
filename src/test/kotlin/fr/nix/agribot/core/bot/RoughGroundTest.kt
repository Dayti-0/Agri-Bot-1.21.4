package fr.nix.agribot.core.bot

import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.simulation.FakeBlock
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.FakeWorld
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import kotlin.math.abs
import kotlin.random.Random

/** Des fermes en U sur des terrains tirés au hasard : trous, marches, dalles, murs, barrières, lave. */
class RoughGroundTest {
    /** Terrain fait de colonnes, chacune avec sa hauteur et peut-être un bloc posé dessus */
    private class Land(random: Random) {
        private val tops = HashMap<Pair<Int, Int>, Int>()
        private val covers = HashMap<Pair<Int, Int>, FakeBlock>()
        val pots: List<Spot>

        init {
            fun patch(longest: Int, change: (Pair<Int, Int>) -> Unit) {
                val left = random.nextInt(X.first, X.last)
                val front = random.nextInt(Z.first, Z.last)
                val right = left + random.nextInt(longest)
                val back = front + random.nextInt(longest)
                for (x in left..right) for (z in front..back) change(x to z)
            }
            repeat(random.nextInt(5)) { patch(6) { tops[it] = FLAT - random.nextInt(1, 5) } }
            repeat(random.nextInt(4)) { patch(6) { tops[it] = FLAT + 1 } }
            repeat(random.nextInt(3)) { patch(3) { tops[it] = FLAT + 2 } }
            repeat(random.nextInt(4)) { patch(4) { covers[it] = FakeBlock.SLAB } }
            repeat(random.nextInt(12)) { patch(2) { covers[it] = FakeBlock.FENCE } }
            repeat(random.nextInt(8)) { patch(3) { covers[it] = FakeBlock.LAVA } }
            // Le home est sur un sol dégagé
            for (x in 201..203) for (z in -1..1) {
                tops.remove(x to z)
                covers.remove(x to z)
            }
            pots = Farm.HORSESHOE.map { Spot(it.x, top(it.x to it.z), it.z) }
            pots.forEach { covers[it.x to it.z] = FakeBlock.POT }
        }

        private fun top(place: Pair<Int, Int>) = tops[place] ?: FLAT

        fun build(world: FakeWorld) {
            for ((place, top) in tops) {
                val (x, z) = place
                world.dig(x..x, top..<FLAT, z..z)
                world.put(FakeBlock.STONE, x..x, FLAT..<top, z..z)
            }
            for ((place, cover) in covers) world.put(cover, Spot(place.first, top(place), place.second))
        }

        /** Vue du dessus : hauteur de chaque colonne par rapport au sol, et ce qui est posé dessus */
        fun draw(): String = (Z.first - 3..Z.last + 3).joinToString("\n") { z ->
            "z %3d ".format(z) + (X.first - 3..X.last + 3).joinToString("") { x -> "%3d".format(top(x to z) - FLAT) + (covers[x to z]?.name?.take(1)?.lowercase() ?: " ") }
        }

        /**
         * Pots au bord d'une case où mène un chemin facile : de case en case, par des marches d'un bloc au plus.
         * À côté de la lave, on monte une marche mais on n'en descend pas : on irait trop loin.
         */
        fun easyPots(): Set<Spot> {
            val reached = mutableSetOf(202 to 0)
            val left = ArrayDeque(reached)
            val easy = mutableSetOf<Spot>()
            while (left.isNotEmpty()) {
                val place = left.removeFirst()
                val (x, z) = place
                for (next in listOf(x + 1 to z, x - 1 to z, x to z + 1, x to z - 1)) {
                    if (next.first !in X.first - 3..X.last + 3 || next.second !in Z.first - 3..Z.last + 3) continue
                    if (abs(top(next) - top(place)) > 1) continue
                    if (covers[next] == FakeBlock.POT) easy.add(Spot(next.first, top(next), next.second))
                    if (next in covers || top(next) < top(place) && isNearLava(next)) continue
                    if (reached.add(next)) left.add(next)
                }
            }
            return easy
        }

        private fun isNearLava(place: Pair<Int, Int>) = (-1..1).any { dx ->
            (-1..1).any { dz ->
                val side = place.first + dx to place.second + dz
                covers[side] == FakeBlock.LAVA && abs(top(side) - top(place)) <= 1
            }
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `va partout ou un joueur prudent irait, sans jamais tomber`(seed: Int) {
        val random = Random(seed)
        val land = Land(random)
        val farm = Farm()
        val server = farm.server
        land.build(server.world)
        land.pots.forEach { server.addPot(it) }
        server.addPlace("ferme", Farm.HORSESHOE_HOME)
        server.give(0, Farm.seeds())
        server.give(1, FakeServer.buckets(16))
        // Avec un effet de vitesse, parfois
        server.body.speed = listOf(1.0, 1.0, 1.4, 2.0).random(random)
        farm.configure { it.copy(stations = listOf(Station("ferme", pots = land.pots.map { pot -> Pot(pot) }))) }
        farm.bot.start()
        farm.runUntil("fin du tour", maxMinutes = 600) { farm.bot.plan?.reason in setOf(WaitReason.GROWTH, WaitReason.WATER) }

        fun story() = "terrain $seed, vitesse ${server.body.speed}\n${land.draw()}\n${farm.report()}"
        val easy = land.easyPots()
        val missed = land.pots.filter { server.pots.getValue(it).plantings == 0 }
        assertEquals(emptySet<Spot>(), easy.intersect(missed.toSet()), "stations manquées, ${story()}")
        assertTrue(server.stations.all { it.plantings <= 1 }) { story() }
        assertTrue(server.body.highestFall < 2) { "chute de ${server.body.highestFall} blocs, ${story()}" }
        assertEquals(0, server.body.burns) { "brûlures, ${story()}" }
        assertTrue(server.keysHeld.isEmpty()) { story() }
    }

    companion object {
        /** Quatre fois plus de tirages que le test d'endurance : ils sont bien plus courts */
        @JvmStatic
        fun seeds(): List<Int> = (1..4 * Integer.getInteger("agribot.endurance", 10)).toList()

        private const val FLAT = FakeWorld.GROUND
        private val X = 197..211
        private val Z = -2..13
    }
}
