package fr.nix.agribot.core.stats

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/**
 * Axe vertical d'un graphique en barres : il contient toujours zéro, et ses graduations sont des nombres ronds.
 *
 * @param values Valeurs à montrer
 * @param intervals Nombre d'intervalles voulu ; le résultat peut en avoir un ou deux de plus
 */
class ChartScale(values: List<Double>, intervals: Int = 3) {
    val step: Double
    val min: Double
    val max: Double

    init {
        val lowest = minOf(0.0, values.minOrNull() ?: 0.0)
        val highest = maxOf(0.0, values.maxOrNull() ?: 0.0)
        step = roundStep((highest - lowest) / intervals)
        min = floor(lowest / step) * step
        max = maxOf(ceil(highest / step) * step, min + step)
    }

    /** Graduations, de la plus basse à la plus haute */
    val ticks: List<Double> = (0..Math.round((max - min) / step).toInt()).map { min + it * step }

    /** Hauteur d'une valeur sur l'axe, de 0 en bas à 1 en haut */
    fun position(value: Double): Double = (value - min) / (max - min)

    private companion object {
        /** Arrondit vers le haut à 1, 2 ou 5 fois une puissance de dix */
        fun roundStep(step: Double): Double {
            if (step <= 0) return 1.0
            val power = 10.0.pow(floor(log10(step)))
            return listOf(1.0, 2.0, 5.0, 10.0).first { it * power >= step * 0.999 } * power
        }
    }
}
