package fr.nix.agribot.core.bot

import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.Walk
import fr.nix.agribot.core.walk.Body
import fr.nix.agribot.core.walk.PathFinder
import fr.nix.agribot.core.walk.Waypoint
import fr.nix.agribot.core.walk.aimPoints
import fr.nix.agribot.core.walk.potCenter
import kotlin.math.abs

/** Va à pied d'une station à l'autre, avec les mêmes touches que le joueur. */
class Walker(private val controls: Controls) {
    private val game get() = controls.game

    /** Endroit où se trouvait le joueur au tick précédent, null s'il est à l'arrêt */
    private var before: Position? = null

    /**
     * Se place à portée d'un pot et le regarde. Ne bouge pas s'il y est déjà : dans un petit U, tourner la tête suffit souvent.
     * @return false si aucun chemin n'y mène
     */
    suspend fun reach(pot: Spot): Boolean {
        if (game.terrain.potAt(pot) == null) return false
        controls.waitForPlayer()
        land()
        // Cases d'où le pot s'est révélé caché, et cases où quelque chose a arrêté le joueur
        val useless = mutableSetOf<Spot>()
        val blocked = mutableSetOf<Spot>()
        var goal: Spot? = null
        repeat(MAX_WALKS) {
            controls.waitUntilStill()
            val here = game.position ?: return false
            val isInReach = isInReach(here, pot, REACH)
            if (isInReach && controls.aimAt(pot)) return true
            // Le pot semblait visible du milieu de la case, mais pas de l'endroit exact où le joueur s'est arrêté
            if (isInReach || here.spot == goal) useless.add(here.spot)
            val path = findPath(here, pot, useless, blocked) ?: return false
            follow(path)?.let(blocked::add)
            goal = path.last().place.spot
        }
        return false
    }

    /** Redescend en douceur si le joueur vole, accroupi comme il le ferait : lâché d'en haut, il se blesserait */
    private suspend fun land() {
        if (!game.isFlying) return
        try {
            game.sneak(true)
            repeat(MAX_LANDING_TICKS) { if (game.isFlying) controls.nextStep() }
        } finally {
            game.sneak(false)
        }
    }

    private suspend fun findPath(from: Position, pot: Spot, useless: Set<Spot>, blocked: Set<Spot>): List<Waypoint>? {
        val target = pot.potCenter
        suspend fun find(overPots: Boolean) = PathFinder(game.terrain, overPots, blocked, rest = controls::nextTick).find(
            start = from,
            distance = { (it.flatDistanceTo(target) - COMFORTABLE_REACH).coerceAtLeast(0.0) },
            isArrival = { it.spot !in useless && isInReach(it, pot, COMFORTABLE_REACH) },
        )
        return find(overPots = false) ?: find(overPots = true)
    }

    /** D'ici, le pot est assez près et bien visible, debout pour l'ouvrir comme accroupi pour semer */
    private fun isInReach(feet: Position, pot: Spot, reach: Double): Boolean = listOf(Body.EYES, Body.CROUCHED_EYES).all { height ->
        val eyes = feet.up(height)
        eyes.distanceTo(pot.potCenter) <= reach && pot.aimPoints.any { game.terrain.firstBlock(eyes, it) == pot }
    }

    /** Suit un chemin. @return la case où quelque chose arrête le joueur, ou null s'il est arrivé */
    private suspend fun follow(path: List<Waypoint>): Spot? {
        try {
            for ((point, next) in path.zip(path.drop(1) + null)) {
                val isNextRisky = next?.isRisky == true
                val isThere = walkTo(point.place, mustStop = next == null || isNextRisky, carefully = point.isRisky) &&
                    (!isNextRisky || center(point.place))
                if (!isThere) return game.position?.let { nextSpot(it, point.place) }
            }
            return null
        } finally {
            releaseKeys()
        }
    }

    /** Repart de l'arrêt et du milieu de la case, pour passer à bonne distance de ce qui blesse */
    private suspend fun center(point: Position): Boolean {
        releaseKeys()
        controls.waitUntilStill()
        return walkTo(point, mustStop = true, carefully = true)
    }

    private fun releaseKeys() {
        game.walk(null)
        game.jump(false)
        game.sneak(false)
        before = null
    }

    /**
     * @param carefully Accroupi, à petits pas : le joueur s'arrête presque net, et ne tombe pas d'un bord
     * @return false si le joueur n'avance plus
     */
    private suspend fun walkTo(point: Position, mustStop: Boolean, carefully: Boolean): Boolean {
        var closest = Double.MAX_VALUE
        var patience = STUCK_TICKS
        while (true) {
            val here = game.position ?: return false
            val last = before ?: here
            val distance = here.flatDistanceTo(point)
            // Il glisse encore un peu après avoir lâché la touche : la lâcher un peu avant
            val isClose = distance <= if (mustStop) maxOf(PRECISION, here.flatDistanceTo(last) * GLIDE) else CORNER
            val isFallingOnIt = here.y < last.y && here.y > point.y
            if (isClose && (isFallingOnIt || abs(here.y - point.y) < Body.STEP)) return true
            if (distance < closest - PROGRESS) {
                closest = distance
                patience = STUCK_TICKS
            } else if (--patience == 0) return false

            if (distance > PRECISION) game.lookAt(Position(point.x, game.eyes?.y ?: here.y, point.z))
            game.sneak(carefully)
            val isReady = game.isSneaking || !carefully
            game.walk(if (isReady && !(isClose && mustStop)) Walk.FORWARD else null)
            // En l'air, il continuerait à glisser de côté : après un virage, attendre un peu avant de sauter
            game.jump(isReady && point.y > here.y + Body.STEP && drift(here, point) < MAX_DRIFT)
            before = here
            controls.nextStep()
        }
    }

    /** Distance parcourue de côté pendant le dernier tick, par rapport à la direction d'un point */
    private fun drift(here: Position, point: Position): Double {
        val before = before ?: return 0.0
        val distance = here.flatDistanceTo(point)
        if (distance < PRECISION) return 0.0
        return abs((here.x - before.x) * (point.z - here.z) - (here.z - before.z) * (point.x - here.x)) / distance
    }

    /** Case suivante en direction d'un point */
    private fun nextSpot(from: Position, to: Position): Spot {
        val distance = from.flatDistanceTo(to)
        if (distance < PRECISION) return to.spot
        return (1..3).map { step ->
            val part = step * 0.5 / distance
            Position(from.x + (to.x - from.x) * part, from.y, from.z + (to.z - from.z) * part).spot
        }.first { it != from.spot }
    }

    private companion object {
        /** Un joueur atteint un bloc à 4,5 blocs de ses yeux */
        const val REACH = 4.2

        /** Quand il faut marcher de toute façon, s'approcher un peu plus */
        const val COMFORTABLE_REACH = 3.5
        const val MAX_WALKS = 6

        /** Un joueur descend de 7 blocs par seconde */
        const val MAX_LANDING_TICKS = 2 * TICKS_PER_SECOND

        const val STUCK_TICKS = TICKS_PER_SECOND
        const val PROGRESS = 0.01
        const val PRECISION = 0.1

        /** Distance à laquelle tourner vers le point suivant */
        const val CORNER = 0.35

        /** Distance parcourue après avoir lâché la touche, en nombre de pas : 1,2 sur un sol ordinaire, plus la moitié du pas en cours */
        const val GLIDE = 1.7
        const val MAX_DRIFT = 0.04
    }
}
