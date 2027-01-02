package fr.nix.agribot.core.game

/** Un bloc du monde. */
data class Spot(val x: Int, val y: Int, val z: Int) {
    override fun toString() = "$x $y $z"
}

/** Volume du monde, d'un coin à l'autre. */
data class Box(val minX: Double, val minY: Double, val minZ: Double, val maxX: Double, val maxY: Double, val maxZ: Double) {
    /** Les deux volumes ont une partie commune. Se toucher ne compte pas. */
    fun overlaps(other: Box): Boolean =
        minX < other.maxX - TOUCH && other.minX < maxX - TOUCH &&
            minY < other.maxY - TOUCH && other.minY < maxY - TOUCH &&
            minZ < other.maxZ - TOUCH && other.minZ < maxZ - TOUCH

    private companion object {
        /** Un joueur contre un mur le touche à un arrondi près */
        const val TOUCH = 1e-6
    }
}

/** Ce que le joueur rencontre en marchant. */
class Obstacle(val box: Box, val kind: Kind) {
    enum class Kind {
        /** Porte le joueur, ou lui barre la route */
        SOLID,

        /** Pot de fleurs : assez bas pour marcher dessus */
        POT,

        /** Eau où le joueur flotterait */
        WATER,

        /** Feu, lave, cactus... : à ne pas toucher, et de préférence à ne pas approcher */
        HARMFUL,
    }
}

/** @param plant Objet de la plante mise en pot, null si le pot est vide */
data class FlowerPot(val spot: Spot, val plant: String? = null)

/**
 * Coffre, tonneau ou autre bloc où le joueur range ses affaires.
 * @param spots Ses blocs : deux pour un grand coffre, toujours dans le même ordre
 * @param isDrained Un entonnoir posé dessous le vide
 */
data class Container(val spots: List<Spot>, val isDrained: Boolean = false) {
    val spot: Spot get() = spots.first()
}

/** Le monde autour du joueur. Ce que le jeu n'a pas encore chargé semble vide. */
interface Terrain {
    /** Tout ce qui touche cette zone */
    fun obstacles(zone: Box): List<Obstacle>

    /** Premier bloc touché par un regard qui va d'un point à l'autre, null s'il n'y en a pas */
    fun firstBlock(from: Position, to: Position): Spot?

    /** Pot de fleurs qui se trouve là, null s'il n'y en a pas */
    fun potAt(spot: Spot): FlowerPot?

    fun potsIn(zone: Box): List<FlowerPot>

    /** Coffre dont l'un des blocs se trouve là, null s'il n'y en a pas */
    fun containerAt(spot: Spot): Container?

    /** Les coffres de cette zone, chacun une seule fois */
    fun containersIn(zone: Box): List<Container>
}
