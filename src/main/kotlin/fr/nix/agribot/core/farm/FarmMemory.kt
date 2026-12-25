package fr.nix.agribot.core.farm

/**
 * Mémoire de la ferme, gardée d'un lancement du jeu à l'autre.
 *
 * @param stations État connu de chaque station, par nom de home
 * @param running Le bot travaillait à la dernière sauvegarde. Encore vrai au lancement du jeu : il a été interrompu.
 */
data class FarmMemory(
    val stations: Map<String, StationRecord> = emptyMap(),
    val running: Boolean = false,
)
