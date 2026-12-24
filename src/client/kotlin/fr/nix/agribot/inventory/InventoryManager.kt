package fr.nix.agribot.inventory

import fr.nix.agribot.bucket.BucketStack
import fr.nix.agribot.config.AgriConfig
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.screen.ingame.HandledScreen
import net.minecraft.item.Item
import net.minecraft.item.ItemStack
import net.minecraft.item.Items
import net.minecraft.screen.GenericContainerScreenHandler
import net.minecraft.screen.ScreenHandler
import org.slf4j.LoggerFactory
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Donnees d'un slot contenant des seaux.
 */
data class BucketSlotInfo(
    val slotIndex: Int,
    val count: Int,
    val isFull: Boolean  // true = seaux d'eau, false = seaux vides
)

/**
 * Gestionnaire d'inventaire pour la hotbar.
 * Optimise avec cache pour eviter les scans repetes de la hotbar.
 */
object InventoryManager {
    private val logger = LoggerFactory.getLogger("agribot")

    private val client: MinecraftClient
        get() = MinecraftClient.getInstance()

    // === CACHE HOTBAR ===
    // Le cache est invalide a chaque tick pour garantir la fraicheur des donnees
    // tout en evitant les scans multiples dans le meme tick

    private var cacheTickId: Long = -1
    private var cachedWaterBucketSlots: List<BucketSlotInfo> = emptyList()
    private var cachedEmptyBucketSlots: List<BucketSlotInfo> = emptyList()
    private var cachedWaterBucketCount: Int = 0
    private var cachedEmptyBucketCount: Int = 0

    // Compteur de tick global pour invalider le cache
    private var globalTickCounter: Long = 0

    /**
     * Doit etre appele une fois par tick pour permettre l'invalidation du cache.
     * Appele automatiquement par BotCore.
     */
    fun onTick() {
        globalTickCounter++
    }

    /**
     * Scanne la hotbar une seule fois par tick et met en cache les resultats.
     */
    private fun ensureCacheValid() {
        if (cacheTickId == globalTickCounter) return // Cache valide

        // Invalider et rescanner
        cacheTickId = globalTickCounter

        val player = client.player
        if (player == null) {
            cachedWaterBucketSlots = emptyList()
            cachedEmptyBucketSlots = emptyList()
            cachedWaterBucketCount = 0
            cachedEmptyBucketCount = 0
            return
        }

        // Scan unique de la hotbar
        val waterSlots = mutableListOf<BucketSlotInfo>()
        val emptySlots = mutableListOf<BucketSlotInfo>()
        var waterCount = 0
        var emptyCount = 0

        for (i in 0..8) {
            val stack = player.inventory.getStack(i)
            when (stack.item) {
                Items.WATER_BUCKET -> {
                    waterSlots.add(BucketSlotInfo(i, stack.count, isFull = true))
                    waterCount += stack.count
                }
                Items.BUCKET -> {
                    emptySlots.add(BucketSlotInfo(i, stack.count, isFull = false))
                    emptyCount += stack.count
                }
            }
        }

        cachedWaterBucketSlots = waterSlots
        cachedEmptyBucketSlots = emptySlots
        cachedWaterBucketCount = waterCount
        cachedEmptyBucketCount = emptyCount
    }

    /**
     * Mapping des types de graines vers les items Minecraft.
     */
    private val seedTypeToItem: Map<String, Item> = mapOf(
        "wheat_seeds" to Items.WHEAT_SEEDS,
        "pumpkin_seeds" to Items.PUMPKIN_SEEDS,
        "melon_seeds" to Items.MELON_SEEDS,
        "beetroot_seeds" to Items.BEETROOT_SEEDS,
        "blue_dye" to Items.BLUE_DYE,
        "green_dye" to Items.GREEN_DYE,
        "sunflower" to Items.SUNFLOWER,
        "lily_of_the_valley" to Items.LILY_OF_THE_VALLEY,
        "blaze_powder" to Items.BLAZE_POWDER,
        "wither_rose" to Items.WITHER_ROSE,
        "snowball" to Items.SNOWBALL,
        "chorus_fruit" to Items.CHORUS_FRUIT
    )

