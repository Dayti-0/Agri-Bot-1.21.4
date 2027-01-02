package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.ChestsFound
import fr.nix.agribot.core.config.Depot
import fr.nix.agribot.core.config.at
import fr.nix.agribot.core.game.Box
import fr.nix.agribot.core.game.Container
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.plant.SeedLabels
import fr.nix.agribot.core.plant.isSeed
import fr.nix.agribot.core.walk.CHEST_WALK
import fr.nix.agribot.core.walk.chestCenter
import fr.nix.agribot.core.walk.shortestWalk

/**
 * Trouve les coffres posés près des stations, et devine leur rôle à ce qu'ils contiennent : des seaux ou des graines.
 * Un coffre que le joueur a déjà choisi, ou écarté, garde le rôle qu'il lui a donné.
 */
class ChestFinder(
    private val controls: Controls,
    private val visits: ChestVisits,
    private val journal: Journal,
    private val report: (Msg) -> Unit,
) {
    private val game get() = controls.game
    private val known get() = controls.settings.chests

    /** Les coffres tout près de ces endroits, et ceux des réglages un peu plus loin. Du plus proche au plus éloigné. */
    fun containersNear(places: List<Position>): List<Container> {
        fun distance(container: Container) = container.spots.minOf { distance(places, it) }
        val zone = Box(
            places.minOf { it.x } - CHEST_WALK, places.minOf { it.y } - HEIGHT, places.minOf { it.z } - CHEST_WALK,
            places.maxOf { it.x } + CHEST_WALK, places.maxOf { it.y } + HEIGHT, places.maxOf { it.z } + CHEST_WALK,
        )
        return game.terrain.containersIn(zone)
            .filter { distance(it) <= if (known.at(it) == null) NEIGHBOUR_DISTANCE else CHEST_WALK }
            .sortedBy(::distance).take(MAX_CHESTS)
    }

    private fun distance(places: List<Position>, chest: Spot) = places.minOf { it.distanceTo(chest.chestCenter) }

    /**
     * Ouvre chacun de ces coffres, et garde ceux qui servent.
     * @param home Home où se trouve le bot
     * @param places Le home et ses stations
     */
    suspend fun find(home: String, places: List<Position>): ChestsFound {
        val containers = containersNear(places)
        val contents = openEach(home, containers)
        val chests = containers.filter { it in contents }.mapNotNull { container ->
            val content = contents.getValue(container).filterNotNull()
            known.at(container)?.copy(home = home)
                ?: Chest(home, container.spot, buckets = content.any { it.isBucket }, seeds = content.any(::isUsefulSeed)).takeIf { it.isUsed }
        }
        // Aucun seau nulle part : un coffre vide les attend sans doute. Un coffre à seaux resté fermé compte aussi.
        val hasBuckets = chests.any { it.buckets } || containers.any { known.at(it)?.buckets == true }
        val empty = if (hasBuckets) null else containers.find { container ->
            contents[container]?.all { it == null } == true && known.at(container) == null && !container.isDrained
        }
        val found = chests + listOfNotNull(empty?.let { Chest(home, it.spot, buckets = true) })
        for (chest in found.filter { it.isUsed }) journal.info("agribot.log.chest_found", chest.spot, role(chest))

        val gone = known.filter { distance(places, it.spot) <= CHEST_WALK && game.terrain.containerAt(it.spot) == null }.map { it.spot }
        if (gone.isNotEmpty()) journal.warn("agribot.log.chests_gone", gone.joinToString())
        return ChestsFound(found, gone.toSet())
    }

    /** @return ce que contient chaque coffre qui s'est ouvert */
    private suspend fun openEach(home: String, containers: List<Container>): Map<Container, List<Item?>> {
        val contents = HashMap<Container, List<Item?>>()
        val closed = mutableListOf<Spot>()
        val start = game.position ?: return contents
        shortestWalk(start, containers.map { it.spot }).forEachIndexed { index, spot ->
            report(msg("agribot.task.survey_chests", home, index + 1, containers.size))
            val content = if (visits.goTo(Depot(home, spot))) look() else null
            if (content != null) contents[containers.first { it.spot == spot }] = content else closed.add(spot)
        }
        if (closed.isNotEmpty()) journal.warn("agribot.log.chests_unreachable", home, closed.joinToString())
        // Les noms que le serveur donne aux graines, pour comprendre un mauvais choix
        val labels = contents.values.flatten().filterNotNull().filter(::isUsefulSeed).mapNotNull { it.label.firstOrNull() }.distinct()
        if (labels.isNotEmpty()) journal.info("agribot.log.seeds_seen", labels.joinToString())
        return contents
    }

    /** @return ce que contient le coffre visé, ou null s'il ne s'ouvre pas */
    private suspend fun look(): List<Item?>? {
        controls.emptyHand()
        val isOpen = try {
            controls.openMenu(attempts = 2, settleMs = SETTLE_MS, patience = MENU_TICKS)
        } catch (_: StationFailure) {
            false
        }
        val content = if (isOpen) controls.chestMenu()?.chest?.toList() else null
        if (isOpen) controls.closeMenu()
        return content
    }

    /** Graine de la plante choisie, ou de n'importe quelle autre si le serveur a écrit son nom dessus */
    private fun isUsefulSeed(item: Item): Boolean = controls.settings.plant.isSeed(item) || SeedLabels.plantOf(item)?.seed == item.id

    private fun role(chest: Chest): Msg = msg(if (!chest.seeds) "agribot.chest.buckets" else if (!chest.buckets) "agribot.chest.seeds" else "agribot.chest.both")

    private companion object {
        /** Un coffre voisin d'une station ou du home lui est destiné. Plus loin, c'est peut-être le stock du joueur. */
        const val NEIGHBOUR_DISTANCE = 8.0
        const val HEIGHT = 5.0
        const val MAX_CHESTS = 16

        /** Le contenu d'un coffre arrive juste après son menu */
        const val SETTLE_MS = 500
        const val MENU_TICKS = 2 * TICKS_PER_SECOND
    }
}
