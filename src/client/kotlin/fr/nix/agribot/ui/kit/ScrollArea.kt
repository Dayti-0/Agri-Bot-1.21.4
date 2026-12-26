package fr.nix.agribot.ui.kit

import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.AbstractParentElement
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.Drawable
import net.minecraft.client.gui.Element
import net.minecraft.client.gui.ScreenRect
import net.minecraft.client.gui.Selectable
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder
import net.minecraft.client.gui.widget.ClickableWidget
import org.lwjgl.glfw.GLFW
import kotlin.math.roundToInt

/** Contenu d'une page, qui défile quand il est plus haut que la zone. */
class ScrollArea : AbstractParentElement(), Drawable, Selectable {
    private var x = 0
    private var y = 0
    private var width = 0
    private var height = 0

    private var content: Block = Column(0, emptyList())
    private var elements: List<ClickableWidget> = emptyList()
    private var contentHeight = 0

    // La position affichée rejoint en douceur la position voulue
    private var scroll = 0f
    private var target = 0f
    private var draggedFrom: Float? = null

    /** À la prochaine image, quand la place de chacun est connue, montrer l'élément actif en entier */
    private var mustReveal = false

    private val maxScroll: Int get() = (contentHeight - height).coerceAtLeast(0)

    /** Position de défilement, à garder pour revenir au même endroit */
    var position: Float
        get() = target
        set(value) {
            target = value.coerceAtLeast(0f)
            scroll = target
        }

    fun setBounds(x: Int, y: Int, width: Int, height: Int) {
        this.x = x
        this.y = y
        this.width = width
        this.height = height
    }

    fun show(block: Block) {
        val focusedIndex = elements.indexOf(focused)
        val before = elements
        focused = null
        content = block
        elements = block.widgets
        // La même page, refaite après un changement : le joueur garde sa place, et la page ne défile pas
        val same = elements.getOrNull(focusedIndex)
        if (same != null && elements.size == before.size && same.javaClass == before[focusedIndex].javaClass) super.setFocused(same)
    }

    /** Champs de texte de la page, pour enregistrer ce qui est en cours de frappe */
    val fields: List<Field> get() = elements.filterIsInstance<Field>()

    override fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val isInside = isMouseOver(mouseX.toDouble(), mouseY.toDouble())
        // La souris n'atteint pas ce qui dépasse de la zone
        val painter = Painter(context, MinecraftClient.getInstance().textRenderer, if (isInside) mouseX else OUTSIDE, if (isInside) mouseY else OUTSIDE, delta)
        scroll += (target - scroll) * minOf(1f, delta * SMOOTHNESS)
        if (kotlin.math.abs(target - scroll) < 0.5f) scroll = target

