package fr.nix.agribot.util

import java.text.Normalizer

/**
 * Fonctions de texte partagees.
 */
object TextUtils {
    // Pattern pre-compile pour supprimer les accents (Normalizer + regex)
    private val DIACRITICS_PATTERN = "\\p{InCombiningDiacriticalMarks}+".toRegex()

    /**
     * Normalise un texte pour les comparaisons (minuscules, sans accents).
     * NFD decompose les caracteres accentues en base + diacritique, puis on retire les diacritiques.
     */
    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return DIACRITICS_PATTERN.replace(decomposed, "").lowercase()
    }
}