    /**
     * Selectionne un slot de la hotbar (0-8).
     * @param slot Numero du slot (0 = premier slot, 8 = dernier)
     */
    fun selectSlot(slot: Int) {
        val player = client.player ?: return

        if (slot in 0..8) {
            player.inventory.selectedSlot = slot
            logger.debug("Slot selectionne: ${slot + 1}")
        } else {
            logger.warn("Slot invalide: $slot (doit etre entre 0 et 8)")
        }
    }

    /**
     * Recupere le slot actuellement selectionne (0-8).
     */
    fun getSelectedSlot(): Int {
        return client.player?.inventory?.selectedSlot ?: 0
    }

    /**
     * Verifie si le slot actuel contient un seau d'eau.
     */
    fun isHoldingWaterBucket(): Boolean {
        val player = client.player ?: return false
        val heldItem = player.inventory.mainHandStack
        return heldItem.item == Items.WATER_BUCKET
    }

    /**
     * Verifie si le slot actuel contient un seau vide.
     */
    fun isHoldingEmptyBucket(): Boolean {
        val player = client.player ?: return false
        val heldItem = player.inventory.mainHandStack
        return heldItem.item == Items.BUCKET
    }

    /**
     * Verifie si le slot actuel contient un seau (plein ou vide).
     */
    fun isHoldingAnyBucket(): Boolean {
        return isHoldingWaterBucket() || isHoldingEmptyBucket()
    }

    /**
     * Trouve tous les slots contenant des seaux d'eau dans la hotbar.
     * Optimise: utilise le cache hotbar.
     * @return Liste des slots avec seaux d'eau (tries par index)
     */
    fun findWaterBucketSlots(): List<BucketSlotInfo> {
        ensureCacheValid()
        return cachedWaterBucketSlots
    }

    /**
     * Trouve tous les slots contenant des seaux vides dans la hotbar.
     * Optimise: utilise le cache hotbar.
     * @return Liste des slots avec seaux vides (tries par index)
     */
    fun findEmptyBucketSlots(): List<BucketSlotInfo> {
        ensureCacheValid()
        return cachedEmptyBucketSlots
    }

    /**
     * Trouve tous les slots contenant des seaux (pleins ou vides) dans la hotbar.
     * Optimise: utilise le cache hotbar.
     * @return Liste des slots avec seaux (tries par index)
     */
    fun findAllBucketSlots(): List<BucketSlotInfo> {
        ensureCacheValid()
        return cachedWaterBucketSlots + cachedEmptyBucketSlots
    }

    /**
     * Trouve le premier slot contenant un seau d'eau et le selectionne.
     * @return true si un slot a ete trouve et selectionne, false sinon
     */
    fun selectFirstWaterBucketSlot(): Boolean {
        val slots = findWaterBucketSlots()
        if (slots.isNotEmpty()) {
            selectSlot(slots.first().slotIndex)
            logger.info("Slot seau d'eau selectionne: ${slots.first().slotIndex + 1}")
            return true
        }
        logger.warn("Aucun seau d'eau trouve dans la hotbar")
        return false
    }

    /**
     * Trouve le premier slot contenant un seau vide et le selectionne.
     * @return true si un slot a ete trouve et selectionne, false sinon
     */
    fun selectFirstEmptyBucketSlot(): Boolean {
        val slots = findEmptyBucketSlots()
        if (slots.isNotEmpty()) {
            selectSlot(slots.first().slotIndex)
            logger.info("Slot seau vide selectionne: ${slots.first().slotIndex + 1}")
            return true
        }
        logger.warn("Aucun seau vide trouve dans la hotbar")
        return false
    }

    /**
     * Compte le nombre total de seaux d'eau dans la hotbar.
     * Optimise: utilise le cache hotbar.
     */
    fun countWaterBucketsInHotbar(): Int {
        ensureCacheValid()
        return cachedWaterBucketCount
    }

    /**
     * Compte le nombre total de seaux vides dans la hotbar.
     * Optimise: utilise le cache hotbar.
     */
    fun countEmptyBucketsInHotbar(): Int {
        ensureCacheValid()
        return cachedEmptyBucketCount
    }

    /**
     * Compte le nombre total de seaux (pleins + vides) dans la hotbar.
     * Optimise: utilise le cache hotbar.
     */
    fun countAllBucketsInHotbar(): Int {
        ensureCacheValid()
        return cachedWaterBucketCount + cachedEmptyBucketCount
    }

