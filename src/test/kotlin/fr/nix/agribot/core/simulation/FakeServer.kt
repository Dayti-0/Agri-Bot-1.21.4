package fr.nix.agribot.core.simulation

import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.game.Menu
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.Terrain
import fr.nix.agribot.core.game.Walk
import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.time.DailyWindow
import fr.nix.agribot.core.walk.potCenter
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.hypot

/** Horloge avancée à la main. */
class FakeClock(private var now: Instant, private val zone: ZoneId) : Clock() {
    override fun instant(): Instant = now
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = FakeClock(now, zone)

    fun advance(duration: Duration) {
        now += duration
    }
}

/** Station de croissance : elle ne pousse que si elle a de l'eau et que le serveur est allumé. */
class FakeStation(private val world: FakeServer, var bucketsToFill: Int) {
    var plant: Plant? = null
    var harvests = 0
    var plantings = 0
    var bucketsPoured = 0
    var dryMinutes = 0
    private var growth = 0.0
    private var lastUpdate: Instant = world.clock.instant()
    private var wetUntil: Instant = Instant.EPOCH

    val isFull: Boolean get() = Duration.between(world.clock.instant(), wetUntil) > world.waterDuration - Duration.ofMinutes(5)
    val isReady: Boolean get() = plant?.let { growth >= it.growthMinutes(world.boost) } ?: false

    fun sow(newPlant: Plant) {
        update()
        plant = newPlant
        growth = 0.0
        plantings++
    }

    fun harvest() {
        plant = null
        growth = 0.0
        harvests++
    }

    fun pour() {
        update()
        bucketsPoured++
        val now = world.clock.instant()
        val oneBucket = world.waterDuration.dividedBy(bucketsToFill.toLong())
        wetUntil = minOf(maxOf(wetUntil, now) + oneBucket, now + world.waterDuration)
    }

    fun update() {
        val now = world.clock.instant()
        while (lastUpdate + STEP <= now) {
            val isUp = world.downtime.currentAt(lastUpdate, world.zone) == null
            if (plant != null && isUp && !isReady) {
                if (lastUpdate < wetUntil) growth += STEP.toSeconds() / 60.0 else dryMinutes++
            }
            lastUpdate += STEP
        }
    }

    private companion object {
        val STEP: Duration = Duration.ofMinutes(1)
    }
}

/** Lieu atteint avec /home. @param target Ce que le joueur regarde en arrivant */
class FakePlace(val position: Position, val target: Position, val station: FakeStation? = null)

/**
 * Serveur simulé, avec ses délais, ses refus et ses surprises.
 *
 * Comme dans le vrai jeu, le client affiche tout de suite le résultat probable d'une action,
 * puis le serveur le confirme ou le corrige quelques ticks plus tard.
 *
 * @param latency Ticks pour qu'un message aille du client au serveur, ou l'inverse
 */
class FakeServer(val clock: FakeClock, val zone: ZoneId, val latency: Int = 2) : Game {
    // ------------------------------------------------------------ réglages du scénario
    var address = "play.test.fr"
    var password = "secret"
    var boost = 29f
    var waterDuration: Duration = Duration.ofMinutes(720)

    /** Le serveur est éteint pendant cette plage */
    var downtime = DailyWindow(5 * 60 + 50, 6 * 60 + 35)
    var captcha = false
    var hasHub = true

    /** Ticks avant de passer au hub depuis un serveur réservé à l'identification, null s'il n'y en a pas */
    var loginServer: Int? = null

    /** Le serveur écrit au joueur de s'identifier, et le répète. Sinon, il l'affiche là où le mod ne lit pas. */
    var asksLogin = true
    var confirmsTeleports = true
    var teleportWarmup = 10
    var refusesConnection: String? = null

    /** Lieux sur un autre serveur du réseau : le joueur y passe ce nombre de ticks après l'annonce de la téléportation */
    val remotePlaces = mutableMapOf<String, Int>()

    /** Lieux et blocs où le serveur ignore les clics */
    var closedPlaces = mutableSetOf<String>()
    val closedBlocks = mutableSetOf<Spot>()

    /** Ticks pour recevoir les blocs autour du joueur après une téléportation */
    var blocksDelay = 0

