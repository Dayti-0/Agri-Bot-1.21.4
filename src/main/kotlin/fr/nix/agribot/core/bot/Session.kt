package fr.nix.agribot.core.bot

import fr.nix.agribot.core.farm.Work
import java.time.Instant

/** Passage à la ferme en cours. Il survit à une déconnexion : le bot reprend à la station où il en était. */
class Session(val work: Work, stations: List<String>, val startedAt: Instant) {
    /** Stations qui restent à visiter */
    val queue = ArrayDeque(stations)

    val total = stations.size
    val done: Int get() = total - queue.size

    val skipped = mutableListOf<String>()
    var harvested = 0
        private set
    var planted = 0
        private set
    var watered = 0
        private set
    var profit = 0.0
        private set

    // Stations de suite dont la plante n'était pas prête
    private val notReady = mutableListOf<String>()

    /** Compte ce qui a été fait, même si la visite n'est pas allée au bout */
    fun count(visit: Visit) {
        if (visit.harvested != null) harvested++
        if (visit.planted != null) planted++
        if (visit.watered) watered++
        profit += (visit.harvested?.revenue ?: 0.0) - (visit.planted?.cost ?: 0.0)
    }

    fun finished(station: String, visit: Visit) {
        queue.remove(station)
        if (visit.notReady) notReady.add(station) else notReady.clear()
    }

    fun skip(station: String) {
        queue.remove(station)
        skipped.add(station)
    }

    /** Les premières stations étaient prêtes mais plus les suivantes : le reste ne l'est sans doute pas non plus */
    val cameTooEarly: Boolean get() = harvested > 0 && notReady.size >= NOT_READY_IN_A_ROW

    /** Remet dans la file les stations qui n'étaient pas prêtes, pour y revenir plus tard */
    fun postpone() {
        queue.addAll(0, notReady)
        notReady.clear()
    }

    private companion object {
        const val NOT_READY_IN_A_ROW = 3
    }
}
