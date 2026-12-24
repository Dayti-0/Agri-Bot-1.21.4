package fr.nix.agribot.bot

/**
 * Regles d'attente entre deux tentatives.
 * Ne depend pas de Minecraft pour pouvoir etre teste seul.
 */
object RetryPolicy {
    /**
     * Delai avant la prochaine tentative de connexion (backoff exponentiel).
     * 5s, 10s, 20s, 40s, 80s, 160s, puis 5 min.
     *
     * @param retryCount Nombre de tentatives deja faites
     * @return Delai en ticks
     */
    fun connectionDelayTicks(retryCount: Int): Int {
        val exponent = retryCount.coerceIn(0, 10)
        val delay = BotConstants.INITIAL_RETRY_DELAY_TICKS * (1 shl exponent)
        return minOf(delay, BotConstants.MAX_RETRY_DELAY_TICKS)
    }

    /**
     * Delai avant de se reconnecter apres une erreur de farming.
     * Le delai double a chaque erreur de suite, sans depasser 10 minutes:
     * une panne qui dure ne provoque pas une reconnexion toutes les 30 secondes.
     *
     * @param baseSeconds Delai configure (connectionRetryDelaySeconds)
     * @param consecutiveErrors Nombre d'erreurs de suite, 1 pour la premiere
     * @return Delai en secondes
     */
    fun errorDelaySeconds(baseSeconds: Int, consecutiveErrors: Int): Int {
        val exponent = (consecutiveErrors - 1).coerceIn(0, 10)
        val delay = baseSeconds.toLong() * (1L shl exponent)
        val limit = maxOf(baseSeconds, BotConstants.MAX_ERROR_RETRY_DELAY_SECONDS)
        return minOf(delay, limit.toLong()).toInt()
    }
}

/**
 * Compte les echecs de suite sur une meme station.
 */
class StationFailureTracker(private val maxFailures: Int = BotConstants.MAX_STATION_FAILURES) {
    private var stationIndex = -1
    private var failures = 0

    /**
     * Enregistre un echec sur une station.
     * @return true si la station doit etre sautee (trop d'echecs de suite)
     */
    fun recordFailure(index: Int): Boolean {
        if (index != stationIndex) {
            stationIndex = index
            failures = 0
        }
        failures++
        return failures >= maxFailures
    }

    fun reset() {
        stationIndex = -1
        failures = 0
    }
}
