package fr.nix.agribot.core.simulation

import fr.nix.agribot.core.game.Box
import fr.nix.agribot.core.game.Container
import fr.nix.agribot.core.game.FlowerPot
import fr.nix.agribot.core.game.Obstacle
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.Terrain
import fr.nix.agribot.core.game.Walk
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Bloc posé par un test : une boîte au milieu de son emplacement.
 * @param reach Hauteur qui arrête le joueur. Une barrière l'arrête plus haut qu'elle n'en a l'air.
 */
enum class FakeBlock(val kind: Obstacle.Kind, val width: Double, val height: Double, val reach: Double = height) {
    STONE(Obstacle.Kind.SOLID, 1.0, 1.0),
    SLAB(Obstacle.Kind.SOLID, 1.0, 0.5),
    FENCE(Obstacle.Kind.SOLID, 0.25, 1.0, reach = 1.5),
    POT(Obstacle.Kind.POT, 0.375, 0.375),
    CHEST(Obstacle.Kind.SOLID, 0.875, 0.875),
    HOPPER(Obstacle.Kind.SOLID, 1.0, 1.0),
    LAVA(Obstacle.Kind.HARMFUL, 1.0, 0.9);

    fun box(spot: Spot, top: Double = height): Box {
        val margin = (1 - width) / 2
        return Box(spot.x + margin, spot.y.toDouble(), spot.z + margin, spot.x + 1 - margin, spot.y + top, spot.z + 1 - margin)
    }
}

/** Monde simulé : un sol plat à l'infini, et ce que le test pose dessus. */
class FakeWorld : Terrain {
    private val blocks = HashMap<Spot, FakeBlock>()
    private val plants = HashMap<Spot, String>()
    private val holes = HashSet<Spot>()
    private val chests = HashMap<Spot, List<Spot>>()

    fun put(block: FakeBlock, vararg spots: Spot) = spots.forEach { blocks[it] = block }

    fun put(block: FakeBlock, x: IntRange, y: IntRange, z: IntRange) {
        for (a in x) for (b in y) for (c in z) put(block, Spot(a, b, c))
    }

    /** Creuse le sol */
    fun dig(x: IntRange, y: IntRange, z: IntRange) {
        for (a in x) for (b in y) for (c in z) holes.add(Spot(a, b, c))
    }

    /** Met une plante en pot, ou l'en retire avec null */
    fun fillPot(spot: Spot, plant: String?) {
        put(FakeBlock.POT, spot)
        if (plant == null) plants.remove(spot) else plants[spot] = plant
    }

    /** Entoure un bloc d'un mur, à deux blocs de lui */
    fun wallIn(spot: Spot) {
        for (x in -2..2) for (z in -2..2) if (x == -2 || x == 2 || z == -2 || z == 2) put(FakeBlock.STONE, spot.x + x..spot.x + x, spot.y..spot.y + 2, spot.z + z..spot.z + z)
    }

    /** Un coffre, ou un grand coffre de deux blocs */
    fun putChest(vararg spots: Spot) {
        put(FakeBlock.CHEST, *spots)
        spots.forEach { chests[it] = spots.toList() }
    }

    fun remove(spot: Spot) {
        blocks.remove(spot)
        plants.remove(spot)
        chests.remove(spot)
    }

    override fun obstacles(zone: Box): List<Obstacle> = buildList {
        // Un bloc plus bas : une barrière dépasse de son emplacement
        for (y in cells(zone.minY - 1, zone.maxY)) for (x in cells(zone.minX, zone.maxX)) for (z in cells(zone.minZ, zone.maxZ)) {
            val spot = Spot(x, y, z)
            if (y < GROUND && spot !in holes) add(Obstacle(FakeBlock.STONE.box(spot), Obstacle.Kind.SOLID))
            blocks[spot]?.let { add(Obstacle(it.box(spot, it.reach), it.kind)) }
        }
    }

    private fun cells(from: Double, to: Double) = floor(from).toInt()..floor(to).toInt()

    override fun firstBlock(from: Position, to: Position): Spot? {
        val hits = blocks.mapNotNull { (spot, block) -> entry(block.box(spot), from, to)?.let { it to spot } }.toMutableList()
        ground(from, to)?.let(hits::add)
        return hits.minByOrNull { it.first }?.second
    }

    /** Premier bloc du sol touché, avec la part du trajet déjà faite. Un regard peut plonger dans un trou. */
    private fun ground(from: Position, to: Position): Pair<Double, Spot>? {
        if (to.y >= GROUND) return null
        val steps = (from.distanceTo(to) * 50).toInt()
        return (0..steps).asSequence().map { it.toDouble() / steps }.map { part ->
            part to Spot(floor(from.x + (to.x - from.x) * part).toInt(), floor(from.y + (to.y - from.y) * part).toInt(), floor(from.z + (to.z - from.z) * part).toInt())
        }.firstOrNull { (_, spot) -> spot.y < GROUND && spot !in holes }
    }

    /** Part du trajet avant d'entrer dans la boîte, null s'il ne la touche pas */
    private fun entry(box: Box, from: Position, to: Position): Double? {
        var start = 0.0
        var end = 1.0
        fun cross(origin: Double, target: Double, min: Double, max: Double): Boolean {
            val length = target - origin
            if (abs(length) < 1e-9) return origin in min..max
            val (first, last) = listOf((min - origin) / length, (max - origin) / length).sorted()
            start = maxOf(start, first)
            end = minOf(end, last)
            return start <= end
        }
        val touches = cross(from.x, to.x, box.minX, box.maxX) && cross(from.y, to.y, box.minY, box.maxY) && cross(from.z, to.z, box.minZ, box.maxZ)
        return if (touches) start else null
    }

