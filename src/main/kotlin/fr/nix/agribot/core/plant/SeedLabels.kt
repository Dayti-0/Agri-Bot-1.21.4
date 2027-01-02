package fr.nix.agribot.core.plant

import fr.nix.agribot.core.TextMatch
import fr.nix.agribot.core.game.Item

/**
 * Lit ce que le serveur a écrit sur une graine. Neuf plantes ont des graines de blé, cinq des graines de citrouille :
 * dans un coffre où elles sont mélangées, seul leur nom les distingue.
 */
object SeedLabels {
    private val NOT_A_WORD = "[^\\p{L}\\p{N}]+".toRegex()
    private val names = Plants.all.map { it to words(it.name) }

    /** Plante nommée sur cet objet. Null s'il n'en nomme aucune, ou si la ligne en nomme plusieurs. */
    fun plantOf(item: Item): Plant? = item.label.firstNotNullOfOrNull { line ->
        val text = " ${words(line)} "
        names.filter { (_, name) -> " $name " in text }.singleOrNull()?.first
    }

    /** « Graine d'oignon » et « Oignons » doivent se ressembler : les mots, sans accents ni pluriel */
    private fun words(text: String): String =
        TextMatch.normalize(text).split(NOT_A_WORD).filter { it.isNotEmpty() }.joinToString(" ") { it.trimEnd('s', 'x') }
}

fun List<Item?>.countSeeds(plant: Plant): Int = sumOf { if (it != null && plant.isSeed(it)) it.count else 0 }

/** Cet objet est la graine de la plante. S'il ne porte le nom d'aucune plante connue, sa nature suffit. */
fun Plant.isSeed(item: Item): Boolean = item.id == seed && SeedLabels.plantOf(item).let { it == null || it.id == id }
