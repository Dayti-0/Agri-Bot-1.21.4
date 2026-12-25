package fr.nix.agribot.core

import java.text.Normalizer

/** Comparaisons de textes sans tenir compte des accents, des majuscules ni de la forme des apostrophes. */
object TextMatch {
    private val DIACRITICS = "\\p{InCombiningDiacriticalMarks}+".toRegex()
    private val APOSTROPHES = "[’‘`´]".toRegex()

    fun normalize(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return DIACRITICS.replace(APOSTROPHES.replace(decomposed, "'"), "").lowercase()
    }

    /**
     * Cherche une expression entière dans un texte : « téléporté » n'est pas trouvé dans « téléporter ».
     * Une expression vide n'est jamais trouvée.
     */
    fun containsPhrase(text: String, phrase: String): Boolean = containsNormalized(normalize(text), normalize(phrase))

    /** Comme [containsPhrase], avec des textes déjà passés par [normalize] */
    fun containsNormalized(text: String, phrase: String): Boolean {
        if (phrase.isBlank()) return false
        var index = text.indexOf(phrase)
        while (index >= 0) {
            val end = index + phrase.length
            val startsWord = !phrase.first().isLetterOrDigit() || index == 0 || !text[index - 1].isLetterOrDigit()
            val endsWord = !phrase.last().isLetterOrDigit() || end == text.length || !text[end].isLetterOrDigit()
            if (startsWord && endsWord) return true
            index = text.indexOf(phrase, index + 1)
        }
        return false
    }
}
