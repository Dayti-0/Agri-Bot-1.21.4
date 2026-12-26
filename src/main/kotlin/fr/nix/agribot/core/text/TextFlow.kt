package fr.nix.agribot.core.text

/** Mise en page de textes simples. [measure] donne la largeur d'un texte dans la police utilisée. */
class TextFlow(private val measure: (String) -> Int) {
    /** Coupe un texte en lignes, entre les mots quand c'est possible */
    fun wrap(text: String, width: Int): List<String> = text.split('\n').flatMap { wrapParagraph(it, width) }

    private fun wrapParagraph(paragraph: String, width: Int): List<String> {
        val lines = mutableListOf<String>()
        var line = ""
        for (word in words(paragraph)) {
            val longer = if (line.isEmpty()) word else "$line $word"
            if (measure(longer) <= width) {
                line = longer
                continue
            }
            if (line.isNotEmpty()) lines.add(line)
            line = word
            // Un mot plus large que la ligne est coupé
            while (measure(line) > width && line.length > 1) {
                val fits = fitting(line, width).coerceAtLeast(1)
                lines.add(line.take(fits))
                line = line.drop(fits)
            }
        }
        lines.add(line)
        return lines
    }

    /** Mots du texte. Un signe précédé d'une espace, comme « ? » ou « : », reste avec le mot d'avant. */
    private fun words(paragraph: String): List<String> {
        val words = mutableListOf<String>()
        for (part in paragraph.split(' ')) {
            val previous = words.lastOrNull()
            val isAttached = previous != null && (part.trimEnd('.', ',') in ATTACHED_TO_PREVIOUS || previous == "«")
            if (isAttached) words[words.lastIndex] = "$previous $part" else words.add(part)
        }
        return words
    }

    /** Raccourcit un texte trop long avec « … » */
    fun clip(text: String, width: Int): String {
        if (measure(text) <= width) return text
        val kept = text.take(fitting(text, width - measure(ELLIPSIS))).trimEnd()
        return if (kept.isEmpty()) "" else kept + ELLIPSIS
    }

    /** Nombre de caractères qui tiennent dans la largeur */
    private fun fitting(text: String, width: Int): Int {
        var low = 0
        var high = text.length
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (measure(text.take(middle)) <= width) low = middle else high = middle - 1
        }
        return low
    }

    private companion object {
        const val ELLIPSIS = "…"
        val ATTACHED_TO_PREVIOUS = setOf(":", ";", "?", "!", "»", "%", "$")
    }
}
