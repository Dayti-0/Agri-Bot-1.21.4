package fr.nix.agribot.core.farm

import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.ChestRole
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.at
import fr.nix.agribot.core.game.Container
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.walk.CHEST_WALK
import fr.nix.agribot.core.walk.chestCenter
import fr.nix.agribot.core.walk.potCenter

/**
 * Coffre que le joueur vient d'ouvrir, pour qu'il dise au bot à quoi il sert.
 * @param lastHome Dernier home où le joueur est allé
 * @param save Enregistre la nouvelle liste des coffres
 */
class ChestPicker(
    private val game: Game,
    private val settings: () -> Settings,
    private val lastHome: () -> HomePlace?,
    private val save: (List<Chest>) -> Unit,
) {
    private var clicked: Spot? = null
    private var ticksSinceClick = 0
    private var wasOpen = false

    /** Coffre dont l'écran est ouvert, null si le joueur n'en a ouvert aucun */
    var opened: Container? = null
        private set

    private val known: Chest? get() = opened?.let { settings().chests.at(it) }

    /** Clic droit du joueur sur un bloc */
    fun onUse(block: Spot) {
        clicked = block
        ticksSinceClick = 0
    }

    /** À appeler à chaque tick quand le joueur est sur le serveur et que le bot n'agit pas */
    fun tick() {
        ticksSinceClick++
        val isOpen = game.menu?.isChest == true
        if (!isOpen) opened = null
        // Un menu ouvert sans clic récent ne vient pas d'un coffre : une commande, par exemple
        else if (!wasOpen) opened = clicked?.takeIf { ticksSinceClick <= MENU_TICKS }?.let(game.terrain::containerAt)
        wasOpen = isOpen
    }

    fun reset() {
        clicked = null
        opened = null
        wasOpen = false
    }

    fun has(role: ChestRole): Boolean = known?.has(role) == true

    /** Home d'où le bot ira à ce coffre à pied, null si aucun n'est assez près */
    val home: String?
        get() {
            val chest = opened ?: return null
            known?.takeIf { it.isUsed }?.let { return it.home }
            val places = settings().stations.flatMap { station -> station.pots.map { HomePlace(station.name, it.spot.potCenter) } } + listOfNotNull(lastHome())
            fun distance(place: HomePlace) = chest.spots.minOf { it.chestCenter.distanceTo(place.position) }
            return places.minByOrNull(::distance)?.takeIf { distance(it) <= CHEST_WALK }?.name ?: known?.home
        }

    /** Donne un rôle au coffre ouvert, ou le lui retire. Sans aucun rôle, il reste dans la liste : le bot n'y touchera plus. */
    fun toggle(role: ChestRole) {
        val spot = opened?.spot ?: return
        val home = home ?: return
        val known = known
        val chest = (known ?: Chest(home, spot)).copy(home = home).let { it.with(role, !it.has(role)) }
        val chests = settings().chests
        save(if (known == null) chests + chest else chests.map { if (it == known) chest else it })
    }

    private companion object {
        /** Attente du menu après le clic */
        const val MENU_TICKS = 60
    }
}
