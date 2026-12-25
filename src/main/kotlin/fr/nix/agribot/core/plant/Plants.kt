package fr.nix.agribot.core.plant

import java.time.Duration
import kotlin.math.ceil

/**
 * Une plante des stations de croissance.
 *
 * @param id Nom enregistré dans la configuration et les statistiques, sans accent. Ne pas le changer.
 * @param name Nom affiché
 * @param seed Objet Minecraft utilisé comme graine, sans « minecraft: »
 * @param stemMinutes Pousse de la tige
 * @param fruitMinutes Pousse de chaque fruit, 0 si la plante n'a pas de fruit à part
 * @param cost Prix de la graine d'une station
 * @param revenue Revenu de la récolte d'une station
 */
data class Plant(
    val id: String,
    val name: String,
    val seed: String,
    val stemMinutes: Int,
    val fruitMinutes: Int,
    val fruits: Int,
    val cost: Double,
    val revenue: Double,
) {
    val profit: Double get() = revenue - cost

    /**
     * Durée de pousse en minutes, arrondie à la minute supérieure.
     * Avec plusieurs fruits, le boost n'accélère que la tige ; sinon il accélère tout.
     */
    fun growthMinutes(boost: Float): Int {
        val speed = 1 + maxOf(0f, boost) / 100
        val total = if (fruits > 1) stemMinutes / speed + fruits * fruitMinutes else (stemMinutes + fruitMinutes) / speed
        return ceil(total).toInt()
    }

    fun growth(boost: Float): Duration = Duration.ofMinutes(growthMinutes(boost).toLong())

    /** Profit d'une station par heure de pousse */
    fun profitPerHour(boost: Float): Double = profit * 60.0 / growthMinutes(boost)
}

/** Prix corrigés par le joueur, quand ceux du serveur ont changé. */
data class PlantPrice(val cost: Double = 0.0, val revenue: Double = 0.0)

/** Toutes les plantes connues. */
object Plants {
    const val DEFAULT_ID = "Brocoli"

    val all: List<Plant> = listOf(
        Plant("Ail", "Ail", "pumpkin_seeds", 120, 0, 1, 225.0, 675.0),
        Plant("Ame gelee", "Âme gelée", "snowball", 80, 180, 5, 6300.0, 16020.0),
        Plant("Brocoli", "Brocoli", "wheat_seeds", 120, 80, 3, 1292.5, 12600.0),
        Plant("Chou", "Chou", "wheat_seeds", 240, 160, 3, 1462.5, 7452.0),
        Plant("Coeur du vide", "Coeur du vide", "chorus_fruit", 960, 0, 1, 7200.0, 11088.0),
        Plant("Concombre", "Concombre", "wheat_seeds", 80, 0, 1, 135.0, 315.0),
        Plant("Courgette", "Courgette", "wheat_seeds", 1200, 0, 1, 2300.0, 4800.0),
        Plant("Fleur du brasier", "Fleur du brasier", "beetroot_seeds", 40, 0, 1, 90.0, 337.5),
        Plant("Glycine glacee", "Glycine glacée", "blue_dye", 20, 0, 1, 45.0, 157.5),
        Plant("Graine de l'enfer", "Graine de l'enfer", "wither_rose", 190, 0, 1, 270.0, 1485.0),
        Plant("Iris Pyrobrase", "Iris Pyrobrase", "blaze_powder", 1440, 0, 1, 3200.0, 7760.0),
        Plant("Laitue", "Laitue", "wheat_seeds", 10, 0, 1, 45.0, 90.0),
        Plant("Lune Akari", "Lune Akari", "sunflower", 40, 45, 1, 607.5, 1012.5),
        Plant("Nenuphar", "Nénuphar", "lily_of_the_valley", 300, 120, 3, 2300.0, 6152.16),
        Plant("Oignons", "Oignons", "pumpkin_seeds", 40, 0, 1, 135.0, 315.0),
        Plant("Orchidee Abyssale", "Orchidée Abyssale", "pumpkin_seeds", 360, 100, 3, 7200.0, 12141.0),
        Plant("Piment de cayenne", "Piment de Cayenne", "melon_seeds", 240, 0, 1, 450.0, 1152.0),
        Plant("Plume de lave", "Plume de lave", "blaze_powder", 120, 240, 4, 2800.0, 12839.68),
        Plant("Pois", "Pois", "wheat_seeds", 480, 80, 3, 1575.0, 3242.88),
        Plant("Poivron", "Poivron", "pumpkin_seeds", 120, 120, 4, 1912.5, 3894.0),
        Plant("Pommes des tenebres", "Pommes des ténèbres", "green_dye", 360, 180, 4, 3375.0, 17280.0),
        Plant("Tomates", "Tomates", "pumpkin_seeds", 60, 20, 2, 235.8, 607.2),
        Plant("Venus attrape-mouche", "Vénus attrape-mouche", "wheat_seeds", 300, 60, 1, 1350.0, 3672.0),
        Plant("Vixen", "Vixen", "wheat_seeds", 60, 0, 1, 112.5, 414.0),
        Plant("Wazabi", "Wazabi", "melon_seeds", 600, 0, 1, 1125.0, 2835.0),
        // Prix repris de l'ancienne version : le coût dépasse le revenu, à vérifier sur le serveur
        Plant("Zucchini", "Zucchini", "wheat_seeds", 320, 0, 1, 900.0, 112.5),
    )

    private val byId = all.associateBy { it.id }

    val default: Plant = byId.getValue(DEFAULT_ID)

    fun find(id: String): Plant? = byId[id]
}
