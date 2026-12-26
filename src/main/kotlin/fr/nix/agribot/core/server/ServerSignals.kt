package fr.nix.agribot.core.server

import fr.nix.agribot.core.TextMatch
import fr.nix.agribot.core.config.ServerTexts

/**
 * Traduit les messages du serveur en informations utiles au bot.
 * Seuls les messages écrits par le serveur doivent arriver ici : un joueur qui écrit « téléportation »
 * dans le chat ne doit rien déclencher.
 */
class ServerSignals(private val texts: () -> ServerTexts) {
    /** La station visée est pleine d'eau */
    var stationFull = false

    /** Le serveur a confirmé une téléportation */
    var teleported = false

    /** Nom du dernier home atteint, sans accents ni majuscules, si le serveur l'a écrit */
    var homeReached: String? = null

    /** Un event a déplacé le joueur */
    var forcedTeleport = false

    /** Un event a peut-être déplacé le joueur : à confirmer avec sa position */
    var maybeForcedTeleport = false

    private val recent = ArrayDeque<String>()

    /** Derniers messages du serveur, pour expliquer une erreur */
    val recentMessages: List<String> get() = recent.toList()

    fun onServerMessage(message: String) {
        if (message.isBlank()) return
        if (recent.size == RECENT_MESSAGES) recent.removeFirst()
        recent.addLast(message.trim())

        val texts = texts()
        val text = TextMatch.normalize(message)
        fun contains(phrase: String) = TextMatch.containsNormalized(text, TextMatch.normalize(phrase))

        if (contains(texts.stationFull)) stationFull = true
        if (contains(texts.ownTeleport)) {
            teleported = true
            homeReached = text.substringAfter(TextMatch.normalize(texts.ownTeleport)).trim(' ', '.', '!', '"', '\'')
            return
        }
        if (contains(texts.teleported)) teleported = true
        if (texts.teleportRequest.any(::contains)) return
        when {
            texts.forcedTeleport.any(::contains) -> forcedTeleport = true
            texts.maybeForcedTeleport.any(::contains) -> maybeForcedTeleport = true
        }
    }

    fun clearRecentMessages() = recent.clear()

    fun reset() {
        stationFull = false
        teleported = false
        homeReached = null
        forcedTeleport = false
        maybeForcedTeleport = false
        recent.clear()
    }

    private companion object {
        const val RECENT_MESSAGES = 5
    }
}
