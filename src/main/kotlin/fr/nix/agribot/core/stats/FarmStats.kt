package fr.nix.agribot.core.stats

import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.storage.JsonStore
import java.time.Clock

/** Totaux d'une plante. Les prix sont ceux connus au moment de chaque récolte. */
data class PlantTotals(
    val harvested: Int = 0,
    val planted: Int = 0,
    val revenue: Double = 0.0,
    val cost: Double = 0.0,
) {
    val profit: Double get() = revenue - cost

    operator fun plus(other: PlantTotals) =
        PlantTotals(harvested + other.harvested, planted + other.planted, revenue + other.revenue, cost + other.cost)
}

/** Résumé d'un passage à la ferme. */
data class SessionSummary(
    val startedAt: Long = 0,
    val endedAt: Long = 0,
    val plant: String = "",
    val harvested: Int = 0,
    val planted: Int = 0,
    val watered: Int = 0,
    val skipped: Int = 0,
    val profit: Double = 0.0,
)

/**
 * @param since Début du comptage, en millisecondes
 * @param plants Totaux par plante
 * @param sessions Nombre de passages terminés
 * @param recent Derniers passages, du plus ancien au plus récent
 */
data class FarmStats(
    val since: Long = 0,
    val sessions: Int = 0,
    val plants: Map<String, PlantTotals> = emptyMap(),
    val recent: List<SessionSummary> = emptyList(),
) {
    val total: PlantTotals get() = plants.values.fold(PlantTotals(), PlantTotals::plus)
    val isEmpty: Boolean get() = sessions == 0 && plants.isEmpty()
}

/** Tient les statistiques à jour et les enregistre. */
class StatsBook(private val store: JsonStore<FarmStats>, private val clock: Clock) {
    var stats: FarmStats = store.load()
        private set

    fun harvested(plant: Plant) = add(plant, PlantTotals(harvested = 1, revenue = plant.revenue))

    fun planted(plant: Plant) = add(plant, PlantTotals(planted = 1, cost = plant.cost))

    fun sessionFinished(summary: SessionSummary) =
        update(stats.copy(sessions = stats.sessions + 1, recent = (stats.recent + summary).takeLast(MAX_RECENT)))

    fun reset() = update(FarmStats(since = clock.millis()))

    fun replace(imported: FarmStats) = update(imported)

    private fun add(plant: Plant, change: PlantTotals) {
        val totals = (stats.plants[plant.id] ?: PlantTotals()) + change
        update(stats.copy(plants = stats.plants + (plant.id to totals)))
    }

    private fun update(next: FarmStats) {
        stats = if (next.since == 0L) next.copy(since = clock.millis()) else next
        store.save(stats)
    }

    private companion object {
        const val MAX_RECENT = 60
    }
}

/** Remplace les valeurs impossibles d'un fichier modifié à la main. */
@Suppress("UNCHECKED_CAST", "UNNECESSARY_SAFE_CALL")
fun FarmStats.repaired(repairs: MutableList<String>): FarmStats {
    val validPlants = (plants as Map<String, PlantTotals?>).filterValues {
        it != null && it.harvested >= 0 && it.planted >= 0 && it.revenue.isFinite() && it.cost.isFinite()
    } as Map<String, PlantTotals>
    val validRecent = (recent as List<SessionSummary?>).filterNotNull().filter { it.plant != null && it.profit.isFinite() }
    if (validPlants.size != plants.size) repairs.add("plants: ${plants.size - validPlants.size} total(aux) invalide(s)")
    if (validRecent.size != recent.size) repairs.add("recent: ${recent.size - validRecent.size} passage(s) invalide(s)")
    return copy(sessions = sessions.coerceAtLeast(0), plants = validPlants, recent = validRecent)
}
