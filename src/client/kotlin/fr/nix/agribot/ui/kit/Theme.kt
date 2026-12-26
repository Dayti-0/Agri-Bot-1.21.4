package fr.nix.agribot.ui.kit

import fr.nix.agribot.core.Tone

/** Couleurs de l'interface, en ARGB. */
object Theme {
    // Fonds, du plus profond au plus proche
    val PANEL = argb(0xFA121815)
    val SIDEBAR = argb(0xFF0D120F)
    val CARD = argb(0xFF1B231E)
    val CARD_BORDER = argb(0xFF29352D)
    val RAISED = argb(0xFF26312A)
    val HOVER = argb(0xFF303D35)
    val FIELD = argb(0xFF0F1512)
    val FIELD_BORDER = argb(0xFF3A4A40)
    val TRACK = argb(0xFF313E36)
    val SHADE = argb(0xB0060907)

    // Textes
    val TEXT = argb(0xFFEAF1EC)
    val TEXT_DIM = argb(0xFFA5B5AA)
    val TEXT_FAINT = argb(0xFF75877B)
    val TEXT_ON_ACCENT = argb(0xFFFFFFFF)

    // Couleurs qui ont un sens
    val GREEN = argb(0xFF7DD68C)
    val GREEN_FILL = argb(0xFF2F7A43)
    val GREEN_FILL_HOVER = argb(0xFF3A9253)
    val BLUE = argb(0xFF6DB9F2)
    val AMBER = argb(0xFFF1C24F)
    val RED = argb(0xFFF28478)
    val RED_FILL = argb(0xFF84332E)
    val RED_FILL_HOVER = argb(0xFFA03F39)

    // Barres du graphique : distinctes aussi pour un joueur daltonien
    val CHART_GAIN = argb(0xFF4FB06A)
    val CHART_LOSS = argb(0xFFB5483F)

    fun of(tone: Tone): Int = when (tone) {
        Tone.NEUTRAL -> TEXT_DIM
        Tone.GOOD -> GREEN
        Tone.WATER -> BLUE
        Tone.WARNING -> AMBER
        Tone.ERROR -> RED
    }

    /** Remplace la transparence d'une couleur. @param alpha De 0 à 255 */
    fun alpha(color: Int, alpha: Int): Int = (color and 0xFFFFFF) or (alpha shl 24)

    private fun argb(color: Long): Int = color.toInt()
}
