package fr.nix.agribot.core

/**
 * Texte à montrer au joueur : une clé des fichiers de langue et les valeurs à y placer.
 * Une valeur peut être un autre [Msg], traduit à son tour.
 */
data class Msg(val key: String, val args: List<Any> = emptyList()) {
    /** Forme brute, pour les tests et les journaux écrits sans traduction */
    override fun toString(): String = if (args.isEmpty()) key else "$key(${args.joinToString(", ")})"
}

fun msg(key: String, vararg args: Any): Msg = Msg(key, args.toList())
