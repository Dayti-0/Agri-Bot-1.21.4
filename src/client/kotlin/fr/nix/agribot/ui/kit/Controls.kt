package fr.nix.agribot.ui.kit

import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.narration.NarrationMessageBuilder
import net.minecraft.client.gui.tooltip.Tooltip
import net.minecraft.client.gui.widget.PressableWidget
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

/**
 * Élément cliquable de l'interface. Son texte et son état sont relus à chaque image :
 * il n'y a jamais rien à remettre à jour à la main.
 *
 * @param label Texte affiché, lu aussi par le narrateur
 */
abstract class Control(protected val label: () -> String, private val enabled: () -> Boolean = { true }) :
    PressableWidget(0, 0, 0, HEIGHT, Text.empty()) {

    /** Largeur idéale, avant que la mise en page ne décide */
    abstract fun preferredWidth(painter: Painter): Int

    /** À appeler avant chaque affichage */
    fun refresh() {
        active = enabled()
        val text = label()
        if (message.string != text) message = Text.literal(text)
    }

    protected val isLit: Boolean get() = active && isHovered

    final override fun renderWidget(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val painter = Painter(context, MinecraftClient.getInstance().textRenderer, mouseX, mouseY, delta)
        draw(painter)
        // Contour visible pendant la navigation au clavier
        if (isFocused) painter.box(x - 1, y - 1, width + 2, height + 2, 0, Theme.TEXT)
    }

    protected abstract fun draw(p: Painter)

    override fun appendClickableNarrations(builder: NarrationMessageBuilder) = appendDefaultNarrations(builder)

    companion object {
        const val HEIGHT = 18
    }
}

fun <T : net.minecraft.client.gui.widget.ClickableWidget> T.tooltip(text: String): T = apply { setTooltip(Tooltip.of(Text.literal(text))) }

enum class ButtonStyle { PRIMARY, NORMAL, DANGER, QUIET }

/**
 * Bouton avec une icône, un texte, ou les deux.
 * @param currentIcon Relue à chaque image, comme le texte et [currentStyle] : ils peuvent suivre l'état de ce que le bouton commande
 */
class Button(
    label: () -> String,
    private val currentIcon: () -> Icon?,
    private val currentStyle: () -> ButtonStyle = { ButtonStyle.NORMAL },
    private val iconOnly: Boolean = false,
    enabled: () -> Boolean = { true },
    private val action: () -> Unit,
) : Control(label, enabled) {

    constructor(label: () -> String, icon: Icon? = null, style: ButtonStyle = ButtonStyle.NORMAL, iconOnly: Boolean = false, enabled: () -> Boolean = { true }, action: () -> Unit) :
        this(label, { icon }, { style }, iconOnly, enabled, action)

    init {
        // Un bouton sans texte a besoin d'une explication
        if (iconOnly) tooltip(label())
    }

    override fun preferredWidth(painter: Painter): Int {
        if (iconOnly) return HEIGHT
        val iconWidth = if (currentIcon() != null) Icon.SIZE + ICON_GAP else 0
        return painter.width(label()) + iconWidth + 2 * PADDING
    }

    override fun onPress() = action()

    override fun draw(p: Painter) {
        val style = currentStyle()
        val fill = when (style) {
            ButtonStyle.PRIMARY -> if (isLit) Theme.GREEN_FILL_HOVER else Theme.GREEN_FILL
            ButtonStyle.DANGER -> if (isLit) Theme.RED_FILL_HOVER else Theme.RED_FILL
            ButtonStyle.NORMAL -> if (isLit) Theme.HOVER else Theme.RAISED
            ButtonStyle.QUIET -> if (isLit) Theme.HOVER else 0
        }
        val color = if (style == ButtonStyle.NORMAL || style == ButtonStyle.QUIET) Theme.TEXT else Theme.TEXT_ON_ACCENT
        if (active) p.box(x, y, width, height, fill, if (style == ButtonStyle.NORMAL) Theme.FIELD_BORDER else fill)
        else if (style != ButtonStyle.QUIET) p.box(x, y, width, height, Theme.CARD, Theme.CARD_BORDER)

        val icon = currentIcon()
        val textColor = if (active) color else Theme.TEXT_FAINT
        val text = if (iconOnly) "" else p.flow.clip(label(), width - 2 * TIGHT_PADDING - if (icon != null) Icon.SIZE + ICON_GAP else 0)
        val textWidth = p.width(text)
        val contentWidth = textWidth + if (icon == null) 0 else Icon.SIZE + if (text.isEmpty()) 0 else ICON_GAP
        var left = x + (width - contentWidth) / 2
        if (icon != null) {
            p.icon(icon, left, y + (height - Icon.SIZE) / 2, textColor)
            left += Icon.SIZE + ICON_GAP
        }
        p.text(text, left, y + (height - TEXT_HEIGHT) / 2, textColor)
    }

    private companion object {
        const val PADDING = 7
        const val TIGHT_PADDING = 3
        const val ICON_GAP = 4
        const val TEXT_HEIGHT = 8
    }
}

