package fr.nix.agribot.gui

import fr.nix.agribot.AgriBotClient
import fr.nix.agribot.bot.BotCore
import fr.nix.agribot.bot.BotState
import fr.nix.agribot.config.AgriConfig
import fr.nix.agribot.config.AutoResponseConfig
import fr.nix.agribot.config.Plants
import fr.nix.agribot.config.StatsConfig
import fr.nix.agribot.test.TestActions
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.widget.ButtonWidget
import net.minecraft.client.gui.widget.TextFieldWidget
import net.minecraft.text.Text

/**
 * Ecran de configuration du bot agricole.
 * Permet de configurer les 30 stations et les homes des coffres.
 */
class ConfigScreen(private val parent: Screen? = null) : Screen(Text.literal("AgriBot - Configuration")) {

    private val stationFields = mutableListOf<TextFieldWidget>()
    private lateinit var coffreField: TextFieldWidget
    private lateinit var backupField: TextFieldWidget
    private lateinit var grainesField: TextFieldWidget
    private lateinit var mouvementField: TextFieldWidget
    private lateinit var passwordField: TextFieldWidget
    private lateinit var plantLeftButton: ButtonWidget
    private lateinit var plantRightButton: ButtonWidget
    private lateinit var boostField: TextFieldWidget
    private lateinit var waterDurationButton: ButtonWidget

    private val fields = ScreenFields()
    private var firstOpening = true  // Au retour sur l'ecran, garder les choix pas encore sauvegardes

    // Stations: une colonne quand 8 lignes tiennent a l'ecran, sinon jusqu'a 3 colonnes
    private var scrollRow = 0
    private var visibleRows = 8  // Nombre de lignes visibles a l'ecran (calculé dynamiquement)
    private var stationColumns = 1
    private val fieldSpacing = 24
    private val columnSpacing = 138
    private var stationsStartY = 143  // Position Y de départ des stations (calculée dans init)
    private var selectedWaterDurationIndex = 0
    private var selectedPlantIndex = 0
    private val plantNames = Plants.getNames()
    private var isBotActive = false  // True si le bot est actif (empeche le changement de plante)

