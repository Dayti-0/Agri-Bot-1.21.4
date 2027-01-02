package fr.nix.agribot.core.config

import fr.nix.agribot.core.game.Container
import fr.nix.agribot.core.game.Spot

/** À quoi sert un coffre. */
enum class ChestRole { BUCKETS, SEEDS }

/**
 * Coffre posé près des stations, que le bot rejoint à pied.
 *
 * Sans aucun rôle, il est laissé de côté quoi qu'il contienne : c'est ainsi que le joueur en écarte un.
 *
 * @param home Home d'où partir
 * @param buckets Le bot y dépose les seaux qu'il a en trop et y prend ceux qui lui manquent
 * @param seeds Le bot y prend ses graines
 */
data class Chest(
    val home: String = "",
    val x: Int = 0,
    val y: Int = 0,
    val z: Int = 0,
    val buckets: Boolean = false,
    val seeds: Boolean = false,
) {
    constructor(home: String, spot: Spot, buckets: Boolean = false, seeds: Boolean = false) : this(home, spot.x, spot.y, spot.z, buckets, seeds)

    val spot: Spot get() = Spot(x, y, z)

    val isUsed: Boolean get() = buckets || seeds

    fun has(role: ChestRole): Boolean = when (role) {
        ChestRole.BUCKETS -> buckets
        ChestRole.SEEDS -> seeds
    }

    fun with(role: ChestRole, on: Boolean): Chest = when (role) {
        ChestRole.BUCKETS -> copy(buckets = on)
        ChestRole.SEEDS -> copy(seeds = on)
    }
}

/**
 * Où le bot trouve un coffre.
 * @param spot Coffre à rejoindre à pied depuis le home, null si le home mène juste devant
 */
data class Depot(val home: String, val spot: Spot? = null) {
    /** Nom écrit dans le journal */
    val name: String get() = spot?.toString() ?: home
}

/** Coffres trouvés autour d'un home. @param gone Ceux des réglages qui ne sont plus à leur place */
class ChestsFound(val chests: List<Chest>, val gone: Set<Spot> = emptySet()) {
    /** Ceux qui servent au bot */
    val count: Int get() = chests.count { it.isUsed }
}

/** Coffre des réglages qui se trouve là. Un petit coffre devenu grand reste le même. */
fun List<Chest>.at(container: Container): Chest? = find { it.spot in container.spots }

/** Ajoute les coffres trouvés. Ceux qui étaient déjà là sont remplacés sans changer de place. */
fun List<Chest>.gathered(found: ChestsFound): List<Chest> {
    val new = found.chests.associateByTo(LinkedHashMap()) { it.spot }
    return filter { it.spot !in found.gone }.map { new.remove(it.spot) ?: it } + new.values
}

/**
 * Suit les homes d'où partent les coffres, quand la liste des stations change.
 * @param doubles Stations seules devenues un pot d'un groupe : leur home n'est plus dans la liste
 */
fun List<Chest>.followHomes(before: List<Station>, after: List<Station>, doubles: Map<String, Spot> = emptyMap()): List<Chest> {
    val names = before.map { it.name } + after.map { it.name }
    // Une ligne renommée garde sa place et ses pots
    val renamed = if (before.size != after.size) emptyMap() else before.zip(after)
        .filter { (old, new) -> old.pots == new.pots && names.count { it == old.name } == 1 && names.count { it == new.name } == 1 }
        .associate { (old, new) -> old.name to new.name }
    val gathered = doubles.mapValues { (_, pot) -> after.find { station -> station.pots.any { it.spot == pot } }?.name }
    return map { chest -> (renamed[chest.home] ?: gathered[chest.home])?.let { chest.copy(home = it) } ?: chest }
}