    /**
     * Compte le nombre total de seaux (pleins + vides) dans l'inventaire COMPLET.
     * Inclut la hotbar (0-8) ET l'inventaire principal (9-35).
     * Utilise pour verifier la limite de 16 seaux max.
     */
    fun countAllBucketsInFullInventory(): Int {
        val player = client.player ?: return 0
        var count = 0

        // Hotbar (0-8)
        for (i in 0..8) {
            val stack = player.inventory.getStack(i)
            if (stack.item == Items.WATER_BUCKET || stack.item == Items.BUCKET) {
                count += stack.count
            }
        }

        // Inventaire principal (9-35)
        for (i in 9..35) {
            val stack = player.inventory.getStack(i)
            if (stack.item == Items.WATER_BUCKET || stack.item == Items.BUCKET) {
                count += stack.count
            }
        }

        return count
    }

    /**
     * Verifie si le joueur est accroupi.
     */
    fun isSneaking(): Boolean {
        return client.player?.isSneaking ?: false
    }

    /**
     * Recupere le nom de l'item en main.
     */
    fun getHeldItemName(): String {
        val player = client.player ?: return "none"
        val heldItem = player.inventory.mainHandStack
        return heldItem.item.toString()
    }

    /**
     * Recupere le nombre d'items dans le slot actuel.
     */
    fun getHeldItemCount(): Int {
        val player = client.player ?: return 0
        return player.inventory.mainHandStack.count
    }

    /**
     * Trouve le premier slot contenant le type de graine specifie.
     * @param seedType Type de graine a chercher (ex: "wheat_seeds")
     * @return Index du slot (0-8), ou -1 si aucun slot trouve
     */
    fun findSeedsSlot(seedType: String): Int {
        val player = client.player ?: return -1
        val targetItem = seedTypeToItem[seedType]

        if (targetItem == null) {
            logger.warn("Type de graine inconnu: $seedType")
            return -1
        }

        for (i in 0..8) {
            val stack = player.inventory.getStack(i)
            if (!stack.isEmpty && stack.item == targetItem) {
                logger.debug("Graines ($seedType) trouvees dans le slot ${i + 1}")
                return i
            }
        }

        logger.warn("Aucun slot avec graines ($seedType) trouve dans la hotbar")
        return -1
    }

    /**
     * Selectionne le slot contenant les graines pour la plante selectionnee.
     * Utilise le type de graine configure dans PlantData.
     * @return true si un slot a ete trouve et selectionne, false sinon
     */
    fun selectSeedsSlotAuto(): Boolean {
        val config = AgriConfig.get()
        val plantData = config.getSelectedPlantData()

        if (plantData == null) {
            logger.warn("Aucune plante selectionnee ou plante inconnue: ${config.selectedPlant}")
            return false
        }

        val seedType = plantData.seedType
        val slotIndex = findSeedsSlot(seedType)

        if (slotIndex >= 0) {
            selectSlot(slotIndex)
            logger.info("Slot graines ($seedType) selectionne: ${slotIndex + 1} pour ${config.selectedPlant}")
            return true
        }

        logger.warn("Impossible de trouver les graines ($seedType) pour ${config.selectedPlant} dans la hotbar")
        return false
    }

    /**
     * Trouve le slot contenant un bloc de melon dans le menu ouvert.
     * Utile pour detecter les fruits a recolter dans une station.
     * @return Index du slot dans le menu, ou -1 si aucun melon trouve
     */
    fun findMelonSlotInMenu(): Int = findItemSlotInMenu(Items.MELON, "bloc de melon")

    // ==================== LECTURE DU MENU OUVERT ====================

    /**
     * Lit le menu ouvert sur le thread du jeu et retourne le resultat.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @param what Ce qui est cherche (pour les logs)
     * @param default Valeur retournee si aucun menu n'est ouvert ou en cas d'erreur
     */
    private fun <T> readOpenMenu(what: String, default: T, read: (ScreenHandler) -> T): T {
        val future = CompletableFuture<T>()

        client.execute {
            val handler = (client.currentScreen as? HandledScreen<*>)?.screenHandler
            try {
                future.complete(if (handler == null) default else read(handler))
            } catch (e: Exception) {
                future.completeExceptionally(e)
            }
        }

        return try {
            future.get(5, TimeUnit.SECONDS)
        } catch (e: Exception) {
            logger.error("Erreur lors de la lecture du menu ($what): ${e.message}")
            default
        }
    }

