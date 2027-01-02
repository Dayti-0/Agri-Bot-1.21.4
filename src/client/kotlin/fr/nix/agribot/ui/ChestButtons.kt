package fr.nix.agribot.ui

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.config.ChestRole
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Control
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.tr
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.screen.ingame.GenericContainerScreen
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

/** À gauche de l'écran d'un coffre, les boutons « Seaux » et « Graines » : ils disent au bot à quoi il sert. */
class ChestButtons(private val client: MinecraftClient, private val core: AgriCore) {
    private val picker get() = core.chestPicker
    private val buttons = ChestRole.entries.associateWith { role -> roleButton(role, { picker.has(role) }) { picker.toggle(role) } }

    /** Le clic en cours a commencé sur l'un des boutons */
    private var isPressed = false
    private var right = 0
    private var bottom = 0

    fun register() = ScreenEvents.AFTER_INIT.register { _, screen, _, _ -> if (screen is GenericContainerScreen) attach(screen) }

    /** Le jeu repasse ici quand la fenêtre change de taille, sans toujours vider l'écran avant */
    private fun attach(screen: GenericContainerScreen) {
        val widgets = Screens.getButtons(screen)
        widgets.addAll(buttons.values.filter { it !in widgets })
        buttons.values.forEach { it.isFocused = false }
        ScreenEvents.beforeRender(screen).register { _, context, mouseX, mouseY, delta -> place(screen, Painter(context, client.textRenderer, mouseX, mouseY, delta)) }
        ScreenEvents.afterRender(screen).register { _, context, mouseX, mouseY, delta -> drawWarning(Painter(context, client.textRenderer, mouseX, mouseY, delta)) }
        // Un clic à côté du coffre jette par terre la pile tenue par le curseur : le jeu ne doit rien savoir de ceux-ci
        ScreenMouseEvents.allowMouseClick(screen).register { _, mouseX, mouseY, button ->
            isPressed = buttons.values.any { it.isMouseOver(mouseX, mouseY) }
            !isPressed || button == GLFW.GLFW_MOUSE_BUTTON_LEFT
        }
        ScreenMouseEvents.allowMouseRelease(screen).register { _, _, _, _ ->
            // Resté actif, un bouton réagirait à la barre d'espace
            if (isPressed) screen.focused = null
            !isPressed
        }
    }

    private fun place(screen: GenericContainerScreen, p: Painter) {
        val home = picker.home
        right = (screen.width - GUI_WIDTH) / 2 - GAP
        var top = (screen.height - GUI_HEIGHT - screen.screenHandler.rows * ROW_HEIGHT) / 2 + GAP
        val width = buttons.values.maxOf { it.preferredWidth(p) }.coerceAtMost(right - GAP)
        for ((role, button) in buttons) {
            button.visible = home != null
            button.refresh()
            button.setDimensionsAndPosition(width, Control.HEIGHT, right - width, top)
            top += Control.HEIGHT + GAP
            if (home != null && button.isHovered) screen.setTooltip(Text.literal(tr("agribot.chest.${role.name.lowercase()}.hint", home)))
        }
        bottom = top
    }

    /** Un coffre posé sur un entonnoir se vide : le bot n'y retrouverait pas ce qu'il y range */
    private fun drawWarning(p: Painter) {
        if (picker.home == null || picker.opened?.isDrained != true) return
        val lines = p.flow.wrap(tr("agribot.chest.drained"), (right - 3 * GAP).coerceAtMost(WARNING_WIDTH))
        val width = lines.maxOf(p::width) + 2 * GAP
        p.box(right - width, bottom, width, lines.size * LINE + GAP + 2, Theme.alpha(Theme.PANEL, 0xE0))
        lines.forEachIndexed { index, line -> p.text(line, right - width + GAP, bottom + GAP + index * LINE, Theme.AMBER) }
    }

    private companion object {
        /** Taille de l'écran d'un coffre : ses bords et l'inventaire, puis 18 pixels par rangée */
        const val GUI_WIDTH = 176
        const val GUI_HEIGHT = 114
        const val ROW_HEIGHT = 18
        const val GAP = 4
        const val WARNING_WIDTH = 110
        const val LINE = 10
    }
}

/** Bouton allumé quand un coffre a ce rôle. */
fun roleButton(role: ChestRole, isOn: () -> Boolean, toggle: () -> Unit): Button {
    val (key, icon) = when (role) {
        ChestRole.BUCKETS -> "agribot.buckets" to Icon.WATER
        ChestRole.SEEDS -> "agribot.seeds" to Icon.SEEDS
    }
    return Button({ tr(key) }, { if (isOn()) Icon.CHECK else icon }, { if (isOn()) ButtonStyle.PRIMARY else ButtonStyle.NORMAL }) { toggle() }
}
