package fr.nix.agribot.gametest

import com.mojang.brigadier.arguments.StringArgumentType
import fr.nix.agribot.core.config.ServerTexts
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.fabricmc.fabric.api.event.player.UseItemCallback
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.block.Block
import net.minecraft.block.Blocks
import net.minecraft.block.ChestBlock
import net.minecraft.block.enums.ChestType
import net.minecraft.component.DataComponentTypes
import net.minecraft.entity.player.PlayerEntity
import net.minecraft.entity.player.PlayerInventory
import net.minecraft.inventory.Inventory
import net.minecraft.inventory.SimpleInventory
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.item.Items
import net.minecraft.screen.GenericContainerScreenHandler
import net.minecraft.screen.ScreenHandlerType
import net.minecraft.screen.SimpleNamedScreenHandlerFactory
import net.minecraft.screen.slot.SlotActionType
import net.minecraft.server.MinecraftServer
import net.minecraft.server.command.CommandManager
import net.minecraft.server.network.ServerConfigurationNetworkHandler
import net.minecraft.server.network.ServerPlayerEntity
import net.minecraft.stat.StatHandler
import net.minecraft.stat.Stats
import net.minecraft.text.Text
import net.minecraft.util.ActionResult
import net.minecraft.util.Hand
import net.minecraft.util.Identifier
import net.minecraft.util.math.BlockPos
import net.minecraft.util.math.Vec3d
import kotlin.math.atan2

/**
 * Serveur Minecraft local qui imite le serveur de jeu : identification, hub, homes, coffres et stations de croissance.
 *
 * Comme le ferait un plugin, il annule les actions ordinaires du jeu et répond à la place avec ses menus
 * et ses messages. Le client, lui, affiche d'abord ce qu'il croit être le résultat, comme en vrai.
 *
 * À créer avant de lancer le serveur, et à consulter seulement depuis son thread.
 */
class FarmServer(private val texts: ServerTexts = ServerTexts()) {
    /** @param pot Le pot de fleurs, qui est la station. Une plante s'y montre tant qu'elle pousse. */
    class Station(val pot: BlockPos) {
        var isPlanted = true
        var isReady = true
        var water = 0
        var harvests = 0
        var plantings = 0

        fun grow() {
            isReady = isPlanted
            water = 0
        }
    }

    /** Endroit où mène un home. Le joueur y arrive tourné vers un bloc. */
    private class Home(val feet: Vec3d, val target: Vec3d)

    val stations = LinkedHashMap<String, Station>()
    private val chests = LinkedHashMap<String, List<BlockPos>>()
    private val homes = LinkedHashMap<String, Home>()

    /** Laisser voler le joueur : il arrive aux homes en l'air */
    var letsFly = false

    /** Commandes reçues, sans le « / » */
    val commands = mutableListOf<String>()

    private lateinit var server: MinecraftServer
    private var place = Place.HUB
    private var isLoggedIn = false
    private var isChangingServer = false

    /** Serveurs du réseau, dans l'ordre où le joueur y passe */
    private enum class Place { LOGIN_SERVER, HUB, FARM }

    /** Commencer par un serveur réservé à l'identification, comme SurvivalWorld. Sinon, elle se fait au hub. */
    var hasLoginServer = false

    /** Donner au joueur qui s'identifie une carte à recopier. Repasser à false quand il l'a fait. */
    var asksCaptcha = false
        set(value) {
            field = value
            if (!value) player?.inventory?.setStack(0, ItemStack.EMPTY)
        }

    /** Affaires du joueur sur le serveur de jeu, gardées quand il part */
    var farmInventory: List<ItemStack> = emptyList()
        private set

    private var statistics: StatHandler? = null

    /** Ce que le jeu avait compté pour le joueur la dernière fois qu'il est parti, par exemple ses blessures */
    fun counted(statistic: Identifier): Int = statistics?.getStat(Stats.CUSTOM, statistic) ?: 0

    val player: ServerPlayerEntity? get() = server.playerManager.playerList.firstOrNull()

