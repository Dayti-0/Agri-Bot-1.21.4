package fr.nix.agribot.core.farm

import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.time.growthEnd
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * Ce que le mod sait d'une station. Les heures sont en millisecondes, 0 quand l'événement n'a jamais été vu.
 *
 * @param plant Plante semée la dernière fois
 * @param sowingAt Graine envoyée à une station qui semblait vide, sans réponse du serveur à cause d'une coupure. 0 dès qu'elle est connue.
 * @param notReadyAt Dernière visite où la plante n'était pas prête alors qu'elle aurait dû l'être
 * @param failedAt Dernière visite abandonnée ; effacé par la visite réussie suivante
 */
data class StationRecord(
    val plant: String? = null,
    val sowingAt: Long = 0,
    val plantedAt: Long = 0,
    val harvestedAt: Long = 0,
    val wateredAt: Long = 0,
    val notReadyAt: Long = 0,
    val failedAt: Long = 0,
) {
    /** Une plante pousse, à la connaissance du mod */
    val isPlanted: Boolean get() = plantedAt > 0 && plantedAt >= harvestedAt

    /** Plante qui pousse dans la station, ou celle des réglages si elle est inconnue */
    fun plant(settings: Settings): Plant = plant?.let(settings.plantBook::find) ?: settings.plant

    /** Heure de fin de pousse, ou null si le mod ne sait pas ce qui pousse */
    fun readyAt(settings: Settings, zone: ZoneId): Instant? {
        if (!isPlanted) return null
        val grown = growthEnd(Instant.ofEpochMilli(plantedAt), plant(settings).growth(settings.crop.boost), settings.restartWindow, zone)
        if (notReadyAt <= plantedAt) return grown
        // La prévision était fausse : revenir voir un peu plus tard, puis de moins en moins souvent
        val seen = Instant.ofEpochMilli(notReadyAt)
        val pause = Duration.ofMinutes(settings.schedule.notReadyPauseMinutes.toLong())
        return maxOf(grown, seen + maxOf(pause, Duration.between(grown, seen)))
    }

    /** Heure à laquelle l'eau sera épuisée, ou null si la station n'a jamais été arrosée */
    fun dryAt(settings: Settings): Instant? {
        if (wateredAt == 0L) return null
        return Instant.ofEpochMilli(wateredAt) + Duration.ofMinutes(settings.crop.waterMinutes.toLong())
    }
}
