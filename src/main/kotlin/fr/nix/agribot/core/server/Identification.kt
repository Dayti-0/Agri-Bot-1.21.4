package fr.nix.agribot.core.server

import fr.nix.agribot.core.TextMatch
import fr.nix.agribot.core.game.Game
import java.time.Clock

/**
 * Dit si le joueur doit encore s'identifier, pour que son mot de passe ne parte que lorsqu'il sert.
 *
 * Un réseau de serveurs identifie le joueur une seule fois, à son arrivée, puis le fait passer d'un serveur à l'autre.
 */
class Identification(private val game: Game, private val clock: Clock) {
    // Arrivées, voir Game.arrivals, pendant lesquelles un /login est parti ou a été demandé
    private var sentDuring = NEVER
    private var askedDuring = NEVER
    private var askedAt = 0L

    /** Un serveur répète sa demande tant qu'il attend : ne plus croire une demande ancienne */
    private val isAsked: Boolean get() = askedDuring == game.arrivals && clock.millis() - askedAt < REQUEST_MS

    /** Sur le premier serveur, et sans rien savoir du joueur, mieux vaut un /login de trop que pas du tout */
    val isNeeded: Boolean get() = isAsked || !game.isTransferred && sentDuring != game.arrivals

    /** Message écrit par le serveur. Quelle que soit sa langue, une demande cite la commande à taper. */
    fun onServerMessage(message: String) {
        if (REQUEST !in TextMatch.normalize(message)) return
        askedDuring = game.arrivals
        askedAt = clock.millis()
    }

    /** Commande envoyée par le joueur ou par le bot, sans le « / » */
    fun onCommand(command: String) {
        if (command.trim().substringBefore(' ').lowercase() !in COMMANDS) return
        sentDuring = game.arrivals
        askedDuring = NEVER
    }

    private companion object {
        const val NEVER = -1
        const val REQUEST = "/login"
        const val REQUEST_MS = 15_000L

        /** S'inscrire identifie aussi le joueur */
        val COMMANDS = setOf("login", "l", "log", "register", "reg")
    }
}
