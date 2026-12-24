package fr.nix.agribot.gui

import fr.nix.agribot.chat.AutoResponseManager
import fr.nix.agribot.config.AutoResponseConfig
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.widget.ButtonWidget
import net.minecraft.client.gui.widget.TextFieldWidget
import net.minecraft.text.Text

/**
 * Ecran de configuration du systeme de reponse automatique.
 */
class AutoResponseScreen(private val parent: Screen?) : Screen(Text.literal("AgriBot - Reponse Automatique")) {

    private lateinit var apiKeyField: TextFieldWidget
    private lateinit var usernameField: TextFieldWidget
    private lateinit var windowDurationField: TextFieldWidget
    private lateinit var enabledButton: ButtonWidget
    private lateinit var testModeButton: ButtonWidget
    private lateinit var damnFriendsField: TextFieldWidget
    private val hasEnvironmentKey = !System.getenv("MISTRAL_API_KEY").isNullOrBlank()

    private val fields = ScreenFields()

    // Valeurs de depart, puis choix en cours (gardes quand la fenetre change de taille)
    private var isEnabled: Boolean = AutoResponseConfig.get().enabled
    private var isTestMode: Boolean = AutoResponseConfig.get().testModeActive

    override fun init() {
        super.init()

        val config = AutoResponseConfig.get()
        val centerX = width / 2

        // === Section API Key ===
        apiKeyField = fields.create(textRenderer, "API Key", centerX - 150, API_KEY_Y + 12, 250, config.mistralApiKey, 100)
        addDrawableChild(apiKeyField)
        addDrawableChild(fields.hide(apiKeyField))

        // === Section Pseudo ===
        val username = config.playerUsername.ifEmpty { MinecraftClient.getInstance().session?.username ?: "" }
        usernameField = fields.create(textRenderer, "Username", centerX - 150, USERNAME_Y + 12, 180, username, 30)
        addDrawableChild(usernameField)

        // === Section Duree fenetre ===
        windowDurationField = fields.create(textRenderer, "Duration", centerX + 40, USERNAME_Y + 12, 60, config.detectionWindowSeconds.toString(), 5)
        addDrawableChild(windowDurationField)

        // === Section Amis "damn" ===
        damnFriendsField = fields.create(textRenderer, "Damn Friends", centerX - 150, FRIENDS_Y + 12, 300, config.damnFriends.joinToString(", "), 200)
        addDrawableChild(damnFriendsField)

        // === Bouton Activer/Desactiver ===
        enabledButton = ButtonWidget.builder(Text.literal(if (isEnabled) "ON" else "OFF")) { _ ->
            isEnabled = !isEnabled
            updateEnabledButtonText()
        }.dimensions(centerX - 150, TOGGLES_Y + 12, 145, 20).build()
        addDrawableChild(enabledButton)

        // === Bouton Mode Test ===
        testModeButton = ButtonWidget.builder(Text.literal(if (isTestMode) "ON" else "OFF")) { _ ->
            isTestMode = !isTestMode
            updateTestModeButtonText()
        }.dimensions(centerX + 5, TOGGLES_Y + 12, 145, 20).build()
        addDrawableChild(testModeButton)

        // === Boutons bas de page ===
        val buttonY = height - 30

        // Bouton Sauvegarder
        addDrawableChild(ButtonWidget.builder(Text.literal("Sauvegarder")) { _ ->
            saveConfig()
            close()
        }.dimensions(centerX - 105, buttonY, 100, 20).build())

        // Bouton Annuler
        addDrawableChild(ButtonWidget.builder(Text.literal("Annuler")) { _ ->
            close()
        }.dimensions(centerX + 5, buttonY, 100, 20).build())
    }

    private fun updateEnabledButtonText() {
        enabledButton.message = Text.literal(if (isEnabled) "ON" else "OFF")
    }

    private fun updateTestModeButtonText() {
        testModeButton.message = Text.literal(if (isTestMode) "ON" else "OFF")
    }

    override fun renderBackground(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        context.fillGradient(0, 0, width, height, 0xC0101010.toInt(), 0xD0101010.toInt())
    }

    override fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val centerX = width / 2

        // Titre
        context.drawCenteredTextWithShadow(textRenderer, title, centerX, 12, 0xFFFFFF)

        // Info temps restant si fenetre active
        if (AutoResponseManager.isInDetectionWindow()) {
            val remaining = AutoResponseManager.getRemainingDetectionTime()
            context.drawCenteredTextWithShadow(
                textRenderer, "Fenetre de detection active: ${remaining}s restantes", centerX, 24, 0x55FF55
            )
        }

        // Labels
        context.drawTextWithShadow(textRenderer, "Cle API Mistral:", centerX - 150, API_KEY_Y, 0xAAAAAA)
        context.drawTextWithShadow(textRenderer, "Pseudo du joueur:", centerX - 150, USERNAME_Y, 0xAAAAAA)
        context.drawTextWithShadow(textRenderer, "Detection (secondes):", centerX + 40, USERNAME_Y, 0xAAAAAA)
        context.drawTextWithShadow(textRenderer, "Amis 'damn neige' (separes par virgule):", centerX - 150, FRIENDS_Y, 0xAAAAAA)

        // Labels pour les boutons
        context.drawTextWithShadow(textRenderer, "Auto-Reponse:", centerX - 150, TOGGLES_Y, 0x888888)
        context.drawTextWithShadow(textRenderer, "Mode test:", centerX + 5, TOGGLES_Y, 0x888888)

        // Info mode test
        if (isTestMode) {
            context.drawCenteredTextWithShadow(
                textRenderer, "Mode test: tapez 'msg:votre message' dans le chat.", centerX, TOGGLES_Y + 35, 0xFFFF55
            )
            context.drawCenteredTextWithShadow(
                textRenderer, "La reponse est vraiment envoyee sur le serveur.", centerX, TOGGLES_Y + 45, 0xFFFF55
            )
        }

        // Statut API, a droite de son label
        val (apiStatus, apiColor) = when {
            apiKeyField.text.isNotBlank() -> "API configuree" to 0x55FF55
            hasEnvironmentKey -> "API configuree (MISTRAL_API_KEY)" to 0x55FF55
            else -> "API non configuree" to 0xFF5555
        }
        context.drawTextWithShadow(textRenderer, apiStatus, centerX + 150 - textRenderer.getWidth(apiStatus), API_KEY_Y, apiColor)

        super.render(context, mouseX, mouseY, delta)
    }

    private fun saveConfig() {
        val config = AutoResponseConfig.get()

        config.mistralApiKey = apiKeyField.text.trim()
        config.playerUsername = usernameField.text.trim()
        config.detectionWindowSeconds = windowDurationField.text.trim().toIntOrNull()
            ?.coerceIn(0, AutoResponseConfig.MAX_DETECTION_WINDOW_SECONDS)
            ?: AutoResponseConfig.DEFAULT_DETECTION_WINDOW_SECONDS
        config.enabled = isEnabled

        // Parser les amis damn
        config.damnFriends.clear()
        damnFriendsField.text.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { config.damnFriends.add(it) }

        // Activer/desactiver le mode test via le manager
        if (isTestMode != config.testModeActive) {
            AutoResponseManager.setTestMode(isTestMode)
        }

        config.save()
    }

    override fun close() {
        client?.setScreen(parent)
    }

    override fun shouldPause(): Boolean = false

    companion object {
        // Position des lignes: tout tient dans la plus petite fenetre (240 de haut)
        private const val API_KEY_Y = 36
        private const val USERNAME_Y = 76
        private const val FRIENDS_Y = 116
        private const val TOGGLES_Y = 156
    }
}
