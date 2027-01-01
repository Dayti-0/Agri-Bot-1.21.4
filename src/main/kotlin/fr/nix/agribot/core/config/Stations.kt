package fr.nix.agribot.core.config

import fr.nix.agribot.core.game.Spot

/**
 * Un home, et ce qui se fait en y arrivant.
 *
 * @param name Nom du home, atteint avec /home
 * @param pots Stations autour du home : le bot marche de l'une à l'autre, dans cet ordre.
 * Vide quand il n'y en a qu'une, devant laquelle le joueur arrive.
 */
data class Station(val name: String = "", val enabled: Boolean = true, val pots: List<Pot> = emptyList()) {
    /** Une station par pot, ou une seule qui porte le nom du home */
    val stops: List<Stop>
        get() = if (pots.isEmpty()) listOf(Stop(name, name))
        else pots.mapIndexed { index, pot -> Stop(if (pots.size == 1) name else "$name ${index + 1}", name, pot.spot, pot.enabled) }
}

/** Pot de fleurs d'une station, par ses coordonnées. */
data class Pot(val x: Int = 0, val y: Int = 0, val z: Int = 0, val enabled: Boolean = true) {
    constructor(spot: Spot, enabled: Boolean = true) : this(spot.x, spot.y, spot.z, enabled)

    val spot: Spot get() = Spot(x, y, z)
}

/**
 * Une station à visiter.
 *
 * @param name Nom affiché, sous lequel le mod retient ce qui y pousse
 * @param home Home le plus proche
 * @param pot Pot à rejoindre à pied, null si le home mène juste devant la station
 */
data class Stop(val name: String, val home: String, val pot: Spot? = null, val enabled: Boolean = true)

/**
 * Rassemble autour d'un home les stations que le bot y a trouvées.
 *
 * Chacune n'est gardée qu'une fois : elle quitte le groupe où elle était, et les stations seules qui menaient
 * au même pot sont retirées. Une station désactivée le reste.
 *
 * @param pots Dans l'ordre de visite
 * @param doubles Stations seules dont le home mène devant l'un de ces pots
 */
fun List<Station>.gathered(home: String, pots: List<Spot>, doubles: Map<String, Spot>): List<Station> {
    val name = find { it.name.equals(home, ignoreCase = true) }?.name ?: home
    val disabled = flatMap { station -> station.pots.filter { !it.enabled }.map { it.spot } } + filter { !it.enabled }.mapNotNull { doubles[it.name] }
    val group = Station(name, enabled = true, pots.map { Pot(it, enabled = it !in disabled) })
    // Le groupe prend la place de la première station qu'il remplace
    val place = indexOfFirst { it.name == name || it.name in doubles }.takeIf { it >= 0 } ?: size
    fun List<Station>.others() = filter { it.name != name && it.name !in doubles }
        .map { station -> station.copy(pots = station.pots.filter { it.spot !in pots }) to station }
        .filter { (left, before) -> left.pots.isNotEmpty() || before.pots.isEmpty() }.map { it.first }
    return take(place).others() + group + drop(place).others()
}

/**
 * Suit chaque station d'une version de la liste à la suivante, même si son nom ou son numéro a changé.
 * Un pot se reconnaît à ses coordonnées. Une station seule, à son nom, ou à sa place dans la liste si elle est renommée.
 *
 * @param doubles Stations seules devenues un pot d'un groupe
 * @return le nouveau nom de chaque station qui existe encore
 */
fun followStations(before: List<Station>, after: List<Station>, doubles: Map<String, Spot> = emptyMap()): Map<String, String> {
    val pots = after.flatMap { it.stops }.filter { it.pot != null }.associate { it.pot to it.name }
    val alone = after.filter { it.pots.isEmpty() }.map { it.name }
    val oldNames = before.map { it.name }
    val names = mutableMapOf<String, String>()
    // Une station ajoutée retrouve ce que le mod savait déjà sous ce nom
    for (name in alone) if (name !in oldNames) names[name] = name
    before.forEachIndexed { index, station ->
        for (stop in station.stops) {
            val pot = stop.pot ?: doubles[stop.name]
            val renamed = after.getOrNull(index)?.name?.takeIf { before.size == after.size && it in alone && it !in oldNames }
            val name = if (pot != null) pots[pot] else if (stop.name in alone) stop.name else renamed
            if (name != null) names[stop.name] = name
        }
    }
    return names
}
