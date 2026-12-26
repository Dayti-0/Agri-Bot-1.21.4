package fr.nix.agribot.ui

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.Status
import fr.nix.agribot.core.config.HudCorner
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.status
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.tr
import fr.nix.agribot.ui.panel.AgriScreen
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.ChatScreen
import java.time.Instant

/** Bandeau dans un coin de l'écran : ce que fait le bot, et quand il repart. */
class Hud(private val client: MinecraftClient, private val core: AgriCore) {
    private var status: Status? = null

    /** À appeler à chaque tick : l'état n'est pas recalculé à chaque image */
    fun tick() {
        status = if (isUseful()) core.status() else null
    }

    private fun isUseful(): Boolean {
        val settings = core.settings
        val isAssisting = settings.mode == Mode.ASSISTANT && core.ledger.memory.stations.isNotEmpty()
        return settings.hud.visible && (settings.hud.idle || core.bot.isRunning || core.bot.stopReason != null || isAssisting)
    }

    fun render(context: DrawContext, delta: Float) {
        val status = status ?: return
        // Le panneau montre déjà tout, et les informations de F3 occupent les coins
        if (client.currentScreen is AgriScreen || client.debugHud.shouldShowDebugHud()) return
        draw(Painter(context, client.textRenderer, -1, -1, delta), status)
    }

    private fun draw(p: Painter, status: Status) {
        val detail = status.detail?.tr() ?: status.until?.let { tr("agribot.home.at", TimeText.clock(Instant.ofEpochMilli(it), core.zone)) }
        val lines = detail?.let { p.flow.wrap(it, WIDTH - 12) }.orEmpty().take(MAX_LINES)
        val height = 15 + lines.size * 10 + (if (status.progress != null) 5 else 0)
        val (left, top) = corner(p, height)
        val color = Theme.of(status.tone)

        p.box(left, top, WIDTH, height, Theme.alpha(Theme.PANEL, 0xD8), Theme.alpha(Theme.CARD_BORDER, 0xD8))
        p.rect(left, top + 1, 2, height - 2, color)
        val countdown = status.until?.let { TimeText.countdown((it - core.clock.millis()) / 1000) }.orEmpty()
        p.textRight(countdown, left + WIDTH - 5, top + 4, color)
        p.text(p.flow.clip(status.title.tr(), WIDTH - 16 - p.width(countdown)), left + 7, top + 4, Theme.TEXT)
        lines.forEachIndexed { index, line -> p.text(line, left + 7, top + 14 + index * 10, Theme.TEXT_DIM) }
        status.progress?.let { p.bar(left + 7, top + height - 6, WIDTH - 12, 2, it, color) }
    }

    private fun corner(p: Painter, height: Int): Pair<Int, Int> {
        val corner = core.settings.hud.corner
        val isLeft = corner == HudCorner.TOP_LEFT || corner == HudCorner.BOTTOM_LEFT
        val left = if (isLeft) MARGIN else p.context.scaledWindowWidth - WIDTH - MARGIN
        val top = when (corner) {
            HudCorner.TOP_LEFT -> MARGIN
            // Sous les icônes des effets de potion
            HudCorner.TOP_RIGHT -> MARGIN + if (client.player?.statusEffects?.any { it.shouldShowIcon() } == true) EFFECT_ICONS else 0
            // Le champ du chat occupe le bas de l'écran
            else -> p.context.scaledWindowHeight - height - MARGIN - if (client.currentScreen is ChatScreen) CHAT_FIELD else 0
        }
        return left to top
    }

    private companion object {
        const val WIDTH = 158
        const val MAX_LINES = 3
        const val MARGIN = 4
        const val EFFECT_ICONS = 50
        const val CHAT_FIELD = 12
    }
}