    init {
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            fun command(name: String, run: (ServerPlayerEntity, String) -> Unit) = dispatcher.register(
                CommandManager.literal(name).then(
                    CommandManager.argument("texte", StringArgumentType.greedyString()).executes { context ->
                        val text = StringArgumentType.getString(context, "texte")
                        commands.add("$name $text")
                        run(context.source.playerOrThrow, text)
                        1
                    }
                )
            )
            command("login") { player, password -> logIn(player, password) }
            command("home") { player, name -> goHome(player, name) }
            dispatcher.register(CommandManager.literal("eau").executes { context ->
                commands.add("eau")
                fillBuckets(context.source.playerOrThrow)
                1
            })
        }
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ -> later(5) { if (isOurs(handler.player)) arrive(handler.player) } }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> if (isOurs(handler.player)) leave(handler.player) }
        ServerTickEvents.END_SERVER_TICK.register { runPlannedActions() }
        UseBlockCallback.EVENT.register { player, _, hand, hit ->
            val station = stations.values.find { it.pot == hit.blockPos }
            if (player is ServerPlayerEntity && isOurs(player) && station != null) useStation(player, hand, station) else ActionResult.PASS
        }
        UseItemCallback.EVENT.register { player, _, hand ->
            if (player is ServerPlayerEntity && isOurs(player)) useItem(player, hand) else ActionResult.PASS
        }
    }

    /** Les événements de Fabric concernent aussi le monde solo des autres tests */
    private fun isOurs(player: ServerPlayerEntity) = ::server.isInitialized && player.server === server

    // ------------------------------------------------------------ construction

    fun open(server: MinecraftServer) {
        this.server = server
    }

    /** Pose un bloc comme le ferait un joueur : une clôture se relie à ses voisines */
    fun put(block: Block, vararg spots: BlockPos) = spots.forEach { spot ->
        server.overworld.setBlockState(spot, Block.postProcessState(block.defaultState, server.overworld, spot))
    }

    fun blockAt(spot: BlockPos): Block = server.overworld.getBlockState(spot).block

    fun addHome(name: String, feet: BlockPos, target: BlockPos, targetHeight: Double = POT_MIDDLE) {
        homes[name] = Home(Vec3d.ofBottomCenter(feet), Vec3d.ofBottomCenter(target).add(0.0, targetHeight, 0.0))
    }

    fun addStation(name: String, pot: BlockPos) {
        stations[name] = Station(pot).also(::show)
    }

    /** Station seule, devant laquelle mène son propre home */
    fun addStation(name: String) {
        val pot = BlockPos(stations.size * 6, GROUND, 3)
        addHome(name, pot.north(2), pot)
        addStation(name, pot)
    }

    private fun show(station: Station) = put(if (station.isPlanted) Blocks.POTTED_FERN else Blocks.FLOWER_POT, station.pot)

    /** Coffre devant lequel mène un home, loin des stations */
    fun addChest(name: String, vararg items: ItemStack) {
        val block = BlockPos(chests.size * 6, GROUND + 1, 203)
        put(Blocks.CHEST, block)
        addHome(name, block.add(0, -1, -2), block, targetHeight = 0.5)
        keepChest(name, listOf(block), items)
    }

    /** Coffre ou tonneau sans home à lui */
    fun putChest(name: String, block: Block, spot: BlockPos, vararg items: ItemStack) {
        put(block, spot)
        keepChest(name, listOf(spot), items)
    }

    /** Grand coffre, à partir de sa moitié ouest */
    fun putDoubleChest(name: String, west: BlockPos, vararg items: ItemStack) {
        put(Blocks.CHEST, west.east())
        // La première moitié se joint à celle-ci, comme lorsqu'un joueur la pose
        server.overworld.setBlockState(west, Blocks.CHEST.defaultState.with(ChestBlock.CHEST_TYPE, ChestType.LEFT))
        keepChest(name, listOf(west, west.east()), items)
    }

    private fun keepChest(name: String, spots: List<BlockPos>, items: Array<out ItemStack>) {
        chests[name] = spots
        items.forEachIndexed { slot, stack -> halves(name).first().setStack(slot, stack) }
    }

    private fun halves(name: String) = chests.getValue(name).map { server.overworld.getBlockEntity(it) as Inventory }

    fun countInChest(name: String, vararg items: Item): Int =
        halves(name).flatMap { half -> (0 until half.size()).map(half::getStack) }.filter { it.item in items }.sumOf { it.count }

    /** Affaires données au joueur à sa prochaine arrivée sur le serveur de jeu */
    fun give(vararg items: ItemStack) {
        farmInventory = List(SLOTS) { items.getOrElse(it) { ItemStack.EMPTY } }
    }

    fun countCarried(vararg items: Item): Int = farmInventory.filter { it.item in items }.sumOf { it.count }

    // ------------------------------------------------------------ connexion

    private class Planned(var ticks: Int, val action: () -> Unit)

    private val planned = mutableListOf<Planned>()

    private fun later(ticks: Int, action: () -> Unit) {
        planned.add(Planned(ticks, action))
    }

    private fun runPlannedActions() {
        val due = planned.filter { --it.ticks < 0 }
        planned.removeAll(due)
        due.forEach { it.action() }
    }

    private fun arrive(player: ServerPlayerEntity) {
        if (!isChangingServer) place = if (hasLoginServer) Place.LOGIN_SERVER else Place.HUB
        isChangingServer = false
        player.inventory.clear()
        when (place) {
            Place.LOGIN_SERVER -> Unit
            Place.HUB -> player.inventory.setStack(4, ItemStack(Items.COMPASS))
            Place.FARM -> farmInventory.forEachIndexed { slot, stack -> player.inventory.setStack(slot, stack.copy()) }
        }
        stand(player, if (place == Place.FARM) FARM_SPAWN else HUB_SPAWN)
        tell(player, if (isLoggedIn) "Bienvenue !" else "Bienvenue ! Connecte-toi avec /login")
    }

    private fun leave(player: ServerPlayerEntity) {
        statistics = player.statHandler
        if (isChangingServer) return
        if (place == Place.FARM) keepInventory(player)
        isLoggedIn = false
    }

    private fun keepInventory(player: ServerPlayerEntity) {
        farmInventory = List(SLOTS) { player.inventory.getStack(it).copy() }
    }

    private fun logIn(player: ServerPlayerEntity, password: String) {
        isLoggedIn = password == PASSWORD
        tell(player, if (isLoggedIn) "Connexion réussie" else "Mauvais mot de passe")
        if (asksCaptcha) player.inventory.setStack(0, ItemStack(Items.FILLED_MAP))
        // Assez lent pour que le bot ait à attendre
        if (isLoggedIn && place == Place.LOGIN_SERVER) later(80) { if (!player.isDisconnected) changeServer(player, Place.HUB) }
    }

    /** Renvoie le joueur au hub, comme quand le serveur de jeu redémarre */
    fun sendToHub() = changeServer(player!!, Place.HUB)

    /** Comme un proxy : le client garde sa connexion, mais son monde disparaît le temps du passage */
    private fun changeServer(player: ServerPlayerEntity, destination: Place) {
        player.closeHandledScreen()
        if (place == Place.FARM) keepInventory(player)
        isChangingServer = true
        place = destination
        player.networkHandler.reconfigure()
        later(40) {
            server.networkIo!!.connections.map { it.packetListener }.filterIsInstance<ServerConfigurationNetworkHandler>().forEach { it.sendConfigurations() }
        }
    }

    // ------------------------------------------------------------ commandes

    private fun goHome(player: ServerPlayerEntity, name: String) {
        val home = homes[name]
        if (place != Place.FARM || home == null) return tell(player, "Le home $name n'existe pas")
        later(20) {
            if (player.isDisconnected) return@later
            player.closeHandledScreen()
            player.abilities.allowFlying = letsFly
            player.abilities.flying = letsFly
            player.sendAbilitiesUpdate()
            stand(player, if (letsFly) Home(home.feet.add(0.0, 1.0, 0.0), home.target) else home)
            tell(player, "§a${texts.ownTeleport} $name")
        }
    }

    private fun stand(player: ServerPlayerEntity, home: Home) {
        val look = home.target.subtract(home.feet.add(0.0, player.standingEyeHeight.toDouble(), 0.0))
        val yaw = Math.toDegrees(atan2(-look.x, look.z))
        val pitch = Math.toDegrees(-atan2(look.y, look.horizontalLength()))
        player.networkHandler.requestTeleport(home.feet.x, home.feet.y, home.feet.z, yaw.toFloat(), pitch.toFloat())
    }

    private fun fillBuckets(player: ServerPlayerEntity) {
        val held = player.mainHandStack
        if (place != Place.FARM || !held.isOf(Items.BUCKET)) return tell(player, "Aucun seau à remplir")
        // Sur ce serveur, les seaux pleins s'empilent aussi
        player.setStackInHand(Hand.MAIN_HAND, ItemStack(Items.WATER_BUCKET, held.count).apply { set(DataComponentTypes.MAX_STACK_SIZE, 16) })
    }

    private fun tell(player: ServerPlayerEntity, text: String) = player.sendMessage(Text.literal(text))

    // ------------------------------------------------------------ stations

    private fun useStation(player: ServerPlayerEntity, hand: Hand, station: Station): ActionResult {
        // Le jeu essaie aussi l'autre main
        if (hand != Hand.MAIN_HAND) return ActionResult.FAIL
        val held = player.mainHandStack
        when {
            held.isOf(Items.WATER_BUCKET) -> pour(player, held, station)
            player.isSneaking -> sow(held, station)
            else -> openStation(player, station)
        }
        // Le client a déjà montré le résultat qu'il imaginait
        player.currentScreenHandler.syncState()
        return ActionResult.FAIL
    }

    private fun pour(player: ServerPlayerEntity, held: ItemStack, station: Station) {
        if (station.water == BUCKETS_TO_FILL) return tell(player, "§c${texts.stationFull} !")
        station.water++
        if (held.count == 1) {
            player.setStackInHand(Hand.MAIN_HAND, ItemStack(Items.BUCKET))
        } else {
            held.decrement(1)
            player.inventory.offerOrDrop(ItemStack(Items.BUCKET))
        }
    }

    private fun sow(held: ItemStack, station: Station) {
        if (station.isPlanted || !held.isOf(Items.WHEAT_SEEDS)) return
        held.decrement(1)
        station.isPlanted = true
        station.isReady = false
        station.plantings++
        show(station)
    }

    private fun openStation(player: ServerPlayerEntity, station: Station) {
        val fruit = if (!station.isPlanted) null else if (station.isReady) Items.MELON else Items.IRON_BARS
        openMenu(player, "Station de Croissance", fruit) { menu ->
            if (fruit == Items.MELON && station.isPlanted) {
                station.isPlanted = false
                station.harvests++
                show(station)
                menu.setStack(MENU_SLOT, ItemStack.EMPTY)
            }
        }
    }

    private fun useItem(player: ServerPlayerEntity, hand: Hand): ActionResult {
        val held = player.getStackInHand(hand)
        when {
            held.isOf(Items.COMPASS) -> if (isLoggedIn && place == Place.HUB) openMenu(player, "Serveurs", Items.NETHERITE_AXE) { later(5) { changeServer(player, Place.FARM) } }
            // Personne ne verse d'eau dans ce monde
            held.isOf(Items.WATER_BUCKET) || held.isOf(Items.BUCKET) -> player.currentScreenHandler.syncState()
            else -> return ActionResult.PASS
        }
        return ActionResult.FAIL
    }

    /** Menu de plugin : cliquer sur l'objet du milieu déclenche une action, et rien ne peut être déplacé */
    private fun openMenu(player: ServerPlayerEntity, title: String, item: Item?, onClick: (Inventory) -> Unit) {
        val content = SimpleInventory(27)
        if (item != null) content.setStack(MENU_SLOT, ItemStack(item))
        player.openHandledScreen(SimpleNamedScreenHandlerFactory({ syncId, inventory, _ -> PluginMenu(syncId, inventory, content, onClick) }, Text.literal(title)))
    }

    private class PluginMenu(syncId: Int, player: PlayerInventory, private val content: Inventory, private val onClick: (Inventory) -> Unit) :
        GenericContainerScreenHandler(ScreenHandlerType.GENERIC_9X3, syncId, player, content, 3) {

        override fun onSlotClick(slotIndex: Int, button: Int, actionType: SlotActionType, player: PlayerEntity) {
            if (slotIndex == MENU_SLOT) onClick(content)
        }
    }

    companion object {
        /** Hauteur des pieds du joueur dans le monde plat */
        const val GROUND = -60
        const val BUCKETS_TO_FILL = 3
        private const val MENU_SLOT = 13
        private const val SLOTS = 36
        private const val POT_MIDDLE = 3 / 16.0
        private val HUB_SPAWN = Home(Vec3d(0.5, GROUND.toDouble(), -99.5), Vec3d(0.5, GROUND + 1.6, 0.0))
        private val FARM_SPAWN = Home(Vec3d(0.5, GROUND.toDouble(), 100.5), Vec3d(0.5, GROUND + 1.6, 200.0))
    }
}
