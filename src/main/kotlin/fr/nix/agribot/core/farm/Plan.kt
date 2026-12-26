package fr.nix.agribot.core.farm

import fr.nix.agribot.core.Msg

/** Travail à faire pendant un passage sur le serveur. */
enum class Work {
    /** Récolter, replanter, et arroser si besoin */
    HARVEST,

    /** Arroser seulement, entre deux récoltes */
    WATER,
}

/** Pourquoi le bot attend. */
enum class WaitReason {
    /** Démarrage programmé par le joueur */
    SCHEDULED,

    /** Les plantes poussent */
    GROWTH,

    /** L'eau tient encore */
    WATER,

    /** Redémarrage quotidien du serveur */
    RESTART,

    /** Un event a déplacé le joueur */
    EVENT,

    /** Les plantes n'étaient pas prêtes */
    NOT_READY,

    /** Déconnexion inattendue */
    DISCONNECTED,

    /** Erreur : nouvel essai plus tard */
    ERROR,
}

/**
 * Prochain départ prévu.
 *
 * @param at Heure du départ, en millisecondes
 * @param work Travail à faire si aucun passage n'est en cours
 * @param detail Précision pour le joueur, par exemple l'erreur rencontrée
 */
data class Plan(val at: Long, val work: Work, val reason: WaitReason, val detail: Msg? = null)
