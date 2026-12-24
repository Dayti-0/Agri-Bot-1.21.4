package fr.nix.agribot.gui

import fr.nix.agribot.AgriBotClient
import fr.nix.agribot.config.AgriConfig
import fr.nix.agribot.config.PlantEconomics
import fr.nix.agribot.config.Plants
import fr.nix.agribot.config.StatsConfig
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.widget.ButtonWidget
import net.minecraft.text.Text

/**
 * Ecran d'affichage des statistiques du bot agricole.
 * Affiche les statistiques globales et par plante, puis le classement des plantes par profit horaire.
 */
class StatsScreen(private val parent: Screen?) : Screen(Text.literal("AgriBot - Statistiques")) {

    /**
     * Ligne de l'ecran: un texte a gauche et une valeur alignee a droite.
     */
    private data class Line(
        val left: String,
        val leftColor: Int = LABEL,
        val right: String = "",
        val rightColor: Int = WHITE,
        val spaceAfter: Int = 0
    )

    private var lines = listOf<Line>()
    private var ticks = 0
    private var scrollOffset = 0
    private var maxScrollOffset = 0
    private lateinit var resetButton: ButtonWidget
    private var resetConfirmationPending = false

    override fun init() {
        super.init()

        val centerX = width / 2
        val buttonY = height - 30

        // Bouton Reinitialiser: deux clics, pour ne pas tout effacer par erreur
        resetConfirmationPending = false
        resetButton = ButtonWidget.builder(Text.literal(RESET_TEXT)) { _ ->
            if (resetConfirmationPending) {
                StatsConfig.get().reset()
                updateLines()
            }
            resetConfirmationPending = !resetConfirmationPending
            resetButton.message = Text.literal(if (resetConfirmationPending) "Tout effacer ?" else RESET_TEXT)
        }.dimensions(centerX - 105, buttonY, 100, 20).build()
        addDrawableChild(resetButton)

        // Bouton Fermer
        addDrawableChild(ButtonWidget.builder(Text.literal("Fermer")) { _ ->
            close()
        }.dimensions(centerX + 5, buttonY, 100, 20).build())

        updateLines()
    }

    override fun tick() {
        // Le bot peut finir une station pendant que l'ecran est ouvert
        ticks++
        if (ticks % 20 == 0) updateLines()
    }

    /**
     * Prepare le texte de l'ecran et la limite de defilement.
     */
    private fun updateLines() {
        lines = buildLines()
        val contentHeight = lines.sumOf { LINE_HEIGHT + it.spaceAfter }
        val hiddenHeight = contentHeight - (contentBottom() - CONTENT_TOP)
        maxScrollOffset = maxOf(0, (hiddenHeight + LINE_HEIGHT - 1) / LINE_HEIGHT)
        scrollOffset = scrollOffset.coerceIn(0, maxScrollOffset)
    }

    private fun contentBottom(): Int = height - 45

