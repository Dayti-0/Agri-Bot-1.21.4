package fr.nix.agribot.core.game

/**
 * Une pile d'objets. [id] est l'identifiant Minecraft, sans « minecraft: ».
 * @param label Ce que le serveur a écrit dessus : son nom, puis les lignes de sa description. Vide pour un objet ordinaire.
 */
data class Item(val id: String, val count: Int = 1, val maxCount: Int = 64, val label: List<String> = emptyList()) {
    val isBucket: Boolean get() = id == Items.BUCKET || id == Items.WATER_BUCKET
}

/** Objets reconnus par le mod. */
object Items {
    const val BUCKET = "bucket"
    const val WATER_BUCKET = "water_bucket"

    /** Dans la barre d'objets au hub, ouvre le menu des serveurs */
    const val COMPASS = "compass"

    /** Serveur de jeu dans le menu de la boussole */
    const val NETHERITE_AXE = "netherite_axe"

    /** Image du captcha */
    const val FILLED_MAP = "filled_map"

    /** Récolte prête dans le menu d'une station */
    const val MELON = "melon"

    /** Fruit pas encore poussé dans le menu d'une station */
    const val IRON_BARS = "iron_bars"

    /** Graine de l'Âme gelée */
    const val SNOWBALL = "snowball"
}

/** Cases de l'inventaire du joueur : d'abord la barre d'objets, puis le reste. */
object InventorySlots {
    const val SIZE = 36
    val HOTBAR = 0..8
    val MAIN = 9..35
}

/** Première case qui contient cet objet, ou null */
fun List<Item?>.slotOf(id: String, slots: IntRange = indices): Int? = slots.firstOrNull { getOrNull(it)?.id == id }

/** Première case dont l'objet convient, ou null */
inline fun List<Item?>.slotOf(slots: IntProgression = indices, wanted: (Item) -> Boolean): Int? = slots.firstOrNull { slot -> getOrNull(slot)?.let(wanted) == true }

/** Première case vide, ou null */
fun List<Item?>.emptySlot(slots: IntProgression = indices): Int? = slots.firstOrNull { it in indices && this[it] == null }

fun List<Item?>.countOf(id: String, slots: IntRange = indices): Int =
    slots.sumOf { slot -> getOrNull(slot)?.takeIf { it.id == id }?.count ?: 0 }

fun List<Item?>.countBuckets(): Int = sumOf { if (it != null && it.isBucket) it.count else 0 }
