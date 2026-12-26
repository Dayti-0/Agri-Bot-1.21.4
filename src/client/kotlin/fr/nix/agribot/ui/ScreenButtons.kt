package fr.nix.agribot.ui

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.status
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Control
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.tr
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.screen.DisconnectedScreen
import net.minecraft.client.gui.screen.GameMenuScreen
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen

/** Ajoute l'état du bot et ses boutons en haut des écrans du jeu où le joueur en a besoin. */
class ScreenButtons(private val client: MinecraftClient, private val core: AgriCore, private val openPanel: (Screen) -> Unit) {
    fun register() = ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
        if (screen is MultiplayerScreen || screen is GameMenuScreen || screen is DisconnectedScreen) attach(screen)
    }

    private fun attach(screen: Screen) {
        val bar = Bar(screen)
        Screens.getButtons(screen).addAll(bar.buttons)
        ScreenEvents.beforeRender(screen).register { _, context, mouseX, mouseY, delta -> bar.place(Painter(context, client.textRenderer, mouseX, mouseY, delta)) }
        ScreenEvents.afterRender(screen).register { _, context, mouseX, mouseY, delta -> bar.drawStatus(Painter(context, client.textRenderer, mouseX, mouseY, delta)) }
        ScreenEvents.afterTick(screen).register { bar.tick() }
    }

    private inner class Bar(private val screen: Screen) {
        private val bot get() = core.bot
        private var status = core.status()

        private val panel = Button({ tr("agribot.name") }, Icon.CROP) { openPanel(screen) }
        // Démarrer coupe la partie en cours : seulement depuis la liste des serveurs
        private val start = Button({ tr("agribot.button.start") }, Icon.PLAY, ButtonStyle.PRIMARY) { if (!bot.start()) openPanel(screen) }
        private val stop = Button({ tr("agribot.button.stop") }, Icon.STOP, ButtonStyle.DANGER) { bot.stop() }
        private val pause = Button({ tr(if (bot.isPaused) "agribot.button.resume" else "agribot.button.pause") }, Icon.PAUSE) { if (bot.isPaused) bot.resume() else bot.pause() }

        /** De droite à gauche */
        val buttons = listOf(panel, start, stop, pause)

        fun tick() {
            status = core.status()
            start.visible = screen is MultiplayerScreen && !bot.isRunning && core.settings.mode == Mode.BOT
            stop.visible = bot.isRunning
            pause.visible = bot.isRunning && screen is GameMenuScreen
        }

        init {
            tick()
        }

        private var left = 0

        fun place(p: Painter) {
            left = screen.width - MARGIN
            for (button in buttons.filter { it.visible }) {
                button.refresh()
                val width = button.preferredWidth(p)
                left -= width
                button.setDimensionsAndPosition(width, Control.HEIGHT, left, MARGIN)
                left -= 4
            }
        }

        /** État sur deux lignes, sans jamais passer sous le titre de l'écran */
        fun drawStatus(p: Painter) {
            val room = minOf(left, (screen.width - TITLE) / 2) - MARGIN - 14
            if (room < MIN_ROOM) return
            val color = Theme.of(status.tone)
            val until = status.until
            val second = if (until != null) TimeText.countdown((until - core.clock.millis()) / 1000) else status.detail?.tr().orEmpty()
            val title = p.flow.clip(status.title.tr(), room)
            val detail = p.flow.clip(second, room)
            p.box(MARGIN, MARGIN, maxOf(p.width(title), p.width(detail)) + 18, if (detail.isEmpty()) 15 else 25, Theme.alpha(Theme.PANEL, 0xD0))
            p.box(MARGIN + 5, MARGIN + 5, 5, 5, color)
            p.text(title, MARGIN + 14, MARGIN + 4, Theme.TEXT)
            if (detail.isNotEmpty()) p.text(detail, MARGIN + 14, MARGIN + 14, if (until != null) color else Theme.TEXT_DIM)
        }
    }

    private companion object {
        const val MARGIN = 6

        /** Largeur laissée au titre de l'écran */
        const val TITLE = 120
        const val MIN_ROOM = 40
    }
}
