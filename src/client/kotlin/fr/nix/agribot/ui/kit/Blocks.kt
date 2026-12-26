package fr.nix.agribot.ui.kit

import net.minecraft.client.gui.widget.ClickableWidget

/**
 * Morceau de page. Il reçoit sa largeur et décide de sa hauteur, à chaque image :
 * un texte qui change ou une fenêtre redimensionnée ne demandent aucun calcul en plus.
 */
abstract class Block {
    var x = 0
        private set
    var y = 0
        private set
    var width = 0
        private set
    var height = 0
        private set
    val bottom: Int get() = y + height

    fun place(p: Painter, x: Int, y: Int, width: Int): Int {
        this.x = x
        this.y = y
        this.width = width
        height = layout(p)
        return height
    }

    /** Place le contenu. @return la hauteur occupée */
    protected abstract fun layout(p: Painter): Int

    abstract fun draw(p: Painter)

    /** Éléments cliquables, dans l'ordre de la touche Tab */
    open val widgets: List<ClickableWidget> get() = emptyList()
}

/** Blocs les uns sous les autres. */
class Column(private val gap: Int, private val children: List<Block>) : Block() {
    override fun layout(p: Painter): Int {
        var top = y
        for (child in children) {
            val height = child.place(p, x, top, width)
            if (height > 0) top += height + gap
        }
        return (top - gap - y).coerceAtLeast(0)
    }

    override fun draw(p: Painter) {
        for (child in children) if (child.height > 0 && child.bottom > p.visibleTop && child.y < p.visibleBottom) child.draw(p)
    }

    override val widgets get() = children.flatMap { it.widgets }
}

/** Blocs côte à côte, sur autant de colonnes que la largeur le permet. */
class Grid(private val minCellWidth: Int, private val gap: Int, private val children: List<Block>, private val maxColumns: Int = Int.MAX_VALUE) : Block() {
    override fun layout(p: Painter): Int {
        if (children.isEmpty()) return 0
        val columns = ((width + gap) / (minCellWidth + gap)).coerceIn(1, minOf(maxColumns, children.size))
        // Calculé sur la largeur entière : la dernière colonne finit au pixel près
        fun left(column: Int) = column * (width + gap) / columns
        var top = y
        for (row in children.chunked(columns)) {
            top += row.withIndex().maxOf { (column, child) -> child.place(p, x + left(column), top, left(column + 1) - gap - left(column)) } + gap
        }
        return top - gap - y
    }

    override fun draw(p: Painter) {
        for (child in children) if (child.bottom > p.visibleTop && child.y < p.visibleBottom) child.draw(p)
    }

    override val widgets get() = children.flatMap { it.widgets }
}

/** Cadre avec un titre. @param action Petit bouton à droite du titre */
class Card(private val title: String, private val icon: Icon?, private val action: Control?, private val content: Block, private val iconColor: Int = Theme.GREEN) : Block() {
    private val hasHeader = title.isNotEmpty()

    override fun layout(p: Painter): Int {
        val top = y + PADDING + if (hasHeader) HEADER else 0
        val contentHeight = content.place(p, x + PADDING, top, width - 2 * PADDING)
        action?.apply {
            refresh()
            val wanted = preferredWidth(p)
            setDimensionsAndPosition(wanted, ACTION_HEIGHT, this@Card.x + this@Card.width - PADDING - wanted + 3, this@Card.y + PADDING - 3)
        }
        return top + contentHeight + PADDING - y
    }

    override fun draw(p: Painter) {
        p.box(x, y, width, height, Theme.CARD, Theme.CARD_BORDER)
        if (hasHeader) {
            var left = x + PADDING
            if (icon != null) {
                p.icon(icon, left, y + PADDING - 1, iconColor)
                left += Icon.SIZE + 5
            }
            val right = action?.x ?: (x + width - PADDING)
            p.text(p.flow.clip(title, right - left - 4), left, y + PADDING, Theme.TEXT)
        }
        content.draw(p)
        action?.render(p.context, p.mouseX, p.mouseY, p.delta)
    }

    override val widgets get() = listOfNotNull(action) + content.widgets

    private companion object {
        const val PADDING = 8
        const val HEADER = 15
        const val ACTION_HEIGHT = 15
    }
}

/** Texte sur plusieurs lignes. Un texte vide ne prend pas de place. */
class Paragraph(private val color: Int = Theme.TEXT_DIM, private val icon: Icon? = null, private val iconColor: Int = color, private val text: () -> String) : Block() {
    private var wrapped: List<String> = emptyList()
    private var wrappedText: String? = null
    private var wrappedWidth = -1

    override fun layout(p: Painter): Int {
        val current = text()
        val available = width - if (icon != null) ICON_SPACE else 0
        if (current != wrappedText || available != wrappedWidth) {
            wrapped = if (current.isEmpty()) emptyList() else p.flow.wrap(current, available)
            wrappedText = current
            wrappedWidth = available
        }
        return if (wrapped.isEmpty()) 0 else wrapped.size * LINE - 2
    }

    override fun draw(p: Painter) {
        if (icon != null) p.icon(icon, x, y - 1, iconColor)
        val left = if (icon != null) x + ICON_SPACE else x
        wrapped.forEachIndexed { index, line -> p.text(line, left, y + index * LINE, color) }
    }

    companion object {
        const val LINE = 10
        private const val ICON_SPACE = Icon.SIZE + 5
    }
}

/**
 * Un réglage : son nom et une explication à gauche, de quoi le changer à droite.
 * @param controlWidth Largeur totale des éléments de droite, partagée entre les champs de texte
 */