    /**
     * Cherche le premier slot du menu ouvert qui correspond au test.
     * @param slots Slots a parcourir, dans l'ordre
     * @return Index du slot dans le menu, ou -1 si aucun trouve
     */
    private fun findSlotInMenu(what: String, slots: (ScreenHandler) -> Iterable<Int>, matches: (ItemStack) -> Boolean): Int {
        return readOpenMenu(what, -1) { handler ->
            slots(handler).firstOrNull { matches(handler.slots[it].stack) } ?: -1
        }
    }

    /** Cherche un item dans tous les slots du menu ouvert, -1 si absent */
    private fun findItemSlotInMenu(item: Item, what: String): Int {
        val slot = findSlotInMenu(what, { it.slots.indices }) { it.item == item }
        logger.debug("Recherche $what dans le menu: slot $slot")
        return slot
    }

    /** Taille du coffre dans le menu: 27 (simple) ou 54 (double) */
    private fun chestSize(handler: ScreenHandler): Int =
        if (handler is GenericContainerScreenHandler) handler.rows * 9 else 27

    /** Slots du coffre (sans l'inventaire du joueur) */
    private fun chestSlots(handler: ScreenHandler): List<Int> =
        (0 until minOf(chestSize(handler), handler.slots.size)).toList()

    /** Slots du joueur dans le menu du coffre: inventaire principal (27 slots) puis hotbar (9 slots) */
    private fun playerSlots(handler: ScreenHandler): List<Int> =
        (chestSize(handler) until handler.slots.size).toList()

    /** Slots de la hotbar dans le menu du coffre */
    private fun hotbarSlots(handler: ScreenHandler): List<Int> = playerSlots(handler).drop(27).take(9)

    private fun isBucket(stack: ItemStack): Boolean =
        stack.item == Items.WATER_BUCKET || stack.item == Items.BUCKET

    /**
     * Trouve toutes les piles de seaux de l'inventaire du joueur quand le coffre est ouvert.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     */
    fun findBucketStacksInChestMenu(): List<BucketStack> = readOpenMenu("seaux de l'inventaire", emptyList()) { handler ->
        playerSlots(handler)
            .filter { isBucket(handler.slots[it].stack) }
            .map { BucketStack(it, handler.slots[it].stack.count) }
    }

    /**
     * Trouve le premier slot vide dans le coffre.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Index du premier slot vide, ou -1 si aucun slot vide
     */
    fun findEmptySlotInChest(): Int = findSlotInMenu("slot vide dans le coffre", ::chestSlots) { it.isEmpty }

    /**
     * Trouve le premier stack de seaux dans l'inventaire joueur quand le coffre est ouvert.
     * Retourne les informations sur le slot, le nombre de seaux, et la taille du coffre.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return La pile (slot et quantite) ou null si aucun seau trouve
     */
    fun findBucketStackInChestMenu(): BucketStack? = findBucketStacksInChestMenu().firstOrNull()

    /**
     * Compte le nombre total de seaux dans l'inventaire du joueur quand le coffre est ouvert.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Nombre total de seaux (pleins + vides) dans l'inventaire joueur
     */
    fun countBucketsInPlayerInventoryInChestMenu(): Int = findBucketStacksInChestMenu().sumOf { it.count }

    /**
     * Trouve tous les slots contenant des seaux (pleins ou vides) dans le menu du coffre ouvert.
     * Retourne les slots de l'inventaire du joueur (pas ceux du coffre).
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Liste des index de slots contenant des seaux dans le menu
     */
    fun findBucketSlotsInChestMenu(): List<Int> = findBucketStacksInChestMenu().map { it.slotIndex }

    /**
     * Trouve tous les slots contenant des seaux dans le coffre (pas l'inventaire joueur).
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Liste des index de slots contenant des seaux dans le coffre
     */
    fun findBucketSlotsInChest(): List<Int> = readOpenMenu("seaux du coffre", emptyList()) { handler ->
        chestSlots(handler).filter { isBucket(handler.slots[it].stack) }
    }

    /**
     * Trouve le slot contenant des barreaux de fer dans le menu ouvert.
     * Si les barreaux de fer sont presents sans melon, cela indique qu'il n'y a pas de pousse.
     * @return Index du slot dans le menu, ou -1 si aucun barreau de fer trouve
     */
    fun findIronBarsSlotInMenu(): Int = findItemSlotInMenu(Items.IRON_BARS, "barreaux de fer")