    /** Le jeu verse le seau d'eau sans attendre le serveur, comme sur un bloc ordinaire. Pas sur un vrai pot de fleurs. */
    var predictsWater = true
    var eauWorks = true
    var announcesFull = true
    var refusesHarvest = false

    /** Une station vide affiche les mêmes barreaux qu'une station où une plante pousse */
    var emptyShowsBars = false
    var growingShowsNothing = false

    /** Appelés dès que le serveur a récolté ou semé, avant que le client ne le sache */
    var afterHarvest: () -> Unit = {}
    var afterSowing: () -> Unit = {}

    val world = FakeWorld()
    val places = LinkedHashMap<String, FakePlace>()

    /** Toutes les stations, par leur pot de fleurs */
    val pots = LinkedHashMap<Spot, FakeStation>()
    val stations: List<FakeStation> get() = pots.values.toList()
    private val chests = mutableMapOf<Spot, Array<Item?>>()

    // ------------------------------------------------------------ observations
    val commands = mutableListOf<String>()
    val said = mutableListOf<String>()
    val visits = mutableListOf<String>()
    var connections = 0

    /** Objets tombés par terre : tenus par le curseur pendant une coupure, ou de trop dans l'inventaire */
    val dropped = mutableListOf<Item>()

    /** Mots de passe reçus d'un joueur déjà identifié */
    var uselessLogins = 0
        private set
    var jumps = 0
    var keysHeld = mutableSetOf<String>()
    var onMessage: (String) -> Unit = {}
    var onCommand: (String) -> Unit = {}
    var onUse: (Spot) -> Unit = {}

    // ------------------------------------------------------------ vérité du serveur
    private enum class Zone { NONE, LOGIN, HUB, FARM }

    private var zoneOfPlayer = Zone.NONE
    private var isLoggedIn = false
    private var ticksUnknown = 0
    private val farmInventory = arrayOfNulls<Item>(InventorySlots.SIZE)
    private var serverInventory = arrayOfNulls<Item>(InventorySlots.SIZE)
    private var serverCursor: Item? = null
    private var serverMenu: ServerMenu? = null
    private var serverSneaking = false
    private var serverSelected = 0
    var placeName: String? = null
        private set

    private class ServerMenu(val kind: Kind, val slots: Array<Item?>, val station: FakeStation? = null) {
        enum class Kind { STATION, CHEST, HUB }
    }

    // ------------------------------------------------------------ ce que voit le client
    private val clientInventory = arrayOfNulls<Item>(InventorySlots.SIZE)
    private var clientMenu: Array<Item?>? = null
    private var clientCursor: Item? = null

    override var link = Link.OFFLINE
        private set
    override var arrivals = 0
        private set
    override var isTransferred = false
        private set
    override var serverAddress: String? = null
        private set
    override var disconnectReason: String? = null
        private set
    override val playerName = "Fermier"
    val body = FakeBody(world)
    private var isInWorld = false
    private var look = Position(0.0, 0.0, 1.0)
    private var walking: Walk? = null
    private var isJumping = false
    private var loadingTicks = 0

    /** Yeux et regard au début du tick : c'est là que le jeu cherche le bloc visé */
    private var aim: Pair<Position, Position>? = null
    override val position: Position? get() = if (isInWorld) body.position else null
    override val eyes: Position? get() = position?.up(if (isSneaking) 1.27 else 1.62)
    override val terrain: Terrain get() = if (loadingTicks > 0) FakeWorld() else world
    override val aimedBlock: Spot?
        get() = aim?.let { (eyes, look) -> terrain.firstBlock(eyes, Position(eyes.x + look.x * REACH, eyes.y + look.y * REACH, eyes.z + look.z * REACH)) }
    override var selectedSlot = 0
        private set
    override var isSneaking = false
        private set
    override val isFlying: Boolean get() = body.isFlying
    override var isPlayerBusy = false
    val listedPlayers = mutableSetOf<String>()

    override val inventory: List<Item?> get() = clientInventory.toList()

    override val menu: Menu?
        get() = clientMenu?.let { chest ->
            object : Menu {
                override val isChest = true
                override val chestSize = chest.size
                override val slots = chest.toList() + clientInventory.slice(InventorySlots.MAIN) + clientInventory.slice(InventorySlots.HOTBAR)
                override val cursor = clientCursor
            }
        }

    override fun isPlayerListed(name: String) = name in listedPlayers

