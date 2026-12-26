package fr.nix.agribot.ui

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.NoticeKind
import fr.nix.agribot.core.Notifier
import fr.nix.agribot.core.config.AlertSettings
import fr.nix.agribot.ui.kit.tr
import net.minecraft.client.MinecraftClient
import net.minecraft.client.sound.PositionedSoundInstance
import net.minecraft.client.toast.SystemToast
import net.minecraft.sound.SoundEvents
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

/** Alertes du mod : une bulle en haut à droite, un son, et la fenêtre qui clignote si le joueur regarde ailleurs. */
class Notices(private val client: MinecraftClient, private val settings: () -> AlertSettings) : Notifier {
    override fun notify(kind: NoticeKind, title: Msg, text: Msg, callPlayer: Boolean) {
        val settings = settings()
        if (settings.toasts) client.toastManager.add(SystemToast.create(client, TOAST, Text.literal(title.tr()), Text.literal(text.tr())))
        if (settings.sounds) play(kind, notes = if (callPlayer) 3 else 1)
        if (settings.attention && callPlayer && !client.isWindowFocused) GLFW.glfwRequestWindowAttention(client.window.handle)
    }

    /** Une note pour informer, trois pour appeler le joueur */
    private fun play(kind: NoticeKind, notes: Int) {
        val (sound, pitch) = when (kind) {
            NoticeKind.SUCCESS -> SoundEvents.BLOCK_NOTE_BLOCK_CHIME to 1.2f
            NoticeKind.INFO -> SoundEvents.BLOCK_NOTE_BLOCK_BELL to 1f
            NoticeKind.WARNING -> SoundEvents.BLOCK_NOTE_BLOCK_PLING to 0.9f
            NoticeKind.ERROR -> SoundEvents.BLOCK_NOTE_BLOCK_BASS to 0.7f
        }
        repeat(notes) { client.soundManager.play(PositionedSoundInstance.master(sound, pitch), it * TICKS_BETWEEN_NOTES) }
    }

    private companion object {
        val TOAST = SystemToast.Type(8_000L)
        const val TICKS_BETWEEN_NOTES = 5
    }
}