    // ==================== METHODES POUR LA CONNEXION AUTOMATIQUE ====================

    /**
     * Trouve le slot contenant une boussole dans la hotbar.
     * @return Index du slot (0-8), ou -1 si aucune boussole trouvee
     */
    fun findCompassSlotInHotbar(): Int {
        val player = client.player ?: return -1

        for (i in 0..8) {
            val stack = player.inventory.getStack(i)
            if (!stack.isEmpty && stack.item == Items.COMPASS) {
                logger.debug("Boussole trouvee dans le slot ${i + 1}")
                return i
            }
        }

        logger.debug("Aucune boussole trouvee dans la hotbar")
        return -1
    }

    /**
     * Verifie si le joueur a une boussole dans la hotbar.
     */
    fun hasCompassInHotbar(): Boolean {
        return findCompassSlotInHotbar() >= 0
    }

    /**
     * Selectionne la boussole dans la hotbar.
     * @return true si la boussole a ete selectionnee, false sinon
     */
    fun selectCompass(): Boolean {
        val slot = findCompassSlotInHotbar()
        if (slot >= 0) {
            selectSlot(slot)
            logger.info("Boussole selectionnee (slot ${slot + 1})")
            return true
        }
        logger.warn("Impossible de selectionner la boussole: non trouvee")
        return false
    }

    /**
     * Trouve le slot contenant une hache en netherite dans le menu ouvert.
     * Utilise pour detecter l'option de connexion au serveur de jeu.
     * @return Index du slot dans le menu, ou -1 si aucune hache trouvee
     */
    fun findNetheriteAxeSlotInMenu(): Int = findItemSlotInMenu(Items.NETHERITE_AXE, "hache en netherite")

    /**
     * Trouve le premier slot contenant des seaux dans le coffre.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Index du premier slot avec des seaux, ou -1 si aucun trouve
     */
    fun findFirstBucketSlotInChest(): Int = findSlotInMenu("premier seau du coffre", ::chestSlots, ::isBucket)

    /**
     * Verifie si le curseur (items tenus par la souris) est vide.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return true si le curseur est vide, false sinon
     */
    fun isCursorEmpty(): Boolean = readOpenMenu("curseur", true) { it.cursorStack.isEmpty }

    /**
     * Trouve un slot vide dans l'inventaire du joueur quand un coffre est ouvert.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Index du slot vide dans le menu, ou -1 si aucun trouve
     */
    fun findEmptySlotInPlayerInventory(): Int =
        findSlotInMenu("slot vide de l'inventaire", ::playerSlots) { it.isEmpty }

    /**
     * Trouve un slot dans la HOTBAR pour y deposer des seaux.
     * Les seaux doivent toujours etre dans la hotbar pour etre comptes par le bot.
     * Priorite: 1) Slot avec seaux existants dans la hotbar (pour empiler)
     *           2) Slot vide dans la hotbar
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Index du slot dans le menu, ou -1 si hotbar pleine
     */
    fun findBucketSlotWithSpaceInPlayerInventory(): Int {
        val stackable = findSlotInMenu("pile de seaux de la hotbar", ::hotbarSlots) { isBucket(it) && it.count < 16 }
        if (stackable >= 0) return stackable

        val empty = findSlotInMenu("slot vide de la hotbar", ::hotbarSlots) { it.isEmpty }
        if (empty < 0) logger.warn("Hotbar pleine - impossible de deposer les seaux")
        return empty
    }

    /**
     * Verifie si le joueur a une carte dans l'inventaire.
     * Une carte presente apres /login indique un captcha.
     * @return true si une carte est presente
     */
    fun hasMapInInventory(): Boolean {
        val player = client.player ?: return false

        // Verifier la hotbar
        for (i in 0..8) {
            val stack = player.inventory.getStack(i)
            if (!stack.isEmpty && stack.item == Items.FILLED_MAP) {
                logger.debug("Carte trouvee dans la hotbar (slot ${i + 1})")
                return true
            }
        }

        // Verifier l'inventaire principal
        for (i in 9..35) {
            val stack = player.inventory.getStack(i)
            if (!stack.isEmpty && stack.item == Items.FILLED_MAP) {
                logger.debug("Carte trouvee dans l'inventaire (slot $i)")
                return true
            }
        }

        return false
    }