    // ------------------------------------------------------------ transport
    private class Delivery(var ticks: Int, val connection: Int, val action: () -> Unit)

    private val network = mutableListOf<Delivery>()
    private var connectionId = 0
    private var lastConnection = 0

    private fun later(ticks: Int, action: () -> Unit) {
        network.add(Delivery(ticks, connectionId, action))
    }

    private fun toServer(action: () -> Unit) = later(latency, action)
    private fun toClient(action: () -> Unit) = later(latency, action)

    fun tick() {
        stations.forEach { it.update() }
        val due = network.filter { --it.ticks < 0 }
        network.removeAll(due)
        due.filter { it.connection == connectionId }.forEach { it.action() }
        if (link != Link.OFFLINE && isDown()) kick("Le serveur redémarre")
        // Comme le plugin AuthMe : deux secondes après l'arrivée, puis toutes les cinq secondes
        if (asksLogin && link == Link.ONLINE && !isLoggedIn && ticksUnknown++ % 100 == 40) message(LOGIN_REQUEST)
        if (loadingTicks > 0) loadingTicks--
        aim = eyes?.let { it to look }
        if (isInWorld) moveBody()
    }

    private fun moveBody() {
        val flat = maxOf(hypot(look.x, look.z), 1e-6)
        body.tick(look.x / flat, look.z / flat, walking, isJumping, isSneaking)
    }

    /** Le serveur place le joueur, tourné vers un point */
    private fun put(position: Position, target: Position) {
        isInWorld = true
        body.put(position)
        lookAt(target)
        loadingTicks = blocksDelay
    }

    private fun isDown() = downtime.currentAt(clock.instant(), zone) != null

    fun message(text: String) = toClient { onMessage(text) }

    /** Remet le client en accord avec le serveur */
    private fun sync() {
        val inventory = serverInventory.copyOf()
        val menu = serverMenu?.slots?.copyOf()
        val cursor = serverCursor
        toClient {
            inventory.copyInto(clientInventory)
            clientMenu = menu
            clientCursor = cursor
        }
    }

    // ------------------------------------------------------------ préparation d'un scénario
    fun addStation(name: String, planted: Plant? = null, grownMinutes: Int = 0, bucketsToFill: Int = 8): FakeStation {
        val pot = Spot(100 + places.size * 5, FakeWorld.GROUND, 2)
        val station = addPot(pot, bucketsToFill)
        places[name] = FakePlace(Position(pot.x + 0.5, pot.y.toDouble(), 0.5), pot.potCenter, station)
        if (planted != null) {
            station.sow(planted)
            station.plantings = 0
            station.pour()
            repeat(bucketsToFill - 1) { station.pour() }
            clock.advance(Duration.ofMinutes(grownMinutes.toLong()))
            station.update()
        }
        return station
    }

    /** Une station sans home à elle */
    fun addPot(pot: Spot, bucketsToFill: Int = 8): FakeStation {
        world.put(FakeBlock.POT, pot)
        return FakeStation(this, bucketsToFill).also { pots[pot] = it }
    }

    /** Un coffre devant lequel mène un home, loin des stations */
    fun addChest(name: String, vararg items: Item, far: Boolean = true): Array<Item?> {
        val home = Position(if (far) 900.5 else 90.5, 64.0, places.size * 5 + 0.5)
        val target = home.copy(y = 65.5, z = home.z + 2)
        places[name] = FakePlace(home, target)
        return putChest(target.spot, items = items)
    }

    /** Un coffre sans home à lui. Deux blocs pour un grand coffre. */
    fun putChest(vararg spots: Spot, items: Array<out Item> = emptyArray()): Array<Item?> {
        val chest = arrayOfNulls<Item>(27 * spots.size)
        items.copyInto(chest)
        world.putChest(*spots)
        spots.forEach { chests[it] = chest }
        return chest
    }

    /** Retire un pot ou un coffre du monde */
    fun destroy(spot: Spot) {
        world.remove(spot)
        pots.remove(spot)
        chests.remove(spot)
    }

    fun addPlace(name: String, position: Position = Position(0.5, 64.0, 200.5 + places.size), target: Position = position.copy(y = 65.5, z = position.z + 5)) {
        places[name] = FakePlace(position, target)
    }

