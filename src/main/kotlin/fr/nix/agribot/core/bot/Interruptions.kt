package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg

/** Événement extérieur qui coupe le travail en cours. */
sealed class Interruption : RuntimeException(null, null, false, false) {
    /** @param reason Texte de l'écran de déconnexion, vide s'il est inconnu */
    class Disconnected(val reason: String) : Interruption()

    /** Le joueur n'est plus sur le serveur de jeu : renvoyé au hub, le plus souvent */
    class SentAway : Interruption()

    /** Un event a téléporté le joueur. @param announcement Message du serveur, s'il y en a un */
    class Event(val announcement: String) : Interruption()

    /** Le joueur a demandé une pause */
    class PauseRequested : Interruption()
}

/** La visite d'une station a échoué. */
class StationFailure(val text: Msg) : RuntimeException(text.toString(), null, false, false)

/**
 * Le bot ne peut pas continuer.
 * @param fatal Réessayer ne servirait à rien : le joueur doit intervenir
 */
class BotFailure(val text: Msg, val fatal: Boolean = false) : RuntimeException(text.toString(), null, false, false)

/** Seul le joueur peut débloquer la situation. */
class PlayerNeeded(val text: Msg) : RuntimeException(text.toString(), null, false, false)