class Setting(name: String, hint: String?, private val controls: List<ClickableWidget>, private val controlWidth: Int?) : Block() {
    private val title = Paragraph(Theme.TEXT) { name }
    private val explanation = hint?.let { text -> Paragraph(Theme.TEXT_FAINT) { text } }

    override fun layout(p: Painter): Int {
        val gaps = GAP * (controls.size - 1)
        val widths = controls.map { it.refreshed(p) }
        val fixed = controls.indices.filter { controls[it] !is Field }.sumOf { widths[it] }
        val fields = controls.count { it is Field }
        val total = controlWidth ?: (widths.sum() + gaps)
        var left = x + width - total
        controls.forEachIndexed { index, control ->
            val share = if (control is Field) (total - gaps - fixed) / fields else widths[index]
            control.setDimensionsAndPosition(share, Control.HEIGHT, left, y)
            left += share + GAP
        }

        val textWidth = width - total - TEXT_GAP
        val titleBottom = y + 5 + title.place(p, x, y + 5, textWidth)
        if (explanation == null) return maxOf(Control.HEIGHT, titleBottom + 2 - y)
        // Une colonne trop étroite : l'explication passe dessous, sur toute la largeur
        if (explanation.place(p, x, titleBottom + 3, textWidth) > MAX_SIDE_TEXT) {
            explanation.place(p, x, maxOf(y + Control.HEIGHT, titleBottom) + 3, width)
        }
        return maxOf(Control.HEIGHT, explanation.bottom + 2 - y)
    }

    override fun draw(p: Painter) {
        title.draw(p)
        explanation?.draw(p)
        controls.forEach { it.render(p.context, p.mouseX, p.mouseY, p.delta) }
    }

    override val widgets get() = controls

    private companion object {
        const val GAP = 3
        const val TEXT_GAP = 10
        const val MAX_SIDE_TEXT = 2 * Paragraph.LINE
    }
}

/** Boutons sur une ligne, puis à la ligne suivante quand il n'y a plus de place. */
class Buttons(private val controls: () -> List<Control>, all: List<Control>) : Block() {
    constructor(controls: List<Control>) : this({ controls }, controls)

    private var shown: List<Control> = emptyList()

    override fun layout(p: Painter): Int {
        shown = controls()
        widgets.forEach { it.visible = it in shown }
        var left = x
        var top = y
        for (control in shown) {
            val wanted = control.refreshed(p).coerceAtMost(width)
            if (left > x && left + wanted > x + width) {
                left = x
                top += Control.HEIGHT + GAP
            }
            control.setDimensionsAndPosition(wanted, Control.HEIGHT, left, top)
            left += wanted + GAP
        }
        return if (shown.isEmpty()) 0 else top + Control.HEIGHT - y
    }

    override fun draw(p: Painter) = shown.forEach { it.render(p.context, p.mouseX, p.mouseY, p.delta) }

    override val widgets: List<ClickableWidget> = all

    private companion object {
        const val GAP = 4
    }
}

/** Élément cliquable qui prend toute la largeur. */
class Wide(private val control: Control, private val wantedHeight: Int) : Block() {
    override fun layout(p: Painter): Int {
        control.refresh()
        control.setDimensionsAndPosition(width, wantedHeight, x, y)
        return wantedHeight
    }

    override fun draw(p: Painter) = control.render(p.context, p.mouseX, p.mouseY, p.delta)

    override val widgets = listOf(control)
}

/** Message mis en valeur, avec un bouton pour agir. */
class Banner(private val color: () -> Int, private val icon: Icon, text: () -> String, private val action: Control? = null) : Block() {
    private val paragraph = Paragraph(Theme.TEXT, text = text)

    override fun layout(p: Painter): Int {
        val actionWidth = action?.refreshed(p) ?: 0
        val textLeft = x + PADDING + Icon.SIZE + 6
        val textWidth = width - 2 * PADDING - Icon.SIZE - 6 - if (action != null) actionWidth + 6 else 0
        val textHeight = paragraph.place(p, textLeft, y, textWidth)
        if (textHeight == 0) return 0.also { action?.visible = false }
        val height = maxOf(textHeight, if (action != null) Control.HEIGHT - 6 else 0) + 2 * PADDING
        paragraph.place(p, textLeft, y + (height - textHeight) / 2, textWidth)
        action?.visible = true
        action?.setDimensionsAndPosition(actionWidth, Control.HEIGHT, x + width - 5 - actionWidth, y + (height - Control.HEIGHT) / 2)
        return height
    }

    override fun draw(p: Painter) {
        val color = color()
        p.box(x, y, width, height, Theme.alpha(color, 0x24), Theme.alpha(color, 0x70))
        p.icon(icon, x + PADDING, paragraph.y - 1, color)
        paragraph.draw(p)
        action?.render(p.context, p.mouseX, p.mouseY, p.delta)
    }

    override val widgets get() = listOfNotNull(action)

    private companion object {
        const val PADDING = 7
    }
}

/** Dessin libre d'une hauteur donnée. */
class Canvas(private val wantedHeight: (width: Int) -> Int, private val paint: Canvas.(Painter) -> Unit) : Block() {
    constructor(height: Int, paint: Canvas.(Painter) -> Unit) : this({ height }, paint)

    override fun layout(p: Painter): Int = wantedHeight(width)
    override fun draw(p: Painter) = paint(p)
}

/** Remet un élément à jour. @return sa largeur idéale */
internal fun ClickableWidget.refreshed(p: Painter): Int = when (this) {
    is Control -> {
        refresh()
        preferredWidth(p)
    }
    is Field -> {
        refresh()
        FIELD_WIDTH
    }
    else -> width
}

private const val FIELD_WIDTH = 110
