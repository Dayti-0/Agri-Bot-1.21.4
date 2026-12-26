package fr.nix.agribot.core.farm

import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.plant.Plant
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Étape d'une station, d'après ce que le mod a vu. */
enum class Stage {
    /** Le mod ne l'a pas encore visitée */
    UNKNOWN,

    /** Récoltée mais pas replantée */
    EMPTY,
    GROWING,
    READY,

    /** Abandonnée après plusieurs échecs, à la dernière visite */
    FAILED,
}

/**
 * Prévision affichée pour une station.
 *
 * @param growth Avancement de la pousse, de 0 à 1
 * @param water Eau restante, de 0 à 1, ou null si elle n'a jamais été arrosée
 */
data class StationStatus(
    val name: String,
    val stage: Stage,
    val plant: Plant?,
    val growth: Float,
    val water: Float?,
    val readyAt: Instant?,
    val dryAt: Instant?,
) {
    /** La plante a besoin d'eau et n'en a plus */
    val isDry: Boolean get() = stage == Stage.GROWING && water == 0f

    companion object {
        fun of(name: String, record: StationRecord, settings: Settings, now: Instant, zone: ZoneId): StationStatus {
            val ready = record.readyAt(settings, zone)
            val dry = record.dryAt(settings)
            val stage = when {
                record.failedAt > 0 -> Stage.FAILED
                ready == null -> if (record.harvestedAt > 0) Stage.EMPTY else Stage.UNKNOWN
                ready <= now -> Stage.READY
                else -> Stage.GROWING
            }
            return StationStatus(
                name = name,
                stage = stage,
                plant = if (record.isPlanted) record.plant(settings) else null,
                growth = if (ready == null) 0f else fraction(Instant.ofEpochMilli(record.plantedAt), ready, now),
                water = dry?.let { 1 - fraction(Instant.ofEpochMilli(record.wateredAt), it, now) },
                readyAt = ready,
                dryAt = dry,
            )
        }

        private fun fraction(start: Instant, end: Instant, now: Instant): Float {
            val total = Duration.between(start, end).toMillis()
            return if (total <= 0) 1f else (Duration.between(start, now).toMillis().toFloat() / total).coerceIn(0f, 1f)
        }
    }
}
