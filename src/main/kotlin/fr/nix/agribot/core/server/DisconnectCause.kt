package fr.nix.agribot.core.server

import fr.nix.agribot.core.TextMatch

/** Ce que le serveur a voulu dire en fermant la connexion. */
enum class DisconnectCause {
    /** Le compte est banni ou refusé : insister ne sert à rien */
    REFUSED,

    /** Le joueur s'est connecté ailleurs : ne pas le déconnecter à son tour */
    OTHER_LOCATION,

    /** Coupure, redémarrage, serveur plein... : réessayer plus tard */
    TEMPORARY;

    companion object {
        private val REFUSED_WORDS = listOf("banni", "bannie", "banned", "ban", "whitelist", "white-listed", "liste blanche")
        private val OTHER_LOCATION_WORDS = listOf("logged in from another location", "connecte depuis un autre", "connecte a partir d'un autre", "autre emplacement")

        /** @param reason Texte affiché par le jeu sur l'écran de déconnexion */
        fun of(reason: String): DisconnectCause {
            val text = TextMatch.normalize(reason)
            return when {
                OTHER_LOCATION_WORDS.any { TextMatch.containsNormalized(text, it) } -> OTHER_LOCATION
                REFUSED_WORDS.any { TextMatch.containsNormalized(text, it) } -> REFUSED
                else -> TEMPORARY
            }
        }
    }
}
