package fr.nix.agribot.core.farm

import fr.nix.agribot.core.TextMatch
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.plant.countSeeds
import fr.nix.agribot.core.server.ServerAddress
import fr.nix.agribot.core.server.ServerSignals
import fr.nix.agribot.core.stats.StatsBook

/** Un home, et l'endroit où il mène. */
data class HomePlace(val name: String, val position: Position)

/**
 * Observe ce que le joueur fait lui-même à la ferme quand le bot n'agit pas : récolte, plantation, arrosage.
 *
 * Il tient ainsi à jour la mémoire de la ferme et les statistiques. Le bot sait donc ce qu'il lui reste à faire,
 * et quand revenir.
 */
class FarmWatcher(
    private val game: Game,
    private val settings: () -> Settings,
    private val signals: ServerSignals,
    private val ledger: FarmLedger,
    private val stats: StatsBook,
    private val journal: Journal,
) {
    /** Home demandé avec /home, avant que la téléportation soit confirmée */
    private var requested: String? = null

    /** Home que le joueur vient d'atteindre : sa position peut changer un peu après */
    private var landing: String? = null
    private var ticksSinceLanding = 0
    private var arrival: Position? = null
    private var seeds = -1
    private var ticksSinceSneaking = Int.MAX_VALUE
    private var sawMelon = false

    /** Station où se trouve le joueur, si elle est connue */
    var station: String? = null
        private set

    /** Dernier home où le joueur est allé, avec ou sans station */
    var lastHome: HomePlace? = null
        private set

    /** Commande envoyée par le joueur, sans le « / » */
    fun onCommand(command: String) {
        val words = command.trim().split(' ', limit = 2)
        if (words[0].lowercase() !in HOME_COMMANDS || words.size < 2) return
        requested = words[1].trim()
        signals.teleported = false
        leave()
    }

    /** Clic droit du joueur sur un bloc : autour d'un même home, c'est ainsi que se reconnaît la station */
    fun onUse(block: Spot) {
        val stops = settings().stops
        val clicked = stops.find { it.pot == block }?.name
        val isElsewhere = game.terrain.potAt(block) != null && stops.any { it.name == station && it.pot != null }
        if (clicked != station && (clicked != null || isElsewhere)) arriveAt(clicked)
    }

    /** À appeler à chaque tick quand le bot n'agit pas */
    fun tick() {
        if (game.link != Link.ONLINE || !ServerAddress.same(game.serverAddress, settings().server.address)) return reset()

        followHomes()
        val station = station ?: return
        val position = game.position
        if (position == null || arrival?.let { position.distanceTo(it) > STATION_RADIUS } == true) return leave()

        watchHarvest(station)
        watchPlanting(station)
        watchWater(station)
    }

    /** Reconnaît une arrivée à un home, au nom écrit par le serveur ou à la commande du joueur */
    private fun followHomes() {
        val reached = signals.homeReached
        if (reached != null || requested != null && signals.teleported) {
            signals.homeReached = null
            landing = nameOf(reached)
            ticksSinceLanding = 0
            arriveAt(settings().activeStations.find { it == landing })
        }
        val home = landing ?: return
        if (++ticksSinceLanding < LANDING_TICKS) return
        landing = null
        lastHome = game.position?.let { HomePlace(home, it) }
    }

    /** Un home tel qu'il est écrit dans la liste des stations, sinon comme le joueur l'a tapé, sinon comme le serveur l'annonce */
    private fun nameOf(reached: String?): String? {
        fun listed(name: String?) = name?.let { settings().stations.find { TextMatch.normalize(it.name) == TextMatch.normalize(name) } }?.name
        return listed(reached) ?: listed(requested) ?: requested ?: reached
    }

    private fun arriveAt(name: String?) {
        leave()
        requested = null
        signals.teleported = false
        signals.stationFull = false
        station = name
        arrival = game.position
    }

    fun reset() {
        requested = null
        leave()
    }

    private fun leave() {
        station = null
        arrival = null
        seeds = -1
        sawMelon = false
        ticksSinceSneaking = Int.MAX_VALUE
    }

    private fun watchHarvest(station: String) {
        val menu = game.menu?.takeIf { it.isChest }
        val melon = menu?.chest?.slotOf(Items.MELON) != null
        // Le melon disparaît du menu resté ouvert : le joueur vient de cliquer dessus
        if (sawMelon && !melon && menu != null && menu.cursor == null) {
            sawMelon = false
            recordHarvest(station)
        } else if (melon || menu == null) {
            sawMelon = melon
        }
    }

    private fun recordHarvest(station: String) {
        stats.harvested(ledger.station(station).plant(settings()))
        ledger.harvested(station)
        journal.info("agribot.log.seen_harvest", station)
    }

    /** Semer demande de s'accroupir et consomme une graine */
    private fun watchPlanting(station: String) {
        // Dans un menu, des graines peuvent changer de place sans être semées
        if (game.menu != null) {
            seeds = -1
            return
        }
        if (game.isSneaking) ticksSinceSneaking = 0 else if (ticksSinceSneaking < Int.MAX_VALUE) ticksSinceSneaking++
        val plant = settings().plant
        val count = game.inventory.countSeeds(plant)
        if (seeds >= 0 && count == seeds - 1 && ticksSinceSneaking < SNEAK_MEMORY_TICKS) {
            // Une station occupée refuse la graine : elle a donc été récoltée juste avant
            if (ledger.station(station).isPlanted) recordHarvest(station)
            stats.planted(plant)
            ledger.planted(station, plant.id)
            journal.info("agribot.log.seen_planting", station, plant.name)
        }
        seeds = count
    }

    private fun watchWater(station: String) {
        if (!signals.stationFull) return
        signals.stationFull = false
        ledger.watered(station)
        journal.info("agribot.log.seen_water", station)
    }

    private companion object {
        val HOME_COMMANDS = setOf("home", "homes", "ehome", "ehomes")
        const val STATION_RADIUS = 8.0
        const val LANDING_TICKS = 20

        /** La graine disparaît quand le serveur répond : le joueur a pu se relever entre-temps */
        const val SNEAK_MEMORY_TICKS = 40
    }
}
