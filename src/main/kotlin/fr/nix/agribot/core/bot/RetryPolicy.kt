package fr.nix.agribot.core.bot

/** Attente entre deux tentatives : elle double à chaque échec de suite. */
object RetryPolicy {
    /** Tentatives de connexion avant de laisser le serveur tranquille un moment */
    const val CONNECTION_ATTEMPTS = 20
    const val CONNECTION_COOLDOWN_SECONDS = 15 * 60

    private const val FIRST_CONNECTION_DELAY = 5
    private const val MAX_CONNECTION_DELAY = 5 * 60
    private const val MAX_ERROR_DELAY = 10 * 60

    /**
     * Attente avant une tentative de connexion : 5 s, 5 s, 10 s, 20 s... puis 5 min au plus.
     * @param failures Échecs de suite, 0 pour la première tentative
     */
    fun connectionDelaySeconds(failures: Int): Int =
        doubled(FIRST_CONNECTION_DELAY, failures - 1, MAX_CONNECTION_DELAY)

    /**
     * Attente avant de revenir après une erreur.
     * @param base Première attente, réglée par le joueur
     * @param errors Erreurs de suite, 1 pour la première
     */
    fun errorDelaySeconds(base: Int, errors: Int): Int = doubled(base, errors - 1, maxOf(base, MAX_ERROR_DELAY))

    private fun doubled(base: Int, times: Int, limit: Int): Int =
        minOf(base.toLong() shl times.coerceIn(0, 20), limit.toLong()).toInt()
}