    fun give(slot: Int, item: Item?) {
        farmInventory[slot] = item
        if (zoneOfPlayer == Zone.FARM) {
            serverInventory[slot] = item
            clientInventory[slot] = item
        }
    }

    val carried: List<Item?> get() = (if (zoneOfPlayer == Zone.FARM) serverInventory else farmInventory).toList()
    val heldOnCursor: Item? get() = serverCursor
    val isAtFarm: Boolean get() = zoneOfPlayer == Zone.FARM

    // ------------------------------------------------------------ surprises
    fun kick(reason: String) {
        if (zoneOfPlayer == Zone.FARM) serverInventory.copyInto(farmInventory)
        leaveWorld()
        disconnectReason = reason
    }

    /** Le serveur ferme lui-même le menu */
    fun forceCloseMenu() {
        closeOnServer()
        sync()
    }

    /** Un menu ouvert par une commande, sans aucun clic sur un bloc */
    fun openMenuByCommand() = open(ServerMenu.Kind.CHEST, arrayOfNulls(27))

    /** @param remembers Le hub reconnaît le joueur. Sinon, il doit s'identifier à nouveau. */
    fun sendToHub(remembers: Boolean = true) = sendAway(Zone.HUB, remembers)

    /** Retour au point de départ : le serveur réservé à l'identification */
    fun sendToLoginServer() = sendAway(Zone.LOGIN, remembers = false)

    private fun sendAway(zone: Zone, remembers: Boolean) {
        closeOnServer()
        serverInventory.copyInto(farmInventory)
        transferTo(zone) { isLoggedIn = remembers }
    }

    /** Un event emmène le joueur ailleurs */
    fun startEvent(announcement: String?) {
        if (announcement != null) message(announcement)
        placeName = null
        toClient { put(Position(5000.0, 64.0, 5000.0), SPAWN) }
    }

    fun solveCaptcha() {
        captcha = false
        val map = serverInventory.indexOfFirst { it?.id == Items.FILLED_MAP }
        if (map >= 0) serverInventory[map] = null
        sync()
    }

    /** Le joueur rejoint lui-même un serveur, et sort du hub. Le serveur l'a reconnu sans lui demander son mot de passe. */
    fun joinByHand(address: String) {
        connectionId++
        link = Link.ONLINE
        serverAddress = address
        isLoggedIn = true
        if (hasHub) enter(Zone.HUB)
        enter(Zone.FARM)
        clientInventory.fill(null)
        serverInventory.copyInto(clientInventory)
    }

    fun teleportByHand(name: String) {
        command("home $name")
    }

    // ------------------------------------------------------------ actions du bot
    override fun connect(address: String) {
        connections++
        connectionId++
        disconnectReason = null
        link = Link.LOADING
        serverAddress = address
        later(10) {
            val refusal = refusesConnection ?: if (isDown()) "Connection refused" else null
            if (refusal != null) {
                kick(refusal)
            } else {
                link = Link.ONLINE
                isLoggedIn = false
                enter(if (loginServer != null) Zone.LOGIN else if (hasHub) Zone.HUB else Zone.FARM)
                sync()
            }
        }
    }

    override fun disconnect() {
        if (zoneOfPlayer == Zone.FARM) serverInventory.copyInto(farmInventory)
        leaveWorld()
        disconnectReason = null
    }

    private fun leaveWorld() {
        serverCursor?.let(dropped::add)
        connectionId++
        network.clear()
        link = Link.OFFLINE
        serverAddress = null
        zoneOfPlayer = Zone.NONE
        serverMenu = null
        serverCursor = null
        clientMenu = null
        clientCursor = null
        clientInventory.fill(null)
        isInWorld = false
        aim = null
        isSneaking = false
        serverSneaking = false
        placeName = null
    }

    private fun enter(zone: Zone) {
        arrivals++
        isTransferred = lastConnection == connectionId
        lastConnection = connectionId
        ticksUnknown = 0
        zoneOfPlayer = zone
        serverMenu = null
        serverCursor = null
        placeName = null
        put(SPAWN, SPAWN.copy(y = SPAWN.y + 1.62, z = SPAWN.z + 5))
        serverInventory = arrayOfNulls(InventorySlots.SIZE)
        when (zone) {
            Zone.HUB -> {
                serverInventory[4] = Item(Items.COMPASS, 1, 64)
                if (captcha) serverInventory[0] = Item(Items.FILLED_MAP, 1, 64)
            }
            Zone.FARM -> farmInventory.copyInto(serverInventory)
            Zone.LOGIN, Zone.NONE -> Unit
        }
    }