    override fun init() {
        super.init()

        val config = AgriBotClient.config
        val centerX = width / 2
        val startY = 50

        // === Section Plante ===
        // Verifier si le bot est actif (empeche le changement de plante)
        isBotActive = BotCore.stateData.state != BotState.IDLE

        // Trouver l'index de la plante actuelle et de la duree d'eau
        if (firstOpening || isBotActive) {
            selectedPlantIndex = plantNames.indexOf(config.selectedPlant).coerceAtLeast(0)
        }
        if (firstOpening) {
            selectedWaterDurationIndex = AgriConfig.WATER_DURATIONS.indexOf(config.waterDurationMinutes)
            if (selectedWaterDurationIndex == -1) selectedWaterDurationIndex = AgriConfig.WATER_DURATIONS.size - 1
        }
        firstOpening = false

        // Bouton fleche gauche (desactive si bot actif)
        plantLeftButton = ButtonWidget.builder(Text.literal("<")) { _ ->
            if (!isBotActive) {
                selectedPlantIndex = if (selectedPlantIndex > 0) selectedPlantIndex - 1 else plantNames.size - 1
            }
        }.dimensions(centerX - 150, startY, 20, 20).build()
        plantLeftButton.active = !isBotActive
        addDrawableChild(plantLeftButton)

        // Bouton fleche droite (desactive si bot actif)
        plantRightButton = ButtonWidget.builder(Text.literal(">")) { _ ->
            if (!isBotActive) {
                selectedPlantIndex = (selectedPlantIndex + 1) % plantNames.size
            }
        }.dimensions(centerX - 10, startY, 20, 20).build()
        plantRightButton.active = !isBotActive
        addDrawableChild(plantRightButton)

        // Champ boost
        boostField = fields.create(textRenderer, "Boost", centerX + 10, startY, 60, AgriConfig.formatBoost(config.growthBoost), 6)
        addDrawableChild(boostField)

        // === Section Coffre ===
        val coffreY = startY + 30

        // Home coffre pour depot/recuperation des seaux
        coffreField = fields.create(textRenderer, "Coffre", centerX - 150, coffreY, 95, config.homeCoffre, MAX_HOME_LENGTH)
        addDrawableChild(coffreField)

        // Home backup pour recuperation de seaux apres crash
        backupField = fields.create(textRenderer, "Backup", centerX - 48, coffreY, 95, config.homeBackup, MAX_HOME_LENGTH)
        addDrawableChild(backupField)

        // Home graines pour recuperation de graines
        grainesField = fields.create(textRenderer, "Graines", centerX + 55, coffreY, 95, config.homeGraines, MAX_HOME_LENGTH)
        addDrawableChild(grainesField)

        // === Section Mouvement ===
        val mouvementY = coffreY + 31

        // Home mouvement pour le mouvement initial apres connexion
        mouvementField = fields.create(textRenderer, "Mouvement", centerX - 150, mouvementY, 170, config.homeMouvement, MAX_HOME_LENGTH)
        addDrawableChild(mouvementField)

        // Bouton pour changer la duree d'eau des stations
        waterDurationButton = ButtonWidget.builder(waterDurationText()) { _ ->
            // Cycle vers la prochaine valeur
            selectedWaterDurationIndex = (selectedWaterDurationIndex + 1) % AgriConfig.WATER_DURATIONS.size
            waterDurationButton.message = waterDurationText()
        }.dimensions(centerX + 55, mouvementY, 70, 20).build()
        addDrawableChild(waterDurationButton)

        // === Section Mot de passe ===
        val passwordY = mouvementY + 31

        // Mot de passe pour /login
        passwordField = fields.create(textRenderer, "Password", centerX - 150, passwordY, 200, config.loginPassword, 50)
        addDrawableChild(passwordField)
        addDrawableChild(fields.hide(passwordField))

        // === Section Stations (scrollable) ===
        stationsStartY = passwordY + 34
        stationFields.clear()

        // Calculer le nombre de stations visibles en fonction de l'espace disponible
        val bottomMargin = 34  // Espace pour les boutons (height-30)
        val availableHeight = height - stationsStartY - bottomMargin
        visibleRows = (availableHeight / fieldSpacing).coerceIn(1, 8)
        stationColumns = if (visibleRows == 8) 1 else ((width - 10) / columnSpacing).coerceIn(1, 3)
        scrollRow = scrollRow.coerceIn(0, lastRow())

        // Creer les 30 champs de stations (mais on n'affiche que les lignes visibles)
        val stationWidth = if (stationColumns == 1) 200 else 115
        val firstColumnX = if (stationColumns == 1) centerX - 100 else centerX - stationColumns * columnSpacing / 2 + 20
        for (i in 0 until AgriConfig.STATION_COUNT) {
            val x = firstColumnX + (i % stationColumns) * columnSpacing
            stationFields.add(
                fields.create(textRenderer, "Station ${i + 1}", x, stationsStartY, stationWidth, config.stations.getOrElse(i) { "" }, MAX_HOME_LENGTH)
            )
        }

        // Ajouter seulement les champs visibles
        updateVisibleFields()

        // === Boutons ===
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

        // === Boutons de test (en haut a droite) ===
        // Deux par ligne: une colonne descendait sur les homes dans une petite fenetre
        val testButtonWidth = 44
        val testLeftX = width - 100
        val testRightX = testLeftX + testButtonWidth + 2
        val canRunTests = !isBotActive && client?.player != null  // Les tests agissent dans le jeu

        // Test transition matin (deposer seaux)
        val testMatinButton = ButtonWidget.builder(Text.literal("Matin")) { _ ->
            close()
            TestActions.testTransitionMatin()
        }.dimensions(testLeftX, 15, testButtonWidth, 16).build()
        testMatinButton.active = canRunTests
        addDrawableChild(testMatinButton)

        // Test transition apres-midi (recuperer seaux)
        val testApremButton = ButtonWidget.builder(Text.literal("Aprem")) { _ ->
            close()
            TestActions.testTransitionApresMidi()
        }.dimensions(testRightX, 15, testButtonWidth, 16).build()
        testApremButton.active = canRunTests
        addDrawableChild(testApremButton)

        // Test remplissage eau
        val testEauButton = ButtonWidget.builder(Text.literal("/eau")) { _ ->
            close()
            TestActions.testRemplissageEau()
        }.dimensions(testLeftX, 33, testButtonWidth, 16).build()
        testEauButton.active = canRunTests
        addDrawableChild(testEauButton)

        // Test planter (TP + recolte + plantation)
        val testPlanterButton = ButtonWidget.builder(Text.literal("Planter")) { _ ->
            close()
            TestActions.testPlanter()
        }.dimensions(testRightX, 33, testButtonWidth, 16).build()
        testPlanterButton.active = canRunTests
        addDrawableChild(testPlanterButton)

        // === Bouton Auto-Reponse (en haut a gauche) ===
        val autoResponseConfig = AutoResponseConfig.get()
        val autoResponseStatus = if (autoResponseConfig.enabled) "ON" else "OFF"
        val testModeStatus = if (autoResponseConfig.testModeActive) " [TEST]" else ""
        addDrawableChild(ButtonWidget.builder(Text.literal("Auto-Reponse $autoResponseStatus$testModeStatus")) { _ ->
            client?.setScreen(AutoResponseScreen(this))
        }.dimensions(10, 15, 130, 20).build())

        // Bouton Stats
        addDrawableChild(ButtonWidget.builder(Text.literal("Stats")) { _ ->
            client?.setScreen(StatsScreen(this))
        }.dimensions(10, 38, 50, 16).build())
    }