    override fun potAt(spot: Spot): FlowerPot? = if (blocks[spot] == FakeBlock.POT) FlowerPot(spot, plants[spot]) else null

    override fun potsIn(zone: Box): List<FlowerPot> = spotsIn(zone).mapNotNull(::potAt)

    override fun containerAt(spot: Spot): Container? =
        chests[spot]?.let { spots -> Container(spots, isDrained = spots.any { blocks[it.copy(y = it.y - 1)] == FakeBlock.HOPPER }) }

    override fun containersIn(zone: Box): List<Container> = spotsIn(zone).mapNotNull(::containerAt).distinctBy { it.spot }

    private fun spotsIn(zone: Box) = blocks.keys
        .filter { it.x + 0.5 in zone.minX..zone.maxX && it.y + 0.0 in zone.minY..zone.maxY && it.z + 0.5 in zone.minZ..zone.maxZ }

    companion object {
        /** Hauteur du sol */
        const val GROUND = 64
    }
}

/** Corps du joueur : il marche, glisse, saute et tombe comme dans le jeu, avec la même taille et les mêmes vitesses. */
class FakeBody(private val world: FakeWorld) {
    var position = Position(0.0, FakeWorld.GROUND.toDouble(), 0.0)
        private set
    private var speedX = 0.0
    private var speedY = 0.0
    private var speedZ = 0.0
    private var isOnGround = false
    private var ticksBeforeJump = 0
    var isFlying = false

    /** 1 en marchant. Un effet de vitesse l'augmente, mais seulement au sol. */
    var speed = 1.0

    private var fall = 0.0

    /** Plus haute chute. Au-delà de trois blocs, le joueur se blesse. */
    var highestFall = 0.0
        private set

    /** Ticks passés dans un bloc dangereux */
    var burns = 0
        private set

    fun put(position: Position) {
        this.position = position
        speedX = 0.0
        speedY = 0.0
        speedZ = 0.0
        isOnGround = false
    }

    /** Avance d'un tick. ([aheadX], [aheadZ]) est la direction du regard, de longueur 1. */
    fun tick(aheadX: Double, aheadZ: Double, walk: Walk?, jump: Boolean, sneak: Boolean) {
        ticksBeforeJump = if (jump) maxOf(0, ticksBeforeJump - 1) else 0
        if (jump && isOnGround && !isFlying && ticksBeforeJump == 0) {
            speedY = 0.42
            ticksBeforeJump = 10
        }
        val direction = if (walk == null) 0.0 else if (walk == Walk.FORWARD) 1.0 else -1.0
        val pace = if (sneak && !isFlying) 0.3 else 1.0
        val push = 0.98 * direction * pace * if (isFlying) 0.05 else if (isOnGround) 0.1 * speed else 0.02
        val friction = if (isOnGround) 0.546 else 0.91
        speedX += aheadX * push
        speedZ += aheadZ * push
        // En vol, ces touches font monter et descendre
        if (isFlying) speedY += (if (jump) 0.15 else 0.0) - if (sneak) 0.15 else 0.0
        val before = position.y
        move()
        if (isOnGround) isFlying = false
        fall = if (isOnGround || isFlying) 0.0 else fall + maxOf(0.0, before - position.y)
        highestFall = maxOf(highestFall, fall)
        speedX *= friction
        speedZ *= friction
        speedY = if (isFlying) speedY * 0.6 else (speedY - 0.08) * 0.98
        if (world.obstacles(box(position)).any { it.kind == Obstacle.Kind.HARMFUL && it.box.overlaps(box(position)) }) burns++
    }

    private fun move() {
        val start = position
        val vertical = advance(start, 0.0, speedY, 0.0)
        val isBlockedDown = speedY < 0 && vertical.y - start.y > speedY + TINY
        var end = advanceFlat(vertical)
        fun distance(to: Position) = hypot(to.x - start.x, to.z - start.z)
        if ((isOnGround || isBlockedDown) && distance(end) < hypot(speedX, speedZ) - TINY) {
            // Une marche : le jeu soulève le joueur, l'avance, puis le repose. Un saut n'aide pas à en monter une plus haute.
            val foot = if (isBlockedDown) vertical else start
            val stepped = advance(advanceFlat(advance(foot, 0.0, STEP, 0.0)), 0.0, -STEP, 0.0)
            if (distance(stepped) > distance(end) + TINY) end = stepped
        }
        if (abs(end.x - start.x - speedX) > TINY) speedX = 0.0
        if (abs(end.z - start.z - speedZ) > TINY) speedZ = 0.0
        if (abs(vertical.y - start.y - speedY) > TINY) speedY = 0.0
        isOnGround = isBlockedDown
        position = end
    }

    private fun advanceFlat(from: Position) = advance(advance(from, speedX, 0.0, 0.0), 0.0, 0.0, speedZ)

    /** Avance jusqu'au premier obstacle */
    private fun advance(from: Position, x: Double, y: Double, z: Double): Position {
        fun at(part: Double) = Position(from.x + x * part, from.y + y * part, from.z + z * part)
        if (isFree(at(1.0))) return at(1.0)
        var free = 0.0
        var blocked = 1.0
        repeat(30) {
            val middle = (free + blocked) / 2
            if (isFree(at(middle))) free = middle else blocked = middle
        }
        return at(free)
    }

    private fun isFree(place: Position): Boolean {
        val box = box(place)
        return world.obstacles(box).none { it.kind != Obstacle.Kind.HARMFUL && it.box.overlaps(box) }
    }

    private fun box(place: Position) = Box(place.x - 0.3, place.y, place.z - 0.3, place.x + 0.3, place.y + 1.8, place.z + 0.3)

    private companion object {
        const val STEP = 0.6
        const val TINY = 1e-5
    }
}
