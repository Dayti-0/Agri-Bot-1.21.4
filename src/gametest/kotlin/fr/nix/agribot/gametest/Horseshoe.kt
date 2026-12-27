package fr.nix.agribot.gametest

import net.minecraft.block.Blocks
import net.minecraft.util.math.BlockPos

/**
 * Sept stations en U autour d'un seul home, avec de quoi gêner un marcheur : une clôture au milieu, un canal,
 * de la lave et un feu de camp sur le chemin le plus court, et une terrasse où l'on ne monte qu'au ras de la lave.
 * Deux autres pots de fleurs ne sont pas des stations.
 */
class Horseshoe(private val farm: FarmServer) {
    /** Dans l'ordre du U, en partant du home */
    val pots: List<BlockPos> = listOf(at(0, 0), at(0, 4), at(0, 8), at(4, 11), at(9, 8, up = 1), at(9, 4, up = 1), at(9, 0, up = 1))

    /** Noms que le mod doit leur donner */
    val names: List<String> = pots.indices.map { "$HOME ${it + 1}" }

    /** Pot décoré d'une fleur */
    val poppy: BlockPos = at(-3, 4)

    /** Pot enfermé sous du verre */
    private val caged = at(4, -6)

    fun build() {
        // Rien qui brûle : la lave y mettrait le feu
        for (z in -1..6) farm.put(Blocks.NETHER_BRICK_FENCE, at(4, z))
        for (x in 1..3) farm.put(Blocks.WATER, at(x, 6, up = -1))
        // La terrasse est entourée d'un mur, ouvert seulement en (7, 9)
        for (x in 5..10) for (z in -1..9) {
            farm.put(Blocks.STONE_BRICKS, at(x, z))
            if (x == 5 || x == 10 || z == -1 || z == 9 && x != 7) farm.put(Blocks.STONE_BRICKS, at(x, z, up = 1), at(x, z, up = 2))
        }
        farm.put(Blocks.STONE_BRICKS, at(8, 10), at(8, 10, up = 1))
        farm.put(Blocks.LAVA, at(8, 9), at(2, 8, up = -1))
        farm.put(Blocks.CAMPFIRE, at(7, 2, up = 1))
        farm.put(Blocks.POTTED_POPPY, poppy)
        farm.put(Blocks.FLOWER_POT, caged)
        farm.put(Blocks.GLASS, caged.north(), caged.south(), caged.east(), caged.west(), caged.up())

        pots.forEachIndexed { index, pot -> farm.addStation(names[index], pot) }
        farm.addHome(HOME, at(2, 2), pots.first())
        farm.addHome(USELESS_HOME, at(7, 4, up = 1), pots[5])
    }

    private fun at(x: Int, z: Int, up: Int = 0) = BlockPos(60 + x, FarmServer.GROUND + up, z)

    companion object {
        const val HOME = "ferme"

        /** Il mène devant l'une des stations, comme du temps où chacune avait le sien */
        const val USELESS_HOME = "ferme_est"
    }
}
