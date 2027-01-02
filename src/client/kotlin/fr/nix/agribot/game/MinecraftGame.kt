package fr.nix.agribot.game

import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.game.Menu
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.Walk
import fr.nix.agribot.core.server.ServerAddress
import fr.nix.agribot.mixin.MinecraftClientAccessor
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.screen.ChatScreen
import net.minecraft.client.gui.screen.ConfirmScreen
import net.minecraft.client.gui.screen.DisconnectedScreen
import net.minecraft.client.gui.screen.DownloadingTerrainScreen
import net.minecraft.client.gui.screen.MessageScreen
import net.minecraft.client.gui.screen.ProgressScreen
import net.minecraft.client.gui.screen.ReconfiguringScreen
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.screen.TitleScreen
import net.minecraft.client.gui.screen.ingame.HandledScreen
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen
import net.minecraft.client.gui.widget.ButtonWidget
import net.minecraft.client.network.ServerInfo
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.option.ServerList
import net.minecraft.component.DataComponentTypes
import net.minecraft.entity.Entity
import net.minecraft.entity.decoration.ArmorStandEntity
import net.minecraft.entity.decoration.InteractionEntity
import net.minecraft.item.ItemStack
import net.minecraft.network.ClientConnection
import net.minecraft.registry.Registries
import net.minecraft.screen.GenericContainerScreenHandler
import net.minecraft.screen.ScreenHandler
import net.minecraft.screen.slot.SlotActionType
import net.minecraft.util.Formatting
import net.minecraft.util.hit.BlockHitResult
import net.minecraft.util.hit.EntityHitResult
import net.minecraft.util.hit.HitResult
import net.minecraft.util.math.MathHelper
import java.lang.ref.WeakReference
import kotlin.math.atan2
import kotlin.math.hypot
import net.minecraft.client.network.ServerAddress as MinecraftServerAddress
import net.minecraft.item.Item as MinecraftItem

/**
 * Le vrai jeu, vu et commandé par le bot. À utiliser seulement depuis le thread du jeu.
 *
 * @param isPanel Reconnaît le panneau du mod : le bot n'ouvre pas un menu par-dessus
 */
class MinecraftGame(private val client: MinecraftClient, private val isPanel: (Screen) -> Boolean) : Game {
    private val player get() = client.player

    // ------------------------------------------------------------ connexion

    private var lastLink = Link.OFFLINE

    override val link: Link
        get() {
            if (client.player != null && client.world != null) return Link.ONLINE
            return when (client.currentScreen) {
                is ConnectScreen, is ReconfiguringScreen, is DownloadingTerrainScreen, is ProgressScreen, is MessageScreen -> Link.LOADING
                // Question du serveur pendant la connexion, par exemple son pack de ressources
                is ConfirmScreen -> if (lastLink == Link.OFFLINE) Link.OFFLINE else Link.LOADING
                else -> Link.OFFLINE
            }
        }

    override var arrivals = 0
        private set
    override var isTransferred = false
        private set

    /** Connexion de la dernière arrivée : un réseau la garde quand il fait passer le joueur d'un serveur à l'autre */
    private var connection: WeakReference<ClientConnection>? = null

    /** À appeler à chaque arrivée sur un serveur */
    fun onJoin(connection: ClientConnection) {
        arrivals++
        isTransferred = connection === this.connection?.get()
        this.connection = WeakReference(connection)
    }

    override val serverAddress: String? get() = client.currentServerEntry?.address?.takeIf { client.world != null }

    override val disconnectReason: String?
        get() {
            val screen = client.currentScreen as? DisconnectedScreen ?: return null
            // Le titre, « Connexion perdue », n'apprend rien de plus
            val reason = screen.narratedTitle.string.removePrefix(screen.title.string).removePrefix(". ")
            // Les serveurs aiment les messages colorés sur plusieurs lignes
            return Formatting.strip(reason).orEmpty().split(' ', '\n').filter { it.isNotBlank() }.joinToString(" ")
        }

    override val playerName: String get() = client.session.username

