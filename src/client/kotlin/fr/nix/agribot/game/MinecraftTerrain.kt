package fr.nix.agribot.game

import fr.nix.agribot.core.game.Box
import fr.nix.agribot.core.game.Container
import fr.nix.agribot.core.game.FlowerPot
import fr.nix.agribot.core.game.Obstacle
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.Terrain
import net.minecraft.block.AbstractFireBlock
import net.minecraft.block.BarrelBlock
import net.minecraft.block.BlockState
import net.minecraft.block.Blocks
import net.minecraft.block.CampfireBlock
import net.minecraft.block.ChestBlock
import net.minecraft.block.EnderChestBlock
import net.minecraft.block.FlowerPotBlock
import net.minecraft.block.enums.ChestType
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
            fun add(kind: Obstacle.Kind, minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double) {
                obstacles.add(Obstacle(Box(pos.x + minX, pos.y + minY, pos.z + minZ, pos.x + maxX, pos.y + maxY, pos.z + maxZ), kind))
            }
            // Un dixième de plus : marcher sur du magma brûle aussi
            if (isHarmful(state)) add(Obstacle.Kind.HARMFUL, 0.0, 0.0, 0.0, 1.0, 1.1, 1.0)
            val fluid = state.fluidState
            if (fluid.isIn(FluidTags.WATER)) {
                val depth = fluid.getHeight(world, pos) - WADING_DEPTH
                if (depth > 0) add(Obstacle.Kind.WATER, 0.0, 0.0, 0.0, 1.0, depth, 1.0)
            }
            val shape = state.getCollisionShape(world, pos)
            if (shape.isEmpty) continue
            val kind = if (state.block is FlowerPotBlock) Obstacle.Kind.POT else Obstacle.Kind.SOLID
            for (box in shape.boundingBoxes) add(kind, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)
        }
        return obstacles
    }

    private fun isHarmful(state: BlockState): Boolean =
        state.block in HARMFUL || state.block is AbstractFireBlock || state.block is CampfireBlock || state.fluidState.isIn(FluidTags.LAVA)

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

    private fun Spot.toBlockPos() = BlockPos(x, y, z)

    override fun potAt(spot: Spot): FlowerPot? = client.world?.let { potAt(it, spot.toBlockPos()) }

    override fun potsIn(zone: Box): List<FlowerPot> {
        val world = client.world ?: return emptyList()
        return blocks(zone).mapNotNull { potAt(world, it) }
    }

    private fun potAt(world: ClientWorld, pos: BlockPos): FlowerPot? {
        val pot = world.getBlockState(pos).block as? FlowerPotBlock ?: return null
        return FlowerPot(pos.toSpot(), plant = pot.content.asItem().takeIf { pot.content != Blocks.AIR }?.shortName)
    }

    override fun containerAt(spot: Spot): Container? = client.world?.let { containerAt(it, spot.toBlockPos()) }

    override fun containersIn(zone: Box): List<Container> {
        val world = client.world ?: return emptyList()
        return blocks(zone).mapNotNull { containerAt(world, it) }.distinctBy { it.spot }
    }

    /** Coffre, coffre piégé, coffre de l'Ender ou tonneau : les blocs qui ouvrent un menu que le bot sait utiliser */
    private fun containerAt(world: ClientWorld, pos: BlockPos): Container? {
        val state = world.getBlockState(pos)
        if (state.block !is ChestBlock && state.block !is BarrelBlock && state.block !is EnderChestBlock) return null
        val isDouble = state.block is ChestBlock && state.get(ChestBlock.CHEST_TYPE) != ChestType.SINGLE
        val otherHalf = if (isDouble) pos.offset(ChestBlock.getFacing(state)).toSpot() else null
        val spots = listOfNotNull(pos.toSpot(), otherHalf).sortedWith(compareBy(Spot::x, Spot::z))
        return Container(spots, isDrained = spots.any { world.getBlockState(it.toBlockPos().down()).isOf(Blocks.HOPPER) })
    }

    private companion object {
        /** Un joueur traverse une flaque, mais flotte dans plus d'eau */
        const val WADING_DEPTH = 0.5

        /** Ils blessent, ralentissent ou emmènent ailleurs */
        val HARMFUL = setOf(
            Blocks.MAGMA_BLOCK, Blocks.CACTUS, Blocks.SWEET_BERRY_BUSH, Blocks.WITHER_ROSE, Blocks.POWDER_SNOW, Blocks.COBWEB,
            Blocks.NETHER_PORTAL, Blocks.END_PORTAL, Blocks.END_GATEWAY,
        )
    }
}

fun BlockPos.toSpot() = Spot(x, y, z)