    private fun transferTo(zone: Zone, onArrival: () -> Unit = {}) {
        clientMenu = null
        clientInventory.fill(null)
        link = Link.LOADING
        isInWorld = false
        aim = null
        later(30) {
            link = Link.ONLINE
            enter(zone)
            onArrival()
            sync()
        }
    }

    override fun command(command: String) {
        if (link != Link.ONLINE) return
        commands.add(command)
        onCommand(command)
        toServer { run(command) }
    }

    private fun run(command: String) {
        val name = command.substringBefore(' ')
        val argument = command.substringAfter(' ', "")
        if (name == "login") {
            if (isLoggedIn) uselessLogins++
            isLoggedIn = argument == password
            message(if (isLoggedIn) "Connexion réussie" else "Mauvais mot de passe")
            if (isLoggedIn && zoneOfPlayer == Zone.LOGIN) later(loginServer ?: 0) { transferTo(Zone.HUB) }
            return
        }
        if (!isLoggedIn || captcha) return message(LOGIN_REQUEST)
        if (zoneOfPlayer != Zone.FARM) return message("Commande inconnue")
        when (name) {
            "home" -> goHome(argument)
            "eau" -> fillBuckets()
            else -> message("Commande inconnue")
        }
    }

    private fun goHome(home: String) {
        val (name, place) = places.entries.find { it.key.equals(home, ignoreCase = true) } ?: return message("Le home $home n'existe pas")
        later(teleportWarmup) {
            // Un serveur Bukkit ferme le menu du joueur qu'il téléporte, et le lui dit
            closeOnServer()
            sync()
            if (confirmsTeleports) message("Téléporté au home: $name")
            val delay = remotePlaces[name] ?: return@later arriveAt(name, place)
            later(delay) {
                serverInventory.copyInto(farmInventory)
                transferTo(Zone.FARM) { arriveAt(name, place) }
            }
        }
    }

    private fun arriveAt(name: String, place: FakePlace) {
        placeName = name
        if (place.station != null) visits.add(name)
        toClient { put(place.position, place.target) }
    }

    private fun fillBuckets() {
        val held = serverInventory[serverSelected]
        if (!eauWorks || held?.id != Items.BUCKET) return message("Aucun seau à remplir")
        serverInventory[serverSelected] = Item(Items.WATER_BUCKET, held.count, BUCKET_STACK)
        sync()
    }

    override fun say(message: String) {
        said.add(message)
    }

    override fun select(hotbarSlot: Int) {
        selectedSlot = hotbarSlot
        toServer { serverSelected = hotbarSlot }
    }

    override fun sneak(on: Boolean) {
        isSneaking = on && link == Link.ONLINE
        if (on) keysHeld.add("sneak") else keysHeld.remove("sneak")
        toServer { serverSneaking = on }
    }

    override fun walk(direction: Walk?) {
        walking = direction
        keysHeld.removeAll { it.startsWith("walk") }
        if (direction != null) keysHeld.add("walk $direction")
    }

    override fun jump(on: Boolean) {
        if (on && !isJumping) jumps++
        isJumping = on
        if (on) keysHeld.add("jump") else keysHeld.remove("jump")
    }

    override fun lookAt(point: Position) {
        val eyes = eyes ?: return
        val distance = eyes.distanceTo(point)
        if (distance > 1e-6) look = Position((point.x - eyes.x) / distance, (point.y - eyes.y) / distance, (point.z - eyes.z) / distance)
    }

    override fun releaseKeys() {
        sneak(false)
        walk(null)
        jump(false)
    }

    override fun useItem() {
        if (link != Link.ONLINE) return
        if (predictsWater && clientInventory[selectedSlot]?.id == Items.WATER_BUCKET) useWaterBucket(clientInventory, selectedSlot)
        val slot = selectedSlot
        val block = aimedBlock
        block?.let(onUse)
        toServer { useOnServer(slot, block) }
    }