    /** Entrée créée par le mod quand le serveur n'est pas dans la liste du joueur, gardée d'une connexion à l'autre */
    private var ownEntry: ServerInfo? = null

    override fun connect(address: String) {
        disconnect()
        val parent = client.currentScreen ?: menuScreen()
        ConnectScreen.connect(parent, client, MinecraftServerAddress.parse(address), serverEntry(address), false, null)
    }

    /** L'entrée du joueur garde son choix pour le pack de ressources du serveur : la question n'est posée qu'une fois */
    private fun serverEntry(address: String): ServerInfo {
        val list = ServerList(client).apply { loadFile() }
        return (0 until list.size()).map(list::get).find { ServerAddress.same(it.address, address) }
            ?: ownEntry?.takeIf { it.address == address }
            ?: ServerInfo("AgriBot", address, ServerInfo.ServerType.OTHER).also { ownEntry = it }
    }

    override fun disconnect() {
        val screen = client.currentScreen
        when {
            client.world != null -> {
                client.world?.disconnect()
                client.disconnect()
            }
            // Le bouton « Annuler » de ces écrans ferme aussi la connexion en cours
            screen is ConnectScreen || screen is ReconfiguringScreen -> screen.children().filterIsInstance<ButtonWidget>().lastOrNull()?.onPress()
        }
        if (client.currentScreen !is MultiplayerScreen) client.setScreen(menuScreen())
    }

    private fun menuScreen() = MultiplayerScreen(TitleScreen())

    override fun isPlayerListed(name: String): Boolean = client.networkHandler?.getPlayerListEntry(name) != null

    // ------------------------------------------------------------ joueur

    override val position: Position? get() = player?.let { Position(it.x, it.y, it.z) }

    override val eyes: Position? get() = player?.eyePos?.let { Position(it.x, it.y, it.z) }

    override val terrain = MinecraftTerrain(client)

    override val aimedBlock: Spot?
        get() = when (val target = client.crosshairTarget) {
            is BlockHitResult -> if (target.type == HitResult.Type.BLOCK) target.blockPos.toSpot() else null
            is EntityHitResult -> potUnder(target.entity)
            else -> null
        }

    /** Des plugins posent une entité invisible sur un pot, un peu plus haut ou plus bas, pour y recevoir les clics */
    private fun potUnder(entity: Entity): Spot? {
        if (entity !is InteractionEntity && entity !is ArmorStandEntity) return null
        val pos = entity.blockPos
        return listOf(pos, pos.up(), pos.down()).map { it.toSpot() }.find { terrain.potAt(it) != null }
    }

    override fun lookAt(point: Position) {
        val player = player ?: return
        val eyes = player.eyePos
        val x = point.x - eyes.x
        val z = point.z - eyes.z
        val distance = hypot(x, z)
        // Par le plus court : le jeu, lui, ne ramène jamais cet angle entre -180 et 180
        if (distance > 0.01) player.yaw += MathHelper.wrapDegrees(Math.toDegrees(atan2(-x, z)).toFloat() - player.yaw)
        player.pitch = Math.toDegrees(-atan2(point.y - eyes.y, distance)).toFloat()
    }

    override val inventory: List<Item?>
        get() {
            val inventory = player?.inventory ?: return EMPTY_INVENTORY
            return List(InventorySlots.SIZE) { inventory.getStack(it).toItem() }
        }

    override val selectedSlot: Int get() = player?.inventory?.selectedSlot ?: 0

    override val isSneaking: Boolean get() = player?.isSneaking ?: false
    override val isFlying: Boolean get() = player?.abilities?.flying ?: false

    override fun command(command: String) {
        client.networkHandler?.sendChatCommand(command)
    }

    override fun say(message: String) {
        client.networkHandler?.sendChatMessage(message)
    }

    override fun select(hotbarSlot: Int) {
        player?.inventory?.selectedSlot = hotbarSlot
    }

    override fun useItem() {
        if (player != null) (client as MinecraftClientAccessor).agribot_useItem()
    }

    // ------------------------------------------------------------ menus

    private val handledScreen get() = client.currentScreen as? HandledScreen<*>

