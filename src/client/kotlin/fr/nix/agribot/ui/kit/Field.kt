package fr.nix.agribot.ui.kit

import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.widget.TextFieldWidget
import net.minecraft.text.MutableText
import net.minecraft.text.OrderedText
import net.minecraft.text.Style
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

/**
 * Champ de texte. Ce qui est tapé est enregistré quand le joueur a fini : avec Entrée, en cliquant ailleurs
 * ou en quittant la page. Une valeur impossible n'est jamais enregistrée : le champ devient rouge.
 *
 * @param label Nom du champ, lu par le narrateur
 * @param value Valeur enregistrée, affichée tant que le champ n'est pas en cours de modification
 * @param isSecret Cacher le contenu, tant que [isRevealed] n'est pas vrai
 * @param commit Enregistre la valeur tapée. @return false si elle est impossible
 */
class Field(
    label: String,
    private val value: () -> String,
    maxLength: Int = 64,
    placeholder: String = "",
    private val isSecret: Boolean = false,
    private val commit: (String) -> Boolean,
) : TextFieldWidget(MinecraftClient.getInstance().textRenderer, 0, 0, 0, Control.HEIGHT, Text.literal(label)) {

    var isRevealed = false
    private var isEdited = false
    private var isInvalid = false
    private var isFilling = false

    init {
        setMaxLength(maxLength)
        setEditableColor(Theme.TEXT)
        if (placeholder.isNotEmpty()) setPlaceholder(Text.literal(placeholder).withColor(Theme.TEXT_FAINT))
        setChangedListener {
            if (!isFilling) {
                isEdited = true
                isInvalid = false
            }
        }
        if (isSecret) setRenderTextProvider { text, _ ->
            OrderedText.styledForwardsVisitedString(if (isHidden) "*".repeat(text.length) else text, Style.EMPTY)
        }
        showSavedValue()
    }

    private fun showSavedValue() {
        val saved = value()
        if (text == saved) return
        isFilling = true
        text = saved
        setCursorToStart(false)
        isFilling = false
    }

    /** Affiche une valeur changée ailleurs, sauf si le joueur est en train de taper */
    fun refresh() {
        if (!isEdited && !isFocused) showSavedValue()
    }

    /** Enregistre ce qui a été tapé */
    fun commit() {
        if (!isEdited) return
        if (commit(text)) {
            isEdited = false
            if (!isFocused) showSavedValue()
        } else {
            isInvalid = true
        }
    }

    override fun setFocused(focused: Boolean) {
        val wasFocused = isFocused
        super.setFocused(focused)
        if (wasFocused && !focused) commit()
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (isFocused && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            commit()
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    private val isHidden: Boolean get() = isSecret && !isRevealed

    /** Un secret caché ne peut pas être copié */
    override fun getSelectedText(): String = if (isHidden) "" else super.getSelectedText()

    /** Ni lu à voix haute par le narrateur */
    override fun getNarrationMessage(): MutableText = if (isHidden) message.copy() else super.getNarrationMessage()

    // Le fond du jeu est remplacé par celui de l'interface
    override fun drawsBackground(): Boolean = false

    override fun renderWidget(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val painter = Painter(context, MinecraftClient.getInstance().textRenderer, mouseX, mouseY, delta)
        val border = when {
            isInvalid -> Theme.RED
            isFocused -> Theme.GREEN
            isHovered -> Theme.TEXT_FAINT
            else -> Theme.FIELD_BORDER
        }
        painter.box(x, y, width, height, Theme.FIELD, border)
        super.renderWidget(context, mouseX, mouseY, delta)
    }
}
