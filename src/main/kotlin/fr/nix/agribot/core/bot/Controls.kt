package fr.nix.agribot.core.bot

import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.game.Menu
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.emptySlot
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.plant.isSeed
import fr.nix.agribot.core.server.ServerSignals
import fr.nix.agribot.core.walk.Target

const val TICKS_PER_SECOND = 20

fun msToTicks(ms: Int): Int = (ms.toLong() * TICKS_PER_SECOND / 1000).toInt()

/** Ce que le bot surveille pendant qu'il attend. */
enum class Watch {
    /** Rien : il est hors ligne ou change de serveur */
    NOTHING,

    /** La connexion, pendant l'identification */
    CONNECTION,

    /** La connexion, un renvoi au hub et les events, pendant le travail à la ferme */
    FARM,
}

/**
 * Gestes de base du bot : attendre, se téléporter, ouvrir un menu, cliquer.
 *
 * Chaque attente surveille ce qui se passe autour, selon [watch], et lève une [Interruption] s'il faut
 * tout arrêter. Les gestes n'ont donc pas à s'en occuper.
 */
class Controls(
    private val script: TickScript,
    val game: Game,
    private val currentSettings: () -> Settings,
    val signals: ServerSignals,
) {
    val settings: Settings get() = currentSettings()

    var watch = Watch.NOTHING
        set(value) {
            field = value
            isTraveling = false
            noticeArrival()
        }

    /** Le joueur veut reprendre la main */
    var pauseRequested = false

    /** Home où se trouve le bot, null dès qu'il n'en est plus sûr */
    var home: String? = null
        private set

    /** Pot de fleurs de la station, ou coffre : le bot le vise avant chaque clic. Null s'il clique droit devant lui. */
    var target: Target? = null

    /** Endroit où le bot doit se trouver, null pendant un déplacement voulu */
    private var anchor: Position? = null
    private var ticksWithCompass = 0

    // Un home peut être sur un autre serveur du réseau : en changer est normal pendant une téléportation, ou juste après son annonce
    private var isTraveling = false
    private var ticksSinceTeleport = 0

    // Dernière arrivée remarquée sur un serveur, et temps passé depuis
    private var arrivals = 0
    private var ticksHere = 0

    // Certains serveurs ne confirment pas les téléportations : ne l'exiger que si celui-ci le fait
    private var serverConfirmsTeleports = false

    suspend fun nextTick() {
        script.nextTick()
        ticksHere++
        ticksSinceTeleport++
        if (watch != Watch.NOTHING) checkSurroundings()
        noticeArrival()
    }

    private fun noticeArrival() {
        if (game.arrivals == arrivals) return
        arrivals = game.arrivals
        ticksHere = 0
    }

    private suspend fun checkSurroundings() {
        checkConnection()
        if (watch != Watch.FARM) return
        checkFarm()
        if (isTraveling || game.arrivals == arrivals) return
        // Le joueur vient de changer de serveur, et son inventaire arrive après lui : ne rien conclure de ce qui y manque.
        // Un event ou une coupure peut encore l'expliquer.
        val isLateTeleport = ticksSinceTeleport < LATE_TELEPORT_TICKS
        repeat(SENT_AWAY_TICKS) {
            script.nextTick()
            checkConnection()
            checkFarm()
        }
        if (!isLateTeleport) throw Interruption.SentAway()
        anchor = game.position
    }

    private suspend fun checkConnection() {
        var loading = 0
        while (game.link == Link.LOADING) {
            if (++loading > MAX_LOADING_TICKS) throw Interruption.Disconnected("")
            script.nextTick()
        }
        if (game.link == Link.OFFLINE) throw Interruption.Disconnected(game.disconnectReason.orEmpty())
        if (pauseRequested) throw Interruption.PauseRequested()
    }

    private fun checkFarm() {
        if (signals.forcedTeleport || signals.maybeForcedTeleport && wasMoved()) {
            throw Interruption.Event(signals.recentMessages.lastOrNull().orEmpty())
        }
        ticksWithCompass = if (hasCompass()) ticksWithCompass + 1 else 0
        if (ticksWithCompass >= COMPASS_TICKS) throw Interruption.SentAway()
    }

    /** La boussole du menu des serveurs n'existe qu'au hub */
    fun hasCompass(): Boolean = game.inventory.slotOf(Items.COMPASS, InventorySlots.HOTBAR) != null

    /**
     * L'inventaire arrive un peu après le joueur : à attendre avant de compter ses affaires.
     * À la ferme, s'assure aussi que ce n'est pas celui du hub.
     */
    suspend fun waitForInventory() {
        while (ticksHere < INVENTORY_TICKS || watch == Watch.FARM && hasCompass()) nextTick()
    }

    /** Un tick de marche : l'endroit où le bot doit se trouver avance avec lui */
    suspend fun nextStep() {
        nextTick()
        // Un bond n'est pas un pas : le serveur vient de déplacer le joueur
        if (!wasMoved()) anchor = game.position
    }

    suspend fun wait(ticks: Int) = repeat(ticks) { nextTick() }

    suspend fun waitMs(ms: Int) = wait(msToTicks(ms))

    /** @return false si la condition n'est toujours pas remplie après [ticks] ticks */
    suspend inline fun waitUntil(ticks: Int, condition: () -> Boolean): Boolean {
        repeat(ticks) {
            if (condition()) return true
            nextTick()
        }
        return condition()
    }

    /** Laisse le joueur finir d'écrire dans le chat ou d'utiliser le panneau du mod, sans l'attendre indéfiniment */
    suspend fun waitForPlayer() {
        waitUntil(MAX_PLAYER_TICKS) { !game.isPlayerBusy }
    }

    /** Attend que le joueur s'arrête : il glisse un peu après avoir marché, et peut tomber en arrivant à un home */
    suspend fun waitUntilStill() {
        var last: Position? = null
        var ticks = 0
        waitUntil(MAX_SLIDE_TICKS) {
            val before = last
            val position = game.position
            last = position
            ticks = if (before != null && position != null && position.distanceTo(before) < STILL_DISTANCE) ticks + 1 else 0
            // Au premier tick d'une chute, le joueur n'a pas encore bougé
            ticks == 2
        }
    }

    /**
     * Va à un home.
     * @param firstStation Laisser plus de temps au serveur, juste après la connexion
     * @param mustConfirm Ne pas croire le joueur arrivé si rien ne le montre
     * @return false si le joueur n'a pas bougé et que le serveur n'a rien confirmé
     */
    suspend fun teleport(home: String, firstStation: Boolean = false, mustConfirm: Boolean = false): Boolean {
        waitForPlayer()
        val from = game.position
        forgetPosition()
        isTraveling = true
        signals.teleported = false
        signals.clearRecentMessages()
        game.command("home $home")
        val timings = settings.timings
        waitMs(timings.afterTeleportMs)

        fun moved(limit: Double) = from != null && (game.position?.distanceTo(from) ?: 0.0) > limit
        val confirmed = waitUntil(timings.teleportTimeoutSeconds * TICKS_PER_SECOND) {
            signals.teleported || moved(TELEPORT_DISTANCE)
        }
        if (signals.teleported) serverConfirmsTeleports = true
        // L'annonce concernait cette téléportation, pas un event
        if (confirmed) signals.maybeForcedTeleport = false

        waitMs(when {
            firstStation -> timings.firstStationExtraMs
            moved(FAR_DISTANCE) -> timings.farTeleportExtraMs
            else -> SETTLE_MS
        })
        // Le home était peut-être sur un autre serveur
        waitForInventory()
        anchor = game.position
        isTraveling = false
        ticksSinceTeleport = 0
        val isThere = confirmed || !serverConfirmsTeleports && !mustConfirm
        if (isThere) this.home = home
        return isThere
    }

    /** Pourquoi [teleport] n'a pas marché, avec la réponse du serveur s'il en a donné une */
    fun teleportFailure(home: String): StationFailure {
        val answer = signals.recentMessages.lastOrNull()
        return StationFailure(if (answer == null) msg("agribot.error.teleport", home) else msg("agribot.error.teleport_refused", home, answer))
    }

    /** Le joueur n'est plus là où le bot l'a laissé */
    fun wasMoved(): Boolean {
        val expected = anchor ?: return false
        val position = game.position ?: return false
        return position.distanceTo(expected) > MOVED_DISTANCE
    }

    /** Oublie où le bot devait se trouver, avant une action qui le déplace */
    fun forgetPosition() {
        anchor = null
        ticksWithCompass = 0
        forgetHome()
    }

    /** Oblige à repasser par le home avant la prochaine station */
    fun forgetHome() {
        home = null
        target = null
    }

    /** Pot de fleurs que le joueur a devant lui, null s'il regarde autre chose */
    fun potInFront(): Spot? = game.aimedBlock?.takeIf { game.terrain.potAt(it) != null }

    /** Regarde un pot de fleurs ou un coffre. @return false s'il est trop loin ou caché */
    suspend fun aimAt(target: Target): Boolean {
        if (game.aimedBlock in target.spots) return true
        for (point in target.aimPoints) {
            val eyes = game.eyes ?: return false
            if (eyes.distanceTo(point) > REACH || game.terrain.firstBlock(eyes, point) !in target.spots) continue
            game.lookAt(point)
            if (waitUntil(AIM_TICKS) { game.aimedBlock in target.spots }) return true
        }
        return false
    }

    /** Clic droit sur la station ou le coffre, ou sur ce que le joueur a devant lui s'il n'y a pas de pot */
    suspend fun useItem() {
        // Le pot est petit, et les yeux descendent quand le joueur s'accroupit : viser à nouveau avant chaque clic
        val target = target ?: potInFront()?.let(Target::pot).also { target = it }
        // Ne rien verser ni semer à côté
        if (target != null && !aimAt(target)) throw StationFailure(msg("agribot.error.pot_hidden"))
        game.useItem()
    }

    /**
     * Ouvre le menu du bloc visé et attend qu'il soit chargé.
     * @param settleMs Temps laissé au menu pour se charger
     * @param patience Ticks d'attente après chaque clic
     * @return false si le menu ne s'ouvre pas ou se referme à chaque fois
     */
    suspend fun openMenu(attempts: Int, settleMs: Int = settings.timings.menuSettleMs, patience: Int = MENU_TICKS): Boolean {
        repeat(attempts) {
            waitForPlayer()
            if (game.menu?.isChest == false) closeMenu(CLOSE_MS)
            if (chestMenu() == null) useItem()
            if (waitUntil(patience) { chestMenu() != null }) {
                waitMs(settleMs)
                if (chestMenu() != null) return true
                wait(10)
            } else {
                wait(20)
            }
        }
        return false
    }

    fun chestMenu(): Menu? = game.menu?.takeIf { it.isChest }

    suspend fun click(slot: Int, click: Click, ticks: Int = CLICK_TICKS) {
        game.click(slot, click)
        wait(ticks)
    }

    suspend fun closeMenu(pauseMs: Int = CLOSE_MS) {
        game.closeMenu()
        waitMs(pauseMs)
    }

    suspend fun bringToHotbar(id: String): Boolean = bringToHotbar { it.id == id }

    /** Prend dans la barre d'objets un objet resté dans l'inventaire. @return false si ce n'est pas possible */
    suspend fun bringToHotbar(wanted: (Item) -> Boolean): Boolean {
        repeat(3) {
            val inventory = game.inventory
            if (inventory.slotOf(InventorySlots.HOTBAR, wanted) != null) return true
            val source = inventory.slotOf(InventorySlots.MAIN, wanted) ?: return false
            val target = freeHotbarSlot() ?: return false
            game.swapWithHotbar(source, target)
            waitUntil(TICKS_PER_SECOND) { game.inventory.getOrNull(target)?.let(wanted) == true }
            // Laisser au serveur le temps de refuser l'échange
            wait(CLICK_TICKS)
        }
        return game.inventory.slotOf(InventorySlots.HOTBAR, wanted) != null
    }

    /** Case vide, sinon une case dont le bot n'a pas besoin. En partant de la droite, comme le jeu. */
    private fun freeHotbarSlot(): Int? {
        val inventory = game.inventory
        val plant = settings.plant
        return inventory.emptySlot(InventorySlots.HOTBAR.reversed())
            ?: inventory.slotOf(InventorySlots.HOTBAR.reversed()) { !it.isBucket && !plant.isSeed(it) }
    }

    /** Prend une case vide en main : un seau d'eau arroserait la station à ouvrir, et une fleur resterait dans le premier pot vide */
    suspend fun emptyHand() {
        val inventory = game.inventory
        val hotbar = InventorySlots.HOTBAR
        val slot = inventory.emptySlot(hotbar)
            ?: inventory.slotOf(hotbar) { settings.plant.isSeed(it) }
            ?: inventory.slotOf(hotbar) { !it.isBucket }
            ?: return
        game.select(slot)
        wait(CLICK_TICKS)
    }

    /** Relâche les touches et ferme le menu, avant de passer à autre chose */
    fun releaseHands() {
        game.releaseKeys()
        if (game.menu != null) game.closeMenu()
    }

    /** À appeler quand le travail s'arrête, quelle qu'en soit la raison */
    fun release() {
        watch = Watch.NOTHING
        forgetPosition()
        releaseHands()
    }

    companion object {
        /** Entre deux clics dans un menu */
        const val CLICK_TICKS = 5

        /** Après la fermeture d'un menu */
        const val CLOSE_MS = 300

        /** Attente d'un menu après un clic droit */
        private const val MENU_TICKS = 5 * TICKS_PER_SECOND

        /** Un joueur atteint un bloc à 4,5 blocs de ses yeux */
        private const val REACH = 4.5

        /** Le jeu met à jour le bloc visé une fois par tick */
        private const val AIM_TICKS = 4
        private const val MAX_LOADING_TICKS = 30 * TICKS_PER_SECOND
        private const val MAX_PLAYER_TICKS = 2 * 60 * TICKS_PER_SECOND

        // Une boussole ramassée ou aperçue un instant pendant un transfert ne veut rien dire
        private const val COMPASS_TICKS = 2 * TICKS_PER_SECOND

        /** Après un changement de serveur imprévu : le temps de voir la boussole du hub, ou l'annonce d'un event */
        private const val SENT_AWAY_TICKS = 4 * TICKS_PER_SECOND

        /** Un serveur peut annoncer la téléportation avant de changer le joueur de serveur */
        private const val LATE_TELEPORT_TICKS = 3 * TICKS_PER_SECOND
        private const val INVENTORY_TICKS = 2 * TICKS_PER_SECOND

        /** Après une téléportation proche : le temps de recevoir l'inventaire et les blocs autour */
        private const val SETTLE_MS = 250

        private const val TELEPORT_DISTANCE = 2.0
        private const val MOVED_DISTANCE = 8.0
        private const val FAR_DISTANCE = 50.0

        /** Moins que cela en un tick : le joueur ne bouge pas */
        private const val STILL_DISTANCE = 0.005
        private const val MAX_SLIDE_TICKS = 3 * TICKS_PER_SECOND
    }
}