    private fun buildLines(): List<Line> = buildList {
        val stats = StatsConfig.get()
        val config = AgriBotClient.config
        val selectedPlant = config.selectedPlant

        fun title(text: String, color: Int) = add(Line(text, color, spaceAfter = 4))
        fun money(value: Double) = "${stats.formatNumber(value)} $"
        fun profitColor(profit: Double) = if (profit >= 0) GREEN else RED

        // === Section Statistiques Globales ===
        title("--- Statistiques Globales ---", 0xFFFF55)
        add(Line("Sessions completes:", right = stats.formatNumber(stats.totalSessions)))
        add(Line("Stations traitees:", right = stats.formatNumber(stats.totalStationsCompleted), spaceAfter = 4))
        add(Line("Revenu total:", right = money(stats.totalRevenue), rightColor = GREEN))
        add(Line("Cout graines:", right = "-${money(stats.totalCost)}", rightColor = RED))
        add(Line("Profit net:", right = money(stats.totalProfit), rightColor = profitColor(stats.totalProfit), spaceAfter = 10))

        // === Section Plante Actuelle ===
        title("--- Plante Actuelle: $selectedPlant ---", 0x55FFFF)
        PlantEconomics.get(selectedPlant)?.let { plant ->
            add(Line("Cout graine/station:", GRAY, money(plant.cost), LABEL))
            add(Line("Revenu/station:", GRAY, money(plant.revenue), LABEL))
            add(Line("Profit/station:", GRAY, money(plant.profit), profitColor(plant.profit), spaceAfter = 4))
        }
        val plantStats = stats.plantStats[selectedPlant]
        if (plantStats != null) {
            add(Line("Sessions:", right = stats.formatNumber(plantStats.sessions)))
            add(Line("Stations:", right = stats.formatNumber(plantStats.stations)))
            add(Line("Profit:", right = money(plantStats.profit), rightColor = profitColor(plantStats.profit), spaceAfter = 10))
        } else {
            add(Line("Aucune statistique pour $selectedPlant", GRAY, spaceAfter = 10))
        }

        // === Section Historique par Plante ===
        if (stats.plantStats.isNotEmpty()) {
            title("--- Historique par Plante ---", 0xFF55FF)
            val sortedPlants = stats.plantStats.entries.sortedByDescending { it.value.profit }
            sortedPlants.forEachIndexed { index, (plantName, plant) ->
                add(Line(
                    "$plantName ${plant.sessions}s/${plant.stations}st", profitColor(plant.profit),
                    money(plant.profit), profitColor(plant.profit),
                    spaceAfter = if (index == sortedPlants.lastIndex) 10 else 2
                ))
            }
        }

        // === Section Classement: profit par heure de croissance pour une station ===
        title("--- Profit par heure (boost ${AgriConfig.formatBoost(config.growthBoost)}%) ---", 0xFFAA00)
        PlantEconomics.getAllSortedByProfitPerHour(config.growthBoost).forEachIndexed { index, (plantName, profit) ->
            val growth = Plants.get(plantName)?.let { Plants.formatTemps(it.tempsTotalCroissance(config.growthBoost)) } ?: ""
            add(Line(
                "${index + 1}. $plantName ($growth)", if (plantName == selectedPlant) 0x55FFFF else LABEL,
                "${money(profit)}/h", profitColor(profit)
            ))
        }
    }

    override fun renderBackground(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        context.fillGradient(0, 0, width, height, 0xC0101010.toInt(), 0xD0101010.toInt())
    }

    override fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val centerX = width / 2

        // Titre
        context.drawCenteredTextWithShadow(textRenderer, title, centerX, 10, 0xFFFFFF)

        // Zone de contenu scrollable: seules les lignes entierement visibles sont dessinees
        var currentY = CONTENT_TOP - (scrollOffset * LINE_HEIGHT)
        for (line in lines) {
            if (currentY >= CONTENT_TOP && currentY + LINE_HEIGHT <= contentBottom()) {
                context.drawTextWithShadow(textRenderer, line.left, centerX - HALF_WIDTH, currentY, line.leftColor)
                val rightX = centerX + HALF_WIDTH - textRenderer.getWidth(line.right)
                context.drawTextWithShadow(textRenderer, line.right, rightX, currentY, line.rightColor)
            }
            currentY += LINE_HEIGHT + line.spaceAfter
        }

        // Indicateur de scroll si necessaire
        if (maxScrollOffset > 0) {
            val scrollPercent = scrollOffset.toFloat() / maxScrollOffset
            val trackHeight = contentBottom() - CONTENT_TOP
            val scrollBarHeight = 50
            val scrollBarY = CONTENT_TOP + ((trackHeight - scrollBarHeight) * scrollPercent).toInt()

            // Barre de scroll
            context.fill(width - 8, CONTENT_TOP, width - 4, contentBottom(), 0x40FFFFFF)
            context.fill(width - 7, scrollBarY, width - 5, scrollBarY + scrollBarHeight, 0xFFAAAAAA.toInt())

            // Instructions de scroll
            context.drawTextWithShadow(textRenderer, "Scroll: molette", width - 90, height - 40, 0x666666)
        }

        super.render(context, mouseX, mouseY, delta)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        val newOffset = scrollOffset - (verticalAmount * SCROLL_LINES).toInt()
        scrollOffset = newOffset.coerceIn(0, maxScrollOffset)
        return true
    }

    override fun close() {
        client?.setScreen(parent)
    }

    override fun shouldPause(): Boolean = false

    companion object {
        private const val RESET_TEXT = "Reinitialiser"
        private const val CONTENT_TOP = 30
        private const val LINE_HEIGHT = 12
        private const val SCROLL_LINES = 3  // Lignes par cran de molette
        private const val HALF_WIDTH = 130

        private const val WHITE = 0xFFFFFF
        private const val LABEL = 0xAAAAAA
        private const val GRAY = 0x888888
        private const val GREEN = 0x55FF55
        private const val RED = 0xFF5555
    }
}