    private fun useOnServer(slot: Int, block: Spot?) {
        val held = serverInventory[slot]
        when {
            zoneOfPlayer == Zone.HUB -> if (held?.id == Items.COMPASS && isLoggedIn && !captcha) {
                open(ServerMenu.Kind.HUB, arrayOfNulls<Item>(27).also { it[13] = Item(Items.NETHERITE_AXE, 1, 1) })
            }
            zoneOfPlayer != Zone.FARM -> Unit
            placeName in closedPlaces || block == null || block in closedBlocks -> sync()
            block in chests -> open(ServerMenu.Kind.CHEST, chests.getValue(block))
            block in pots -> {
                val station = pots.getValue(block)
                station.update()
                when {
                    held?.id == Items.WATER_BUCKET -> pour(station, slot)
                    serverSneaking -> plant(station, slot)
                    else -> open(ServerMenu.Kind.STATION, stationMenu(station), station)
                }
            }
            else -> useDecoration(block, slot)
        }
    }

    /** Un pot de fleurs ordinaire : la fleur en main y va, ou celle du pot revient au joueur */
    private fun useDecoration(block: Spot, slot: Int) {
        val pot = world.potAt(block)
        val held = serverInventory[slot]
        val flower = pot?.plant
        if (pot != null && !(serverSneaking && held != null)) when {
            held?.id in FLOWERS -> if (flower == null) {
                world.fillPot(block, held?.id)
                serverInventory[slot] = held?.minusOne()
            }
            flower != null -> {
                world.fillPot(block, null)
                store(serverInventory, Item(flower))
            }
        }
        sync()
    }

    private fun pour(station: FakeStation, slot: Int) {
        if (station.isFull) {
            if (announcesFull) message("§cVotre Station de Croissance est déjà pleine d'eau !")
        } else {
            station.pour()
            useWaterBucket(serverInventory, slot)
        }
        sync()
    }

    private fun plant(station: FakeStation, slot: Int) {
        val held = serverInventory[slot] ?: return sync()
        // Le nom écrit sur la graine décide de ce qui pousse
        val named = Plants.all.find { plant -> held.label.any { it.endsWith(plant.name) } }
        val plant = named ?: Plants.all.find { it.seed == held.id && it.id == plantSown } ?: return sync()
        val isAccepted = station.plant == null
        if (isAccepted) station.sow(plant)
        // Refusée, la graine reste en main, sauf une boule de neige : le jeu la lance
        if (isAccepted || held.id == Items.SNOWBALL) serverInventory[slot] = held.minusOne()
        sync()
        if (isAccepted) afterSowing()
    }

    /** Plante semée : plusieurs plantes utilisent la même graine */
    var plantSown = Plants.DEFAULT_ID

    private fun stationMenu(station: FakeStation): Array<Item?> {
        val slots = arrayOfNulls<Item>(27)
        val hasBars = if (station.plant != null) !growingShowsNothing else emptyShowsBars
        if (station.isReady) slots[13] = Item(Items.MELON) else if (hasBars) slots[13] = Item(Items.IRON_BARS)
        return slots
    }

    private fun open(kind: ServerMenu.Kind, slots: Array<Item?>, station: FakeStation? = null) {
        serverMenu = ServerMenu(kind, slots, station)
        sync()
    }

    override fun closeMenu() {
        clientMenu = null
        clientCursor = null
        toServer {
            closeOnServer()
            sync()
        }
    }

    private fun closeOnServer() {
        serverMenu = null
        // Le serveur rend au joueur ce qu'il tenait
        serverCursor?.let { held -> store(serverInventory, held) }?.let(dropped::add)
        serverCursor = null
    }

    override fun swapWithHotbar(slot: Int, hotbarSlot: Int) {
        fun swap(inventory: Array<Item?>) {
            val item = inventory[slot]
            inventory[slot] = inventory[hotbarSlot]
            inventory[hotbarSlot] = item
        }
        swap(clientInventory)
        toServer {
            swap(serverInventory)
            sync()
        }
    }

    override fun click(slot: Int, click: Click) {
        val chest = clientMenu ?: return
        clientCursor = clickSlot(chest, clientInventory, clientCursor, slot, click)
        toServer { clickOnServer(slot, click) }
    }

