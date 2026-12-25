package fr.nix.agribot.core.plant

/** Les plantes avec les prix corrigés par le joueur. */
class PlantBook(prices: Map<String, PlantPrice> = emptyMap()) {
    val plants: List<Plant> = Plants.all.map { plant ->
        prices[plant.id]?.let { plant.copy(cost = it.cost, revenue = it.revenue) } ?: plant
    }

    private val byId = plants.associateBy { it.id }

    fun find(id: String): Plant? = byId[id]

    /** De la plus rentable à la moins rentable, par heure de pousse */
    fun byProfitPerHour(boost: Float): List<Plant> = plants.sortedByDescending { it.profitPerHour(boost) }
}