    // ==================== METHODES POUR LA GESTION DES GRAINES ====================

    /**
     * Compte le nombre total de graines du type specifie dans la hotbar.
     * @param seedType Type de graine a chercher (ex: "wheat_seeds")
     * @return Nombre total de graines dans la hotbar
     */
    fun countSeedsInHotbar(seedType: String): Int {
        val player = client.player ?: return 0
        val targetItem = seedTypeToItem[seedType] ?: return 0

        var count = 0
        for (i in 0..8) {
            val stack = player.inventory.getStack(i)
            if (!stack.isEmpty && stack.item == targetItem) {
                count += stack.count
            }
        }
        return count
    }

    /**
     * Compte le nombre total de graines du type specifie dans tout l'inventaire.
     * @param seedType Type de graine a chercher (ex: "wheat_seeds")
     * @return Nombre total de graines (hotbar + inventaire principal)
     */
    fun countSeedsInInventory(seedType: String): Int {
        val player = client.player ?: return 0
        val targetItem = seedTypeToItem[seedType] ?: return 0

        var count = 0
        // Hotbar (0-8) + Inventaire principal (9-35)
        for (i in 0..35) {
            val stack = player.inventory.getStack(i)
            if (!stack.isEmpty && stack.item == targetItem) {
                count += stack.count
            }
        }
        return count
    }

    /**
     * Verifie si le joueur a des graines du type specifie.
     * @param seedType Type de graine a chercher (ex: "wheat_seeds")
     * @return true si au moins une graine est presente
     */
    fun hasSeeds(seedType: String): Boolean {
        return countSeedsInInventory(seedType) > 0
    }

    /**
     * Verifie si le joueur a des graines dans la hotbar.
     * @param seedType Type de graine a chercher (ex: "wheat_seeds")
     * @return true si au moins une graine est presente dans la hotbar
     */
    fun hasSeedsInHotbar(seedType: String): Boolean {
        return countSeedsInHotbar(seedType) > 0
    }

    /**
     * Trouve le premier slot contenant des graines dans le coffre (pas l'inventaire joueur).
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @param seedType Type de graine a chercher
     * @return Index du premier slot avec des graines, ou -1 si aucune trouvee
     */
    fun findSeedsSlotInChest(seedType: String): Int {
        val targetItem = seedTypeToItem[seedType] ?: run {
            logger.warn("Type de graine inconnu: $seedType")
            return -1
        }
        return findSlotInMenu("graines du coffre", ::chestSlots) { it.item == targetItem }
    }

    /**
     * Trouve le dernier slot libre dans la hotbar pour y placer des graines.
     * Recherche depuis la fin de la hotbar (slot 8) vers le debut.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Index du dernier slot vide dans la hotbar (menu coffre), ou -1 si hotbar pleine
     */
    fun findLastEmptySlotInHotbarForSeeds(): Int {
        val slot = findSlotInMenu("dernier slot vide de la hotbar", { hotbarSlots(it).reversed() }) { it.isEmpty }
        if (slot < 0) logger.warn("Hotbar pleine - impossible de placer des graines")
        return slot
    }

    /**
     * Trouve un slot vide dans l'inventaire principal (pas la hotbar) pour y placer des graines.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @return Index du slot vide dans l'inventaire (menu coffre), ou -1 si inventaire plein
     */
    fun findEmptySlotInMainInventoryForSeeds(): Int {
        val slot = findSlotInMenu("slot vide de l'inventaire principal", { playerSlots(it).take(27) }) { it.isEmpty }
        if (slot < 0) logger.warn("Inventaire principal plein")
        return slot
    }

    /**
     * Compte le nombre de graines d'un type dans l'inventaire joueur quand un coffre est ouvert.
     * Thread-safe: peut etre appele depuis n'importe quel thread.
     * @param seedType Type de graine a compter
     * @return Nombre total de graines dans l'inventaire joueur
     */
    fun countSeedsInPlayerInventoryInChestMenu(seedType: String): Int {
        val targetItem = seedTypeToItem[seedType] ?: return 0
        return readOpenMenu("graines de l'inventaire", 0) { handler ->
            playerSlots(handler).map { handler.slots[it].stack }.filter { it.item == targetItem }.sumOf { it.count }
        }
    }
}