    private fun waterDurationText(): Text =
        Text.literal(AgriConfig.formatDuration(AgriConfig.WATER_DURATIONS[selectedWaterDurationIndex]))

    /** Derniere position possible du defilement des stations */
    private fun lastRow(): Int {
        val rows = (AgriConfig.STATION_COUNT + stationColumns - 1) / stationColumns
        return maxOf(0, rows - visibleRows)
    }

    /** Stations affichees selon le defilement */
    private fun visibleStationIndexes(): IntRange {
        val first = scrollRow * stationColumns
        return first until minOf(first + visibleRows * stationColumns, AgriConfig.STATION_COUNT)
    }

    private fun updateVisibleFields() {
        // Retirer tous les champs de station
        stationFields.forEach { remove(it) }

        // Ajouter seulement les champs visibles selon le scroll
        for (stationIndex in visibleStationIndexes()) {
            val field = stationFields[stationIndex]
            field.y = stationsStartY + (stationIndex / stationColumns - scrollRow) * fieldSpacing
            addDrawableChild(field)
        }

        // Un champ qui n'est plus affiche ne doit plus recevoir ce qui est tape
        val focusedStation = stationFields.indexOfFirst { it === focused }
        if (focusedStation >= 0 && focusedStation !in visibleStationIndexes()) focused = null
    }

    override fun renderBackground(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        // Fond sombre opaque sans flou - remplace complètement le renderBackground par défaut
        context.fillGradient(0, 0, width, height, 0xC0101010.toInt(), 0xD0101010.toInt())
    }

