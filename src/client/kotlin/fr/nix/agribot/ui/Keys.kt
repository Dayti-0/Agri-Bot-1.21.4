package fr.nix.agribot.ui

import fr.nix.agribot.core.AgriCore
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.util.InputUtil
import org.lwjgl.glfw.GLFW

/** Touches du mod, modifiables dans Options > Commandes. */
class Keys {
    val open = key("open", GLFW.GLFW_KEY_J)
    private val toggle = key("toggle", GLFW.GLFW_KEY_UNKNOWN)
    private val pause = key("pause", GLFW.GLFW_KEY_UNKNOWN)

    private fun key(name: String, code: Int): KeyBinding =
        KeyBindingHelper.registerKeyBinding(KeyBinding("agribot.key.$name", InputUtil.Type.KEYSYM, code, "agribot.name"))

    /** À appeler à chaque tick. Le jeu n'enregistre ces appuis que si aucun écran n'est ouvert. */
    fun tick(core: AgriCore, openPanel: () -> Unit) {
        while (open.wasPressed()) openPanel()
        while (toggle.wasPressed()) if (core.bot.isRunning) core.bot.stop() else core.bot.start()
        while (pause.wasPressed()) if (core.bot.isPaused) core.bot.resume() else core.bot.pause()
    }
}