    override val menu: Menu? get() = handledScreen?.let { OpenMenu(it.screenHandler) }

    private class OpenMenu(private val handler: ScreenHandler) : Menu {
        override val isChest = handler is GenericContainerScreenHandler
        override val chestSize = if (handler is GenericContainerScreenHandler) handler.rows * 9 else 0
        override val slots by lazy(LazyThreadSafetyMode.NONE) { handler.slots.map { it.stack.toItem() } }
        override val cursor get() = handler.cursorStack.toItem()
    }

    override val isPlayerBusy: Boolean get() = client.currentScreen.let { it is ChatScreen || it != null && isPanel(it) }

    override fun click(slot: Int, click: Click) {
        val handler = handledScreen?.screenHandler ?: return
        if (slot !in handler.slots.indices) return
        when (click) {
            Click.LEFT -> clickSlot(handler, slot, 0, SlotActionType.PICKUP)
            Click.RIGHT -> clickSlot(handler, slot, 1, SlotActionType.PICKUP)
            Click.SHIFT -> clickSlot(handler, slot, 0, SlotActionType.QUICK_MOVE)
        }
    }

    override fun swapWithHotbar(slot: Int, hotbarSlot: Int) {
        val player = player ?: return
        // Un menu ouvert a d'autres numéros de cases
        if (player.currentScreenHandler !== player.playerScreenHandler) return
        clickSlot(player.playerScreenHandler, slot, hotbarSlot, SlotActionType.SWAP)
    }

    private fun clickSlot(handler: ScreenHandler, slot: Int, button: Int, action: SlotActionType) {
        client.interactionManager?.clickSlot(handler.syncId, slot, button, action, player ?: return)
    }

    override fun closeMenu() {
        if (handledScreen != null) player?.closeHandledScreen()
    }

    // ------------------------------------------------------------ touches

    /** Touches tenues par le bot */
    private val held = mutableSetOf<KeyBinding>()

    val isWalking: Boolean get() = client.options.forwardKey in held

    override fun sneak(on: Boolean) = hold(client.options.sneakKey, on)

    override fun walk(direction: Walk?) {
        hold(client.options.forwardKey, direction == Walk.FORWARD)
        hold(client.options.backKey, direction == Walk.BACKWARD)
    }

    override fun jump(on: Boolean) = hold(client.options.jumpKey, on)

    override fun releaseKeys() = held.toList().forEach { hold(it, false) }

    private fun hold(key: KeyBinding, on: Boolean) {
        // Ne pas toucher aux touches que le joueur tient lui-même
        if (!on && key !in held) return
        if (on) held.add(key) else held.remove(key)
        press(key, on)
    }

    private fun press(key: KeyBinding, on: Boolean) {
        key.isPressed = on
        // Avec l'option « S'accroupir : basculer », la touche ne réagit qu'aux appuis
        if (key.isPressed != on) key.isPressed = true
    }

    /** À appeler au début de chaque tick du jeu */
    fun tick() {
        lastLink = link
        // Le jeu relâche toutes les touches quand un écran s'ouvre, même le menu de pause
        for (key in held) if (!key.isPressed) press(key, true)
    }

    private companion object {
        val EMPTY_INVENTORY = List<Item?>(InventorySlots.SIZE) { null }

        fun ItemStack.toItem(): Item? {
            if (isEmpty) return null
            return Item(item.shortName, count, maxCount, label())
        }

        /** Nom et description ajoutés par le serveur, sans leurs couleurs */
        private fun ItemStack.label(): List<String> {
            val name = get(DataComponentTypes.CUSTOM_NAME)
                ?: get(DataComponentTypes.ITEM_NAME)?.takeIf { it != item.components.get(DataComponentTypes.ITEM_NAME) }
            val description = get(DataComponentTypes.LORE)?.lines().orEmpty()
            return (listOfNotNull(name) + description).map { Formatting.strip(it.string).orEmpty() }
        }
    }
}

/** Identifiant sans « minecraft: » */
val MinecraftItem.shortName: String get() = Registries.ITEM.getId(this).let { if (it.namespace == "minecraft") it.path else it.toString() }
