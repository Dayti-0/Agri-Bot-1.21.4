package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.game.Walk
import fr.nix.agribot.core.game.countBuckets
import fr.nix.agribot.core.game.slotOf
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.server.ServerAddress

/** Arrivée sur le serveur de jeu : connexion, identification, puis passage par le menu du hub. */
class ServerJoiner(
    private val controls: Controls,
    private val secrets: () -> Secrets,
    private val journal: Journal,
    private val report: (Msg) -> Unit,
    /** Appelé quand le serveur demande un captcha, puis quand le joueur y a répondu */
    private val onCaptcha: (isWaiting: Boolean) -> Unit,
) {
    private val game get() = controls.game

    val isOnServer: Boolean
        get() = game.link == Link.ONLINE && ServerAddress.same(game.serverAddress, controls.settings.server.address)

    /** @throws Interruption.Disconnected si la connexion échoue */
    suspend fun join() {
        controls.watch = Watch.NOTHING
        if (!isOnServer) connect()
        controls.watch = Watch.CONNECTION
        login()
        waitForCaptcha()
        if (controls.hasCompass()) leaveHub()
        firstSteps()
    }

    private suspend fun connect() {
        if (game.link != Link.OFFLINE) {
            game.disconnect()
            controls.wait(TICKS_PER_SECOND)
        }
        val address = controls.settings.server.address
        report(msg("agribot.task.connect", address))
        journal.info("agribot.log.connecting", address)
        game.connect(address)
        controls.wait(5)
        controls.waitUntil(CONNECTION_TICKS) { game.link != Link.LOADING }
        if (game.link != Link.ONLINE) {
            val reason = game.disconnectReason.orEmpty()
            game.disconnect()
            throw Interruption.Disconnected(reason)
        }
        controls.watch = Watch.CONNECTION
        controls.wait(ARRIVAL_TICKS)
    }

    private suspend fun login() {
        // Ne jamais envoyer le mot de passe à un autre serveur
        if (!isOnServer) throw BotFailure(msg("agribot.error.wrong_server"))
        if (controls.settings.server.useLogin) {
            report(msg("agribot.task.login"))
            game.command("login ${secrets().password}")
        }
        settle()
    }

    /** Certains réseaux changent le joueur de serveur dès qu'il est identifié */
    private suspend fun settle() {
        controls.wait(LOGIN_TICKS)
        controls.waitForInventory()
    }

    /** Seul le joueur peut répondre à un captcha : le bot attend qu'il l'ait fait. */
    private suspend fun waitForCaptcha() {
        if (!hasCaptcha()) return
        onCaptcha(true)
        report(msg("agribot.task.captcha"))
        try {
            while (hasCaptcha()) controls.nextTick()
        } catch (_: Interruption.Disconnected) {
            // Se reconnecter afficherait un nouveau captcha : attendre que le joueur soit là
            throw PlayerNeeded(msg("agribot.attention.captcha_missed"))
        }
        onCaptcha(false)
        journal.info("agribot.log.captcha_solved")
        settle()
    }

    /** Le captcha est une carte. Au milieu de seaux, elle est au joueur, déjà à la ferme. */
    private fun hasCaptcha(): Boolean = game.inventory.slotOf(Items.FILLED_MAP) != null && game.inventory.countBuckets() == 0

    private suspend fun leaveHub() {
        report(msg("agribot.task.leave_hub"))
        repeat(HUB_MENU_ATTEMPTS) {
            val compass = game.inventory.slotOf(Items.COMPASS, InventorySlots.HOTBAR) ?: return
            game.select(compass)
            controls.wait(10)
            if (controls.openMenu(attempts = 1)) {
                val gameServer = controls.chestMenu()?.chest?.slotOf(Items.NETHERITE_AXE)
                if (gameServer != null) return enterGameServer(gameServer)
                controls.closeMenu()
            }
        }
        throw BotFailure(msg("agribot.error.hub_menu"))
    }

    private suspend fun enterGameServer(slot: Int) {
        // La connexion peut disparaître un moment pendant le transfert
        controls.watch = Watch.NOTHING
        game.click(slot, Click.LEFT)
        controls.waitUntil(CONNECTION_TICKS) { game.menu == null || game.link != Link.ONLINE }
        if (game.menu != null) controls.closeMenu()

        controls.wait(TRANSFER_TICKS)
        controls.waitUntil(MAX_TRANSFER_TICKS) { game.link != Link.LOADING }
        controls.watch = Watch.CONNECTION
        controls.nextTick()
        if (!controls.waitUntil(CONNECTION_TICKS) { !controls.hasCompass() }) {
            throw BotFailure(msg("agribot.error.transfer"))
        }
    }

    /** Quelques pas : le serveur peut refuser les messages d'un joueur qui n'a pas encore bougé. */
    private suspend fun firstSteps() {
        val home = controls.settings.homes.movement
        if (home.isBlank()) return
        report(msg("agribot.task.first_steps"))
        controls.teleport(home)
        controls.forgetPosition()
        try {
            for (direction in Walk.entries) {
                game.walk(direction)
                controls.wait(TICKS_PER_SECOND)
            }
        } finally {
            game.walk(null)
        }
    }

    private companion object {
        const val CONNECTION_TICKS = 20 * TICKS_PER_SECOND

        /** Le serveur ignore une commande envoyée dès l'apparition dans le monde */
        const val ARRIVAL_TICKS = 3 * TICKS_PER_SECOND
        const val LOGIN_TICKS = 2 * TICKS_PER_SECOND

        const val HUB_MENU_ATTEMPTS = 5

        /** Temps de chargement du serveur de jeu et de l'inventaire */
        const val TRANSFER_TICKS = 7 * TICKS_PER_SECOND
        const val MAX_TRANSFER_TICKS = 30 * TICKS_PER_SECOND
    }
}
