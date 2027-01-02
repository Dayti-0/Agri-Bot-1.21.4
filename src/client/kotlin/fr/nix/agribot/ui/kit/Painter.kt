package fr.nix.agribot.ui.kit

import fr.nix.agribot.core.text.TextFlow
import net.minecraft.client.font.TextRenderer
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.render.RenderLayer
import net.minecraft.item.ItemStack
import net.minecraft.util.math.RotationAxis
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Dessine les formes et les textes de l'interface, pendant une image. */
class Painter(val context: DrawContext, val font: TextRenderer, val mouseX: Int, val mouseY: Int, val delta: Float) {
    val flow = TextFlow { font.getWidth(it) }

    /** Zone visible : ce qui en sort n'a pas besoin d'être dessiné */
    var visibleTop = Int.MIN_VALUE
        private set
    var visibleBottom = Int.MAX_VALUE
        private set

    fun rect(x: Int, y: Int, width: Int, height: Int, color: Int) {
        if (width > 0 && height > 0) context.fill(x, y, x + width, y + height, color)
    }

    /** Rectangle aux coins adoucis */
    fun box(x: Int, y: Int, width: Int, height: Int, fill: Int, border: Int = fill) {
        if (width < 3 || height < 3) return rect(x, y, width, height, border)
        rect(x + 1, y, width - 2, 1, border)
        rect(x + 1, y + height - 1, width - 2, 1, border)
        rect(x, y + 1, 1, height - 2, border)
        rect(x + width - 1, y + 1, 1, height - 2, border)
        rect(x + 1, y + 1, width - 2, height - 2, fill)
    }

    /** Trait d'un pixel, dans n'importe quelle direction */
    fun line(fromX: Int, fromY: Int, toX: Int, toY: Int, color: Int) {
        val across = (toX - fromX).toFloat()
        val down = (toY - fromY).toFloat()
        val matrices = context.matrices
        matrices.push()
        matrices.translate(fromX + 0.5f, fromY + 0.5f, 0f)
        matrices.multiply(RotationAxis.POSITIVE_Z.rotation(atan2(down, across)))
        matrices.translate(0f, -0.5f, 0f)
        rect(0, 0, hypot(across, down).roundToInt(), 1, color)
        matrices.pop()
    }

    fun text(text: String, x: Int, y: Int, color: Int, shadow: Boolean = false) {
        context.drawText(font, text, x, y, color, shadow)
    }

    fun textRight(text: String, right: Int, y: Int, color: Int) = text(text, right - font.getWidth(text), y, color)

    fun textCentered(text: String, x: Int, width: Int, y: Int, color: Int) = text(text, x + (width - font.getWidth(text)) / 2, y, color)

    /** Texte agrandi, pour les chiffres importants */
    fun bigText(text: String, x: Int, y: Int, scale: Float, color: Int) {
        val matrices = context.matrices
        matrices.push()
        matrices.translate(x.toFloat(), y.toFloat(), 0f)
        matrices.scale(scale, scale, 1f)
        text(text, 0, 0, color)
        matrices.pop()
    }

    fun width(text: String): Int = font.getWidth(text)

    fun icon(icon: Icon, x: Int, y: Int, color: Int) {
        context.drawGuiTexture(RenderLayer::getGuiTextured, icon.sprite, x, y, Icon.SIZE, Icon.SIZE, color)
    }

    /** Objet du jeu, 16 pixels de côté */
    fun item(stack: ItemStack, x: Int, y: Int) = context.drawItem(stack, x, y)

    fun bar(x: Int, y: Int, width: Int, height: Int, progress: Float, color: Int, track: Int = Theme.TRACK) {
        rect(x, y, width, height, track)
        rect(x, y, (width * progress.coerceIn(0f, 1f)).toInt(), height, color)
    }

    /** Limite le dessin à un rectangle */
    inline fun clip(x: Int, y: Int, width: Int, height: Int, draw: () -> Unit) {
        val before = beginClip(x, y, width, height)
        draw()
        endClip(before)
    }

    @PublishedApi
    internal fun beginClip(x: Int, y: Int, width: Int, height: Int): Pair<Int, Int> {
        val before = visibleTop to visibleBottom
        context.enableScissor(x, y, x + width, y + height)
        visibleTop = maxOf(visibleTop, y)
        visibleBottom = minOf(visibleBottom, y + height)
        return before
    }

    @PublishedApi
    internal fun endClip(before: Pair<Int, Int>) {
        context.disableScissor()
        visibleTop = before.first
        visibleBottom = before.second
    }

    /** Passe devant tout ce qui est déjà dessiné, même les objets du jeu */
    inline fun inFront(draw: () -> Unit) {
        context.matrices.push()
        context.matrices.translate(0f, 0f, FRONT)
        draw()
        context.matrices.pop()
    }

    fun isMouseIn(x: Int, y: Int, width: Int, height: Int): Boolean =
        mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height && mouseY >= visibleTop && mouseY < visibleBottom

    companion object {
        /** Les objets du jeu sont dessinés à 150 de profondeur, les infobulles à 400 */
        const val FRONT = 300f
    }
}
