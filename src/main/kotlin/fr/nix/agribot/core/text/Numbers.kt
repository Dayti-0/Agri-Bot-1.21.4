package fr.nix.agribot.core.text

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/** Nombres écrits à la française, sans dépendre de la langue de l'ordinateur. */
object Numbers {
    /** 1234567 -> "1 234 567" ; 1234.5 -> "1 234,5" */
    fun format(value: Double, decimals: Int = 1): String {
        val rounded = BigDecimal(value).setScale(decimals, RoundingMode.HALF_UP).stripTrailingZeros()
        val text = rounded.abs().toPlainString()
        val whole = text.substringBefore('.').reversed().chunked(3).joinToString(" ").reversed()
        val fraction = text.substringAfter('.', "")
        return (if (rounded.signum() < 0) "-" else "") + whole + (if (fraction.isEmpty()) "" else ",$fraction")
    }

    fun format(value: Int): String = format(value.toDouble(), 0)

    /** Montant court pour les petits espaces : 12400 -> "12,4 k", 3250000 -> "3,25 M" */
    fun short(value: Double): String = when {
        abs(value) >= 999_950 -> "${format(value / 1_000_000, 2)} M"
        abs(value) >= 9_999.5 -> "${format(value / 1_000, 1)} k"
        else -> format(value, 0)
    }

    /** Lit un montant tapé au clavier : "1 234,5" ou "1234.5". Null si ce n'est pas un nombre positif. */
    fun parse(text: String): Double? =
        text.filterNot { it.isWhitespace() }.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
}