        contentHeight = content.place(painter, x + PADDING, y + PADDING - scroll.roundToInt(), width - 2 * PADDING - BAR) + 2 * PADDING
        if (target > maxScroll) {
            // Le contenu a raccourci : se replacer tout de suite
            position = maxScroll.toFloat()
            content.place(painter, x + PADDING, y + PADDING - scroll.roundToInt(), width - 2 * PADDING - BAR)
        }
        if (mustReveal) {
            mustReveal = false
            (focused as? ClickableWidget)?.let(::reveal)
        }
        painter.clip(x, y, width, height) { content.draw(painter) }
        if (maxScroll > 0) drawBar(painter)
    }

    private fun drawBar(p: Painter) {
        val isLit = draggedFrom != null || p.mouseX >= x + width - BAR
        p.rect(x + width - BAR, y, BAR - 1, height, Theme.SIDEBAR)
        p.box(x + width - BAR, thumbTop(), BAR - 1, thumbHeight(), if (isLit) Theme.TEXT_FAINT else Theme.FIELD_BORDER)
    }

    private fun thumbHeight() = (height * height / contentHeight.coerceAtLeast(1)).coerceIn(16, height)
    private fun thumbTop() = y + ((height - thumbHeight()) * scroll / maxScroll.coerceAtLeast(1)).roundToInt()

    private fun scrollTo(value: Float) {
        target = value.coerceIn(0f, maxScroll.toFloat())
    }

    /** Défile juste assez pour montrer cet élément en entier */
    private fun reveal(widget: ClickableWidget) {
        // Là où il sera une fois le défilement en cours terminé
        val top = widget.y + scroll - target
        val above = top - (y + MARGIN)
        val below = top + widget.height - (y + height - MARGIN)
        if (above < 0) scrollTo(target + above) else if (below > 0) scrollTo(target + below)
    }

    /** Active un champ que le joueur n'a pas choisi lui-même, et fait défiler la page jusqu'à lui */
    fun focusOn(field: Field) {
        focused = field
        mustReveal = true
    }

    override fun children(): List<Element> = elements

    override fun isMouseOver(mouseX: Double, mouseY: Double) = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (!isMouseOver(mouseX, mouseY)) return false
        if (button == 0 && maxScroll > 0 && mouseX >= x + width - BAR) {
            if (mouseY < thumbTop() || mouseY >= thumbTop() + thumbHeight()) jumpTo(mouseY)
            draggedFrom = target - (mouseY - y).toFloat() * maxScroll / (height - thumbHeight()).coerceAtLeast(1)
            focused = null
            isDragging = true
            return true
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    private fun jumpTo(mouseY: Double) {
        val track = (height - thumbHeight()).coerceAtLeast(1)
        position = ((mouseY - y - thumbHeight() / 2) / track * maxScroll).toFloat().coerceIn(0f, maxScroll.toFloat())
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, deltaX: Double, deltaY: Double): Boolean {
        val origin = draggedFrom ?: return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY)
        position = (origin + (mouseY - y).toFloat() * maxScroll / (height - thumbHeight()).coerceAtLeast(1)).coerceIn(0f, maxScroll.toFloat())
        return true
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        draggedFrom = null
        return super.mouseReleased(mouseX, mouseY, button)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scrollTo(target - verticalAmount.toFloat() * WHEEL_STEP)
        return true
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (super.keyPressed(keyCode, scanCode, modifiers)) return true
        if (focused is Field) return false
        when (keyCode) {
            GLFW.GLFW_KEY_PAGE_UP -> scrollTo(target - height * 0.9f)
            GLFW.GLFW_KEY_PAGE_DOWN -> scrollTo(target + height * 0.9f)
            GLFW.GLFW_KEY_HOME -> scrollTo(0f)
            GLFW.GLFW_KEY_END -> scrollTo(maxScroll.toFloat())
            else -> return false
        }
        return true
    }

    override fun setFocused(focused: Element?) {
        // Le jeu active ce qui vient d'être cliqué, même si le clic a refait la page : l'ancien bouton n'y est plus
        if (focused != null && focused !in elements || focused === this.focused) return
        super.setFocused(focused)
        // Choisi à la souris, il est déjà sous les yeux du joueur : la page ne bouge pas sous son curseur
        if (focused != null && MinecraftClient.getInstance().navigationType.isKeyboard) mustReveal = true
    }

    /** Quitter la zone quitte aussi le champ en cours de frappe */
    override fun setFocused(focused: Boolean) {
        if (!focused) this.focused = null
    }

    override fun getNavigationFocus() = ScreenRect(x, y, width, height)

    override fun getType(): Selectable.SelectionType = when {
        elements.any { it.isFocused } -> Selectable.SelectionType.FOCUSED
        elements.any { it.isHovered } -> Selectable.SelectionType.HOVERED
        else -> Selectable.SelectionType.NONE
    }

    override fun appendNarrations(builder: NarrationMessageBuilder) {
        (elements.find { it.isFocused } ?: elements.find { it.isHovered })?.appendNarrations(builder)
    }

    private companion object {
        const val PADDING = 8
        const val BAR = 5
        const val MARGIN = 12
        const val WHEEL_STEP = 36f
        const val SMOOTHNESS = 0.7f
        const val OUTSIDE = -10_000
    }
}
