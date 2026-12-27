package fr.nix.agribot.game

import fr.nix.agribot.core.game.Box
import fr.nix.agribot.core.game.FlowerPot
import fr.nix.agribot.core.game.Obstacle
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.Terrain
import net.minecraft.block.AbstractFireBlock
import net.minecraft.block.BlockState
import net.minecraft.block.Blocks
import net.minecraft.block.CampfireBlock
import net.minecraft.block.FlowerPotBlock
import net.minecraft.client.MinecraftClient
import net.minecraft.client.world.ClientWorld
import net.minecraft.registry.tag.FluidTags
import net.minecraft.util.hit.HitResult
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.Vec3d
import net.minecraft.world.RaycastContext

/** Les blocs que le jeu a chargés autour du joueur. */
class MinecraftTerrain(private val client: MinecraftClient) : Terrain {

    override fun obstacles(zone: Box): List<Obstacle> {
        val world = client.world ?: return emptyList()
        val obstacles = mutableListOf<Obstacle>()
        // Un bloc plus bas aussi : une barrière dépasse de son emplacement
        for (pos in blocks(zone.copy(minY = zone.minY - 1))) {
            val state = world.getBlockState(pos)
            if (state.isAir) continue
            val harm = harmfulHeight(world, state, pos)
            if (harm > 0) obstacles.add(Obstacle(Box(pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble(), pos.x + 1.0, pos.y + harm, pos.z + 1.0), Obstacle.Kind.HARMFUL))
            val shape = state.getCollisionShape(world, pos)
            if (shape.isEmpty) continue
            val kind = if (state.block is FlowerPotBlock) Obstacle.Kind.POT else Obstacle.Kind.SOLID
            for (box in shape.boundingBoxes) {
                obstacles.add(Obstacle(Box(pos.x + box.minX, pos.y + box.minY, pos.z + box.minZ, pos.x + box.maxX, pos.y + box.maxY, pos.z + box.maxZ), kind))
            }
        }
        return obstacles
    }

    /** Hauteur à ne pas traverser dans ce bloc, 0 s'il n'y a rien à craindre */
    private fun harmfulHeight(world: ClientWorld, state: BlockState, pos: BlockPos): Double {
        // Un dixième de plus : marcher sur du magma brûle aussi
        if (state.block in HARMFUL || state.block is AbstractFireBlock || state.block is CampfireBlock) return 1.1
        val fluid = state.fluidState
        if (fluid.isEmpty) return 0.0
        if (fluid.isIn(FluidTags.LAVA)) return 1.0
        // Un joueur traverse une flaque, mais flotte dans plus d'eau
        return maxOf(0.0, fluid.getHeight(world, pos) - WADING_DEPTH)
    }

    private fun blocks(zone: Box) = BlockPos.iterate(
        MathHelper.floor(zone.minX), MathHelper.floor(zone.minY), MathHelper.floor(zone.minZ),
        MathHelper.floor(zone.maxX), MathHelper.floor(zone.maxY), MathHelper.floor(zone.maxZ),
    )

    override fun firstBlock(from: Position, to: Position): Spot? {
        val world = client.world ?: return null
        val player = client.player ?: return null
        // Le même calcul que le viseur du jeu
        val hit = world.raycast(RaycastContext(from.toVec3d(), to.toVec3d(), RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player))
        return if (hit.type == HitResult.Type.BLOCK) hit.blockPos.toSpot() else null
    }

    private fun Position.toVec3d() = Vec3d(x, y, z)

    override fun potAt(spot: Spot): FlowerPot? = client.world?.let { potAt(it, BlockPos(spot.x, spot.y, spot.z)) }

    override fun potsIn(zone: Box): List<FlowerPot> {
        val world = client.world ?: return emptyList()
        return blocks(zone).mapNotNull { potAt(world, it) }
    }

    private fun potAt(world: ClientWorld, pos: BlockPos): FlowerPot? {
        val pot = world.getBlockState(pos).block as? FlowerPotBlock ?: return null
        return FlowerPot(pos.toSpot(), plant = pot.content.asItem().takeIf { pot.content != Blocks.AIR }?.shortName)
    }

    private companion object {
        const val WADING_DEPTH = 0.5

        /** Ils blessent, ralentissent ou emmènent ailleurs */
        val HARMFUL = setOf(
            Blocks.MAGMA_BLOCK, Blocks.CACTUS, Blocks.SWEET_BERRY_BUSH, Blocks.WITHER_ROSE, Blocks.POWDER_SNOW, Blocks.COBWEB,
            Blocks.NETHER_PORTAL, Blocks.END_PORTAL, Blocks.END_GATEWAY,
        )
    }
}

fun BlockPos.toSpot() = Spot(x, y, z)
