package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.stats.ChartScale
import fr.nix.agribot.core.stats.PlantTotals
import fr.nix.agribot.core.stats.SessionSummary
import fr.nix.agribot.core.text.Numbers
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Canvas
import fr.nix.agribot.ui.kit.Grid
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.itemStack
import fr.nix.agribot.ui.kit.tr
import net.minecraft.item.ItemStack
import java.time.Instant
import kotlin.math.roundToInt

/** Ce que la ferme a rapporté. */
class StatsPage(panel: AgriScreen) : Page(panel) {
    private val stats get() = core.stats.stats

    override fun version() = stats

    override fun build() = column {
        if (stats.isEmpty) {
            card(tr("agribot.stats"), Icon.STATS) { paragraph { tr("agribot.stats.empty") } }
            return@column
        }
        val total = stats.total
        add(Grid(86, 6, listOf(
            tile("agribot.stats.profit", Icon.COIN) { money(total.profit) },
            tile("agribot.stats.revenue", Icon.PLUS) { money(total.revenue) },
            tile("agribot.stats.cost", Icon.MINUS) { money(total.cost) },
            tile("agribot.stats.harvests", Icon.CROP) { Numbers.format(total.harvested) },
            tile("agribot.stats.plantings", Icon.SEEDS) { Numbers.format(total.planted) },
            tile("agribot.stats.sessions", Icon.CLOCK) { Numbers.format(stats.sessions) },
        ), maxColumns = 3))
        if (stats.recent.isNotEmpty()) card(tr("agribot.stats.recent"), Icon.STATS) { add(Canvas(CHART_HEIGHT) { p -> drawChart(p, stats.recent) }) }
        plants()
        card {
            paragraph { tr("agribot.stats.since", TimeText.date(Instant.ofEpochMilli(stats.since), core.zone)) }
            buttons(Button({ tr("agribot.stats.reset") }, Icon.TRASH) { panel.confirm("agribot.stats.reset") { core.stats.reset() } })
        }
    }

    private fun money(value: Double) = "${Numbers.short(value)} $"

    private fun plantName(id: String) = settings.plantBook.find(id)?.name ?: id

    // ------------------------------------------------------------ graphique

    /** Une barre par passage : au-dessus de la ligne de zéro pour un gain, en dessous pour une perte */
    private fun Canvas.drawChart(p: Painter, sessions: List<SessionSummary>) {
        val scale = ChartScale(sessions.map { it.profit })
        val labels = scale.ticks.map { it to Numbers.short(it) }
        val left = x + labels.maxOf { p.width(it.second) } + 6
        val plotWidth = x + width - left
        val top = y + 4
        val plotHeight = height - 4 - 14
        fun level(value: Double) = top + ((1 - scale.position(value)) * plotHeight).roundToInt()

        for ((tick, label) in labels) {
            p.rect(left, level(tick), plotWidth, 1, if (tick == 0.0) Theme.TEXT_FAINT else Theme.TRACK)
            p.text(label, left - 6 - p.width(label), level(tick) - 3, Theme.TEXT_FAINT)
        }

        // Les passages les plus récents d'abord, quand la place manque
        val shown = sessions.takeLast(plotWidth / MIN_SLOT)
        val slot = (plotWidth / shown.size).coerceAtMost(MAX_SLOT)
        val zero = level(0.0)
        shown.forEachIndexed { index, session ->
            val barLeft = left + index * slot + 1
            val isHovered = p.isMouseIn(left + index * slot, y, slot, height)
            if (isHovered) {
                p.rect(left + index * slot, top, slot, plotHeight, Theme.alpha(Theme.TEXT, 0x18))
                panel.showTooltip(sessionDetails(session))
            }
            drawBar(p, barLeft, slot - 2, zero, level(session.profit), if (session.profit < 0) Theme.CHART_LOSS else Theme.CHART_GAIN)
        }
        val dates = listOf(shown.first(), shown.last()).map { TimeText.day(Instant.ofEpochMilli(it.endedAt), core.zone) }
        p.text(dates[0], left, y + height - 8, Theme.TEXT_FAINT)
        val last = (left + shown.size * slot - p.width(dates[1])).coerceAtLeast(left + p.width(dates[0]) + 8)
        if (shown.size > 1) p.text(dates[1], last, y + height - 8, Theme.TEXT_FAINT)
    }