/** Interrupteur. */
class Toggle(label: () -> String, private val value: () -> Boolean, enabled: () -> Boolean = { true }, private val onChange: (Boolean) -> Unit) :
    Control(label, enabled) {

    private var position = if (value()) 1f else 0f

    override fun preferredWidth(painter: Painter): Int = WIDTH

    override fun onPress() = onChange(!value())

    override fun draw(p: Painter) {
        val isOn = value()
        val target = if (isOn) 1f else 0f
        position += (target - position) * minOf(1f, p.delta * 0.6f)
        val top = y + (height - TRACK_HEIGHT) / 2
        val fill = when {
            !active -> Theme.CARD
            isOn -> if (isLit) Theme.GREEN_FILL_HOVER else Theme.GREEN_FILL
            else -> if (isLit) Theme.HOVER else Theme.FIELD
        }
        p.box(x, top, WIDTH, TRACK_HEIGHT, fill, if (isOn && active) fill else Theme.FIELD_BORDER)
        val knob = x + 2 + Math.round(position * (WIDTH - KNOB - 4))
        p.box(knob, top + 2, KNOB, TRACK_HEIGHT - 4, if (active) Theme.TEXT else Theme.TEXT_FAINT)
    }

    private companion object {
        const val WIDTH = 26
        const val TRACK_HEIGHT = 14
        const val KNOB = 10
    }
}

/** Choix dans une petite liste, avec les flèches de chaque côté. */
class Choice<T>(
    label: () -> String,
    private val options: List<T>,
    private val value: () -> T,
    enabled: () -> Boolean = { true },
    private val nameOf: (T) -> String,
    private val onChange: (T) -> Unit,
) : Control(label, enabled) {

    override fun preferredWidth(painter: Painter): Int = options.maxOf { painter.width(nameOf(it)) } + 2 * ARROW + 8

    override fun onPress() = move(1)

    override fun onClick(mouseX: Double, mouseY: Double) = move(if (mouseX < x + width / 2.0) -1 else 1)

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean = when (keyCode) {
        GLFW.GLFW_KEY_LEFT -> true.also { move(-1) }
        GLFW.GLFW_KEY_RIGHT -> true.also { move(1) }
        else -> super.keyPressed(keyCode, scanCode, modifiers)
    }

    private fun move(step: Int) {
        if (!active) return
        val index = options.indexOf(value()).coerceAtLeast(0) + step
        // Une liste de valeurs croissantes s'arrête au bout, elle ne revient pas au début
        options.getOrNull(index)?.let(onChange)
    }

    override fun draw(p: Painter) {
        p.box(x, y, width, height, Theme.FIELD, if (isLit) Theme.TEXT_FAINT else Theme.FIELD_BORDER)
        val index = options.indexOf(value())
        val iconTop = y + (height - Icon.SIZE) / 2
        p.icon(Icon.LEFT, x + 3, iconTop, arrowColor(p, enabled = index > 0, isLeft = true))
        p.icon(Icon.RIGHT, x + width - 3 - Icon.SIZE, iconTop, arrowColor(p, enabled = index < options.lastIndex, isLeft = false))
        val text = p.flow.clip(nameOf(value()), width - 2 * ARROW)
        p.textCentered(text, x, width, y + (height - 8) / 2, if (active) Theme.TEXT else Theme.TEXT_FAINT)
    }

    private fun arrowColor(p: Painter, enabled: Boolean, isLeft: Boolean): Int = when {
        !enabled || !active -> Theme.TRACK
        isLit && (p.mouseX < x + width / 2) == isLeft -> Theme.GREEN
        else -> Theme.TEXT_DIM
    }

    private companion object {
        const val ARROW = 14
    }
}
