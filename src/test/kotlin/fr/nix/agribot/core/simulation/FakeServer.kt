package fr.nix.agribot.core.simulation

import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.InventorySlots
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.game.Menu
import fr.nix.agribot.core.game.Position
import fr.nix.agribot.core.game.Walk
import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.time.DailyWindow
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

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

/** Lieu atteint avec /home. */
class FakePlace(val position: Position, val station: FakeStation? = null, val chest: Array<Item?>? = null)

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
    var confirmsTeleports = true
    var teleportWarmup = 10
    var refusesConnection: String? = null

    /** Lieux sur un autre serveur du réseau : le joueur y passe ce nombre de ticks après l'annonce de la téléportation */
    val remotePlaces = mutableMapOf<String, Int>()

    /** Raison de refuser d'ouvrir le menu d'un lieu */
    var closedPlaces = mutableSetOf<String>()
    var eauWorks = true
    var announcesFull = true
    var refusesHarvest = false

    /** Une station vide affiche les mêmes barreaux qu'une station où une plante pousse */
    var emptyShowsBars = false
    var growingShowsNothing = false

    /** Appelés dès que le serveur a récolté ou semé, avant que le client ne le sache */
    var afterHarvest: () -> Unit = {}
    var afterSowing: () -> Unit = {}

    val places = LinkedHashMap<String, FakePlace>()
    val stations: List<FakeStation> get() = places.values.mapNotNull { it.station }

    // ------------------------------------------------------------ observations
    val commands = mutableListOf<String>()
    val said = mutableListOf<String>()
    val visits = mutableListOf<String>()
    var connections = 0
    var keysHeld = mutableSetOf<String>()
    var onMessage: (String) -> Unit = {}

    // ------------------------------------------------------------ vérité du serveur
    private enum class Zone { NONE, LOGIN, HUB, FARM }

    private var zoneOfPlayer = Zone.NONE
    private var isLoggedIn = false
    private val farmInventory = arrayOfNulls<Item>(InventorySlots.SIZE)
    private var serverInventory = arrayOfNulls<Item>(InventorySlots.SIZE)
    private var serverCursor: Item? = null
    private var serverMenu: ServerMenu? = null
    private var serverSneaking = false
    private var serverSelected = 0
    var placeName: String? = null
        private set
    private var serverPosition = SPAWN

    private class ServerMenu(val kind: Kind, val slots: Array<Item?>) {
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
    override var serverAddress: String? = null
        private set
    override var disconnectReason: String? = null
        private set
    override val playerName = "Fermier"
    override var position: Position? = null
        private set
    override var selectedSlot = 0
        private set
    override var isSneaking = false
        private set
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
        val station = FakeStation(this, bucketsToFill)
        places[name] = FakePlace(Position(100.0 + places.size * 5, 64.0, 0.0), station = station)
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

    fun addChest(name: String, vararg items: Item, far: Boolean = true): Array<Item?> {
        val chest = arrayOfNulls<Item>(27)
        items.forEachIndexed { index, item -> chest[index] = item }
        places[name] = FakePlace(Position(if (far) 900.0 else 90.0, 64.0, places.size * 5.0), chest = chest)
        return chest
    }

    fun addPlace(name: String) {
        places[name] = FakePlace(Position(0.0, 64.0, 200.0 + places.size))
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

    fun sendToHub() {
        serverInventory.copyInto(farmInventory)
        transferTo(Zone.HUB)
    }

    /** Un event emmène le joueur ailleurs */
    fun startEvent(announcement: String?) {
        if (announcement != null) message(announcement)
        serverPosition = Position(5000.0, 80.0, 5000.0)
        placeName = null
        toClient { position = serverPosition }
    }

    fun solveCaptcha() {
        captcha = false
        val map = serverInventory.indexOfFirst { it?.id == Items.FILLED_MAP }
        if (map >= 0) serverInventory[map] = null
        sync()
    }

    /** Le joueur rejoint lui-même un serveur, déjà identifié et sorti du hub */
    fun joinByHand(address: String) {
        connectionId++
        link = Link.ONLINE
        serverAddress = address
        isLoggedIn = true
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
        position = null
        isSneaking = false
        serverSneaking = false
        placeName = null
    }

    private fun enter(zone: Zone) {
        arrivals++
        zoneOfPlayer = zone
        serverMenu = null
        serverCursor = null
        placeName = null
        serverPosition = SPAWN
        position = SPAWN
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
        position = null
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
        toServer { run(command) }
    }

    private fun run(command: String) {
        val name = command.substringBefore(' ')
        val argument = command.substringAfter(' ', "")
        if (name == "login") {
            isLoggedIn = argument == password
            message(if (isLoggedIn) "Connexion réussie" else "Mauvais mot de passe")
            if (isLoggedIn && zoneOfPlayer == Zone.LOGIN) later(loginServer ?: 0) { transferTo(Zone.HUB) }
            return
        }
        if (!isLoggedIn || captcha) return message("Connecte-toi avec /login")
        if (zoneOfPlayer != Zone.FARM) return message("Commande inconnue")
        when (name) {
            "home" -> goHome(argument)
            "eau" -> fillBuckets()
            else -> message("Commande inconnue")
        }
    }

    private fun goHome(name: String) {
        val place = places[name] ?: return message("Le home $name n'existe pas")
        later(teleportWarmup) {
            closeOnServer()
            if (confirmsTeleports) message("Téléporté au home: $name")
            val delay = remotePlaces[name] ?: return@later arriveAt(name, place)
            later(delay) {
                serverInventory.copyInto(farmInventory)
                transferTo(Zone.FARM) { arriveAt(name, place) }
            }
        }
    }

    private fun arriveAt(name: String, place: FakePlace) {
        serverPosition = place.position
        placeName = name
        if (place.station != null) visits.add(name)
        toClient { position = place.position }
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
        keysHeld.removeAll { it.startsWith("walk") }
        if (direction != null) keysHeld.add("walk $direction")
    }

    override fun releaseKeys() {
        sneak(false)
        walk(null)
    }

    override fun useItem() {
        if (link != Link.ONLINE) return
        // Le client vide le seau sans attendre la réponse du serveur
        if (clientInventory[selectedSlot]?.id == Items.WATER_BUCKET) useWaterBucket(clientInventory, selectedSlot)
        val slot = selectedSlot
        toServer { useOnServer(slot) }
    }

    private fun useOnServer(slot: Int) {
        val held = serverInventory[slot]
        when {
            zoneOfPlayer == Zone.HUB -> if (held?.id == Items.COMPASS && isLoggedIn && !captcha) {
                open(ServerMenu.Kind.HUB, arrayOfNulls<Item>(27).also { it[13] = Item(Items.NETHERITE_AXE, 1, 1) })
            }
            zoneOfPlayer != Zone.FARM -> Unit
            placeName in closedPlaces -> sync()
            else -> {
                val place = places[placeName] ?: return sync()
                place.chest?.let { return open(ServerMenu.Kind.CHEST, it) }
                val station = place.station ?: return sync()
                station.update()
                when {
                    held?.id == Items.WATER_BUCKET -> pour(station, slot)
                    serverSneaking -> plant(station, slot)
                    else -> open(ServerMenu.Kind.STATION, stationMenu(station))
                }
            }
        }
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
        val held = serverInventory[slot]
        val plant = Plants.all.find { it.seed == held?.id && it.id == plantSown } ?: return sync()
        if (held == null) return sync()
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

    private fun open(kind: ServerMenu.Kind, slots: Array<Item?>) {
        serverMenu = ServerMenu(kind, slots)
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
        serverCursor?.let { held -> store(serverInventory, held) }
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
                val station = places[placeName]?.station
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

        /** Le serveur empile aussi les seaux d'eau */
        const val BUCKET_STACK = 16

        fun buckets(count: Int) = Item(Items.BUCKET, count, BUCKET_STACK)
        fun waterBuckets(count: Int) = Item(Items.WATER_BUCKET, count, BUCKET_STACK)

        private fun Item.minusOne(): Item? = if (count > 1) copy(count = count - 1) else null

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
                if (existing.id != item.id || left == 0) continue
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
                    if (cursor != null && item != null && cursor.id == item.id) {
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
                    if (item != null && (item.id != cursor.id || item.count >= item.maxCount)) {
                        if (item.id == cursor.id) return cursor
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