    private fun clickOnServer(slot: Int, click: Click) {
        val menu = serverMenu ?: return sync()
        when (menu.kind) {
            ServerMenu.Kind.CHEST -> serverCursor = clickSlot(menu.slots, serverInventory, serverCursor, slot, click)
            // Un menu de plugin refuse tous les déplacements
            ServerMenu.Kind.HUB -> if (menu.slots.getOrNull(slot)?.id == Items.NETHERITE_AXE) return transferTo(Zone.FARM)
            ServerMenu.Kind.STATION -> {
                val station = menu.station
                if (station != null && !refusesHarvest && menu.slots.getOrNull(slot)?.id == Items.MELON) {
                    station.harvest()
                    menu.slots[slot] = null
                    sync()
                    return afterHarvest()
                }
            }
        }
        sync()
    }

    companion object {
        val SPAWN = Position(0.0, 64.0, 0.0)
        const val LOGIN_REQUEST = "Connecte-toi avec /login"

        /** Distance à laquelle le joueur atteint un bloc */
        const val REACH = 4.5
        val FLOWERS = setOf("poppy", "dandelion", "wither_rose", "lily_of_the_valley")

        /** Le serveur empile aussi les seaux d'eau */
        const val BUCKET_STACK = 16

        fun buckets(count: Int) = Item(Items.BUCKET, count, BUCKET_STACK)
        fun waterBuckets(count: Int) = Item(Items.WATER_BUCKET, count, BUCKET_STACK)

        private fun Item.minusOne(): Item? = if (count > 1) copy(count = count - 1) else null

        private fun Item.stacksWith(other: Item) = id == other.id && label == other.label

        private fun useWaterBucket(inventory: Array<Item?>, slot: Int) {
            val held = inventory[slot] ?: return
            if (held.count == 1) {
                inventory[slot] = buckets(1)
            } else {
                inventory[slot] = held.minusOne()
                store(inventory, buckets(1))
            }
        }

        /** Range une pile comme le jeu : sur une pile identique, puis dans une case vide */
        private fun store(inventory: Array<Item?>, item: Item, slots: Iterable<Int> = inventory.indices): Item? {
            var left = item.count
            for (slot in slots) {
                val existing = inventory[slot] ?: continue
                if (!existing.stacksWith(item) || left == 0) continue
                val moved = minOf(left, existing.maxCount - existing.count).coerceAtLeast(0)
                inventory[slot] = existing.copy(count = existing.count + moved)
                left -= moved
            }
            if (left > 0) slots.firstOrNull { inventory[it] == null }?.let {
                inventory[it] = item.copy(count = left)
                left = 0
            }
            return if (left > 0) item.copy(count = left) else null
        }

        /** Clic dans un coffre, avec les règles du jeu. @return ce que tient le curseur après le clic */
        private fun clickSlot(chest: Array<Item?>, inventory: Array<Item?>, cursor: Item?, slot: Int, click: Click): Item? {
            val inChest = slot < chest.size
            val index = when {
                inChest -> slot
                slot < chest.size + 27 -> slot - chest.size + 9
                else -> slot - chest.size - 27
            }
            val container = if (inChest) chest else inventory
            val item = container[index]
            when (click) {
                Click.SHIFT -> {
                    if (item == null) return cursor
                    // Du coffre vers le joueur, le jeu commence par la dernière case de la barre d'objets
                    container[index] = if (inChest) store(inventory, item, (8 downTo 0) + (35 downTo 9)) else store(chest, item)
                    return cursor
                }
                Click.LEFT -> {
                    if (cursor != null && item != null && cursor.stacksWith(item)) {
                        val moved = minOf(cursor.count, item.maxCount - item.count)
                        container[index] = item.copy(count = item.count + moved)
                        return if (moved == cursor.count) null else cursor.copy(count = cursor.count - moved)
                    }
                    container[index] = cursor
                    return item
                }
                Click.RIGHT -> {
                    if (cursor == null) {
                        if (item == null) return null
                        val taken = (item.count + 1) / 2
                        container[index] = if (item.count > taken) item.copy(count = item.count - taken) else null
                        return item.copy(count = taken)
                    }
                    if (item != null && (!item.stacksWith(cursor) || item.count >= item.maxCount)) {
                        if (item.stacksWith(cursor)) return cursor
                        container[index] = cursor
                        return item
                    }
                    container[index] = cursor.copy(count = (item?.count ?: 0) + 1)
                    return cursor.minusOne()
                }
            }
        }
    }
}
