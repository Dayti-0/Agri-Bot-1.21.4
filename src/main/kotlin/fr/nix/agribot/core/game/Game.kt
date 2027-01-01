package fr.nix.agribot.core.game

/** État de la connexion à un serveur. */
enum class Link {
    /** Aucune connexion */
    OFFLINE,

    /** Connexion ou changement de serveur en cours : le joueur n'existe pas encore */
    LOADING,

    /** Le joueur est dans un monde */
    ONLINE,
}

/** Façon de cliquer sur une case d'un menu. */
enum class Click { LEFT, RIGHT, SHIFT }

enum class Walk { FORWARD, BACKWARD }

/**
 * Menu ouvert à l'écran.
 * Ses cases sont celles du coffre, puis les 27 cases de l'inventaire, puis les 9 de la barre d'objets.
 */
interface Menu {
    /** Menu de type coffre, le seul que le bot sait utiliser */
    val isChest: Boolean

    /** Nombre de cases du coffre */
    val chestSize: Int

    val slots: List<Item?>

    /** Pile tenue par le curseur */
    val cursor: Item?

    /** Cases du coffre, sans celles du joueur */
    val chest: List<Item?> get() = slots.subList(0, chestSize)

    /** Numéro dans ce menu d'une case de l'inventaire du joueur */
    fun slotOfInventory(slot: Int): Int =
        if (slot in InventorySlots.HOTBAR) chestSize + InventorySlots.MAIN.count() + slot
        else chestSize + slot - InventorySlots.MAIN.first
}

/**
 * Le jeu, tel que le bot le voit et le commande.
 *
 * C'est la seule frontière entre la logique du mod et Minecraft : le vrai jeu en est une version,
 * le serveur simulé des tests en est une autre. Une action impossible sur le moment est ignorée.
 */
interface Game {
    val link: Link

    /** Nombre d'arrivées sur un serveur : il augmente à chaque connexion et à chaque transfert vers un autre serveur */
    val arrivals: Int

    /** Le joueur vient d'un autre serveur du même réseau : sa connexion n'a pas été coupée entre les deux */
    val isTransferred: Boolean

    /** Adresse du serveur actuel, null en solo ou hors ligne */
    val serverAddress: String?

    /** Texte de l'écran de déconnexion, null s'il n'est pas affiché */
    val disconnectReason: String?

    /** Nom du compte connecté */
    val playerName: String
    val position: Position?

    /** Yeux du joueur, plus bas quand il est accroupi */
    val eyes: Position?

    /** Bloc visé, celui qui reçoit le clic droit. Il change un tick après [lookAt] ou un déplacement. */
    val aimedBlock: Spot?
    val terrain: Terrain

    /** Les 36 cases du joueur, null pour une case vide. Voir [InventorySlots]. */
    val inventory: List<Item?>
    val selectedSlot: Int
    val isSneaking: Boolean

    /** Certains serveurs laissent voler leurs joueurs. Se poser au sol arrête le vol. */
    val isFlying: Boolean

    /** Menu ouvert, null s'il n'y en a pas */
    val menu: Menu?

    /** Le joueur écrit dans le chat ou utilise le panneau du mod : ne pas ouvrir un menu par-dessus */
    val isPlayerBusy: Boolean

    /** Ce pseudo est dans la liste des joueurs connectés */
    fun isPlayerListed(name: String): Boolean

    fun connect(address: String)
    fun disconnect()

    /** Envoie une commande, sans le « / » */
    fun command(command: String)

    /** Écrit dans le chat */
    fun say(message: String)

    fun select(hotbarSlot: Int)

    /** Clic droit avec l'objet en main */
    fun useItem()
    fun sneak(on: Boolean)

    /** Tourne la tête vers un point */
    fun lookAt(point: Position)

    /** Marche dans une direction, ou s'arrête avec null */
    fun walk(direction: Walk?)
    fun jump(on: Boolean)

    /** Clique sur une case du menu ouvert */
    fun click(slot: Int, click: Click)

    /** Échange deux cases de l'inventaire sans ouvrir de menu, comme avec une touche de 1 à 9 */
    fun swapWithHotbar(slot: Int, hotbarSlot: Int)
    fun closeMenu()

    /** Relâche toutes les touches tenues par le bot */
    fun releaseKeys()
}