    /** Barre posée sur la ligne de zéro, à l'extrémité arrondie. Un petit montant garde au moins un pixel. */
    private fun drawBar(p: Painter, left: Int, width: Int, zero: Int, end: Int, color: Int) {
        val isGain = end <= zero
        val length = kotlin.math.abs(zero - end).coerceAtLeast(1)
        val from = if (isGain) zero - length else zero + 1
        if (width < 4 || length < 3) return p.rect(left, from, width, length, color)
        p.rect(left + 1, if (isGain) from else from + length - 1, width - 2, 1, color)
        p.rect(left, if (isGain) from + 1 else from, width, length - 1, color)
    }

    private fun sessionDetails(session: SessionSummary): String {
        val end = Instant.ofEpochMilli(session.endedAt)
        return listOfNotNull(
            "${TimeText.day(end, core.zone)} ${TimeText.clock(end, core.zone)} - ${plantName(session.plant)}",
            tr("agribot.stats.session.profit", Numbers.format(session.profit)),
            tr("agribot.stats.session.work", session.harvested, session.planted, session.watered),
            if (session.skipped > 0) tr("agribot.stats.session.skipped", session.skipped) else null,
            tr("agribot.stats.session.duration", TimeText.countdown((session.endedAt - session.startedAt) / 1000)),
        ).joinToString("\n")
    }

    // ------------------------------------------------------------ tableau

    private class Line(val name: String, val icon: ItemStack?, val totals: PlantTotals)

    private fun BlockList.plants() {
        if (stats.plants.isEmpty()) return
        val lines = stats.plants.entries.sortedByDescending { it.value.profit }.map { (id, totals) ->
            val plant: Plant? = settings.plantBook.find(id)
            Line(plant?.name ?: id, plant?.let { itemStack(it.seed) }, totals)
        }
        card(tr("agribot.stats.plants"), Icon.CROP, gap = 0) {
            add(Canvas(12) { p -> drawRow(p, HEADERS.map { tr(it) }, y + 1) { Theme.TEXT_FAINT } })
            lines.forEach { line ->
                add(Canvas(18) { p ->
                    p.rect(x, y, width, 1, Theme.CARD_BORDER)
                    line.icon?.let { p.item(it, x, y + 1) }
                    val cells = listOf(line.name, Numbers.format(line.totals.harvested), money(line.totals.revenue), money(line.totals.cost), money(line.totals.profit))
                    drawRow(p, cells, y + 6) { column -> if (column == 0 || column == HEADERS.lastIndex) Theme.TEXT else Theme.TEXT_DIM }
                })
            }
        }
    }

    /** Colonnes alignées à droite, sauf le nom. Les moins utiles disparaissent quand la place manque. */
    private fun Canvas.drawRow(p: Painter, cells: List<String>, top: Int, color: (Int) -> Int) {
        val columns = if (width >= WIDE_TABLE) listOf(4, 3, 2, 1) else listOf(4, 1)
        var right = x + width
        for (column in columns) {
            p.textRight(cells[column], right, top, color(column))
            right -= COLUMN
        }
        p.text(p.flow.clip(cells[0], right - x - 20), x + 20, top, color(0))
    }

    private companion object {
        const val CHART_HEIGHT = 96
        const val MIN_SLOT = 6

        /** 24 pixels de barre au plus, et 2 pixels de vide */
        const val MAX_SLOT = 26
        const val COLUMN = 62
        const val WIDE_TABLE = 340
        val HEADERS = listOf("agribot.stats.column.plant", "agribot.stats.column.harvests", "agribot.stats.column.revenue", "agribot.stats.column.cost", "agribot.stats.column.profit")
    }
}