    override fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {

        val centerX = width / 2

        // Titre
        context.drawCenteredTextWithShadow(textRenderer, title, centerX, 15, 0xFFFFFF)

        // Label section Tests (en haut a droite)
        context.drawTextWithShadow(textRenderer, "Tests:", width - 100, 5, 0xFF5555)

        // Label section Auto-Reponse (en haut a gauche)
        context.drawTextWithShadow(textRenderer, "Chat:", 10, 5, 0x55FF55)

        // Labels section Plante
        context.drawTextWithShadow(textRenderer, "Plante:", centerX - 150, 40, 0xAAAAAA)
        context.drawTextWithShadow(textRenderer, "Boost %:", centerX + 10, 40, 0xAAAAAA)

        // Message d'avertissement si le bot est actif (changement de plante impossible)
        if (isBotActive) {
            context.drawTextWithShadow(textRenderer, "Bot actif - stop le bot pour changer de plante", centerX - 150, 28, 0xFF5555)
        }

        // Afficher le nom de la plante selectionnee au centre des fleches
        val selectedPlant = plantNames[selectedPlantIndex]
        val plantNameX = centerX - 150 + 20 + (110 - textRenderer.getWidth(selectedPlant)) / 2
        context.drawTextWithShadow(textRenderer, selectedPlant, plantNameX, 55, 0xFFFFFF)

        // Afficher le temps de croissance calcule
        val plantData = Plants.get(selectedPlant)
        val boost = AgriConfig.parseBoost(boostField.text)
        if (boost == null) {
            context.drawTextWithShadow(textRenderer, "invalide", centerX + 80, 55, 0xFF5555)
        } else if (plantData != null) {
            val temps = plantData.tempsTotalCroissance(boost)
            val tempsStr = Plants.formatTemps(temps)
            context.drawTextWithShadow(textRenderer, "= $tempsStr", centerX + 80, 55, 0x55FF55)
        }

        // Label section Coffre
        context.drawTextWithShadow(textRenderer, "Coffre Transition", centerX - 150, 70, 0xAAAAAA)
        context.drawTextWithShadow(textRenderer, "Coffre backup", centerX - 48, 70, 0xAAAAAA)
        context.drawTextWithShadow(textRenderer, "Home Graines", centerX + 55, 70, 0xAAAAAA)

        // Label section Mouvement
        context.drawTextWithShadow(textRenderer, "Home mouvement (fix msg):", centerX - 150, 101, 0xAAAAAA)

        // Label section Mot de passe
        context.drawTextWithShadow(textRenderer, "Mot de passe /login:", centerX - 150, 132, 0xAAAAAA)

        // Label section Duree eau
        context.drawTextWithShadow(textRenderer, "Duree eau stations:", centerX + 55, 101, 0xAAAAAA)

        // Titre section Stations
        val stationsTitleY = stationsStartY - 11
        val activeCount = stationFields.count { it.text.isNotBlank() }
        val scrollHint = if (lastRow() > 0) " - molette pour voir la suite" else ""
        context.drawTextWithShadow(
            textRenderer, "Stations: $activeCount/${AgriConfig.STATION_COUNT} actives$scrollHint",
            stationFields.first().x - 20, stationsTitleY, 0xFFFF55
        )

        // Labels des stations visibles
        for (stationIndex in visibleStationIndexes()) {
            val field = stationFields[stationIndex]
            context.drawTextWithShadow(textRenderer, "${stationIndex + 1}.", field.x - 20, field.y + 6, 0xAAAAAA)
        }

        super.render(context, mouseX, mouseY, delta)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        // Scroll pour les stations
        val newRow = scrollRow - verticalAmount.toInt()
        scrollRow = newRow.coerceIn(0, lastRow())
        updateVisibleFields()
        return true
    }

    private fun saveConfig() {
        val config = AgriBotClient.config

        // Sauvegarder la plante et le boost
        config.selectedPlant = plantNames[selectedPlantIndex]
        config.growthBoost = AgriConfig.parseBoost(boostField.text) ?: config.growthBoost

        // Sauvegarder le coffre, le backup, les graines et le mouvement
        config.homeCoffre = coffreField.text.trim()
        config.homeBackup = backupField.text.trim()
        config.homeGraines = grainesField.text.trim()
        config.homeMouvement = mouvementField.text.trim()

        // Sauvegarder le mot de passe
        config.loginPassword = passwordField.text

        // Sauvegarder la duree d'eau
        config.waterDurationMinutes = AgriConfig.WATER_DURATIONS[selectedWaterDurationIndex]

        // Sauvegarder les stations
        for (i in 0 until AgriConfig.STATION_COUNT) {
            config.setStation(i, stationFields[i].text)
        }

        // Sauvegarder dans le fichier
        config.save()
    }

    override fun shouldPause(): Boolean = false

    override fun close() {
        client?.setScreen(parent)
    }

    companion object {
        private const val MAX_HOME_LENGTH = 30
    }
}
