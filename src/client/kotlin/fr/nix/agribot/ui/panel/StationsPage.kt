package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.bot.ManualAction
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.walk.StationPlan
import fr.nix.agribot.ui.kit.Block
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Buttons
import fr.nix.agribot.ui.kit.Control
import fr.nix.agribot.ui.kit.Field
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.Toggle
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tooltip
import fr.nix.agribot.ui.kit.tr
import net.minecraft.client.gui.widget.ClickableWidget

/** Liste des homes, dans l'ordre de visite, et plan des stations que le bot fait à pied autour de chacun. */
class StationsPage(panel: AgriScreen) : Page(panel) {
    /** Une ligne peut exister sans nom, le temps que le joueur l'écrive : elle n'est pas encore enregistrée */
    private class Row(var station: Station) {
        val hasPlan: Boolean get() = station.pots.size > 1
    }

    private var rows = settings.stations.map(::Row).toMutableList()
    private var saved = settings.stations
    private var fields: List<Field> = emptyList()

    /** Home autour duquel chercher des stations */
    private var center = settings.stations.firstOrNull { it.pots.isEmpty() }?.name.orEmpty()

    // Série de stations numérotées
    private var prefix = "station"
    private var first = 1
    private var last = 10

    override fun version(): Any {
        // Liste changée ailleurs, par exemple par une remise à zéro des réglages
        if (settings.stations != saved) {
            saved = settings.stations
            rows = saved.map(::Row).toMutableList()
        }
        // Le titre d'un plan porte le nom du home
        return rows.toList() to rows.filter { it.hasPlan }.map { it.station.name }
    }

    private fun save() {
        val stations = rows.map { it.station }.filter { it.name.isNotEmpty() }
        saved = stations
        edit { it.copy(stations = stations) }
        saved = settings.stations
    }

    override fun build(): Block {
        val lines = rows.mapIndexed { index, row -> StationRow(index, row) }
        fields = lines.map { it.field }
        val forget = Button({ tr("agribot.stations.forget") }, Icon.REFRESH, ButtonStyle.QUIET) { panel.confirm("agribot.stations.forget") { core.ledger.forgetStations() } }
        return column {
            neighbours()
            card(tr("agribot.stations.list"), Icon.STATIONS, action = forget.takeIf { rows.isNotEmpty() }, gap = 3) {
                paragraph { tr("agribot.stations.hint") }
                lines.forEach(::add)
                add(Buttons(listOf(Button({ tr("agribot.stations.add") }, Icon.PLUS, enabled = { rows.size < Settings.MAX_STATIONS }) { addRow() })))
            }
            rows.filter { it.hasPlan }.forEach { plan(it) }
            card(tr("agribot.stations.series"), Icon.PLUS) {
                paragraph { tr("agribot.stations.series.hint") }
                setting("agribot.stations.prefix", Field(tr("agribot.stations.prefix"), { prefix }, 28) { text ->
                    text.none { it.isWhitespace() }.also { isValid -> if (isValid) prefix = text }
                })
                setting("agribot.stations.range", rangeField("agribot.stations.first", { first }) { first = it }, rangeField("agribot.stations.last", { last }) { last = it }, width = 110)
                buttons(Button({ series().size.let { if (it == 1) tr("agribot.stations.add") else tr("agribot.stations.add_series", it) } }, Icon.PLUS, enabled = { series().isNotEmpty() }) { addSeries() })
            }
        }
    }

    /** Le bot trouve lui-même les stations autour d'un home */
    private fun BlockList.neighbours() = card(tr("agribot.stations.around"), Icon.MOVE) {
        val field = Field(tr("agribot.stations.around.home"), { center }, 32, tr("agribot.stations.placeholder")) { text ->
            homeName(text)?.also { center = it } != null
        }
        paragraph { tr("agribot.stations.around.hint") }
        setting("agribot.stations.around.home", field)
        paragraph(Theme.TEXT_FAINT) { if (panel.canPerform) "" else tr("agribot.action.unavailable") }
        // Le nom en cours de frappe compte déjà
        buttons(Button({ tr("agribot.stations.find") }, Icon.STATIONS, enabled = { panel.canPerform && !homeName(field.text).isNullOrEmpty() }) {
            panel.perform(ManualAction.FindStations(center))
        })
    }

    private fun BlockList.plan(row: Row) {
        val home = row.station.name
        val findAgain = Button({ tr("agribot.stations.find_again") }, Icon.REFRESH, ButtonStyle.QUIET, enabled = { panel.canPerform }) { panel.perform(ManualAction.FindStations(home)) }
        card(tr("agribot.stations.map", home), Icon.STATIONS, findAgain) {
            paragraph { tr("agribot.stations.map.hint") }
            val floors = StationPlan.floors(row.station.pots.map { it.spot })
            for (floor in floors) {
                if (floors.size > 1) paragraph { tr("agribot.stations.map.height", floor.first().y) }
                add(StationMap(floor, { row.station }, panel::showTooltip) { pot ->
                    row.station = row.station.copy(pots = row.station.pots.map { if (it.spot == pot) it.copy(enabled = !it.enabled) else it })
                    save()
                })
            }
        }
    }

    private fun rangeField(key: String, value: () -> Int, change: (Int) -> Unit) = Field(tr(key), { value().toString() }, 3) { text ->
        val number = text.trim().toIntOrNull()?.takeIf { it in 0..999 }
        number?.let(change)
        number != null
    }.tooltip(tr(key))

    private fun addRow() {
        rows.add(Row(Station()))
        panel.rebuild()
        panel.type(fields.last())
    }

    /** Stations de la série qui ne sont pas encore dans la liste */
    private fun series(): List<String> {
        val known = rows.map { it.station.name.lowercase() }.toSet()
        return (first..last).map { "$prefix$it" }.filter { it.lowercase() !in known }.take(Settings.MAX_STATIONS - rows.size)
    }

    private fun addSeries() {
        series().forEach { rows.add(Row(Station(it))) }
        save()
    }

    private fun move(index: Int, step: Int) {
        val target = index + step
        if (target !in rows.indices) return
        rows.add(target, rows.removeAt(index))
        save()
    }

    private fun remove(index: Int) {
        rows.removeAt(index)
        save()
    }

    /** Interrupteur, numéro, nom, nombre de stations, puis les boutons pour déplacer et supprimer. */
    private inner class StationRow(private val index: Int, private val row: Row) : Block() {
        private val toggle = Toggle({ tr("agribot.stations.enabled", row.station.name) }, { row.station.enabled }) {
            row.station = row.station.copy(enabled = it)
            save()
        }.tooltip(tr("agribot.stations.enabled.hint"))
        val field = Field(tr("agribot.stations.name", index + 1), { row.station.name }, 32, tr("agribot.stations.placeholder")) { text -> rename(text) }
        private val buttons = listOf<Control>(
            Button({ tr("agribot.stations.up") }, Icon.UP, ButtonStyle.QUIET, iconOnly = true, enabled = { index > 0 }) { move(index, -1) },
            Button({ tr("agribot.stations.down") }, Icon.DOWN, ButtonStyle.QUIET, iconOnly = true, enabled = { index < rows.lastIndex }) { move(index, 1) },
            Button({ tr("agribot.stations.remove") }, Icon.TRASH, ButtonStyle.QUIET, iconOnly = true) { remove(index) },
        )

        private fun rename(text: String): Boolean {
            val name = homeName(text)
            if (name.isNullOrEmpty() || rows.any { it !== row && it.station.name.equals(name, ignoreCase = true) }) return false
            row.station = row.station.copy(name = name)
            save()
            return true
        }

        /** Vide pour une station seule */
        private fun count(): String {
            if (!row.hasPlan) return ""
            val total = row.station.pots.size
            val active = row.station.pots.count { it.enabled }
            return if (active == total) tr("agribot.stations.count", total) else tr("agribot.stations.count_active", active, total)
        }

        override fun layout(p: Painter): Int {
            toggle.refresh()
            field.refresh()
            toggle.setDimensionsAndPosition(toggle.preferredWidth(p), Control.HEIGHT, x, y)
            var right = x + width
            for (button in buttons.asReversed()) {
                button.refresh()
                right -= Control.HEIGHT - 2
                button.setDimensionsAndPosition(Control.HEIGHT - 2, Control.HEIGHT, right, y)
            }
            val left = x + NAME_LEFT
            val count = count()
            if (count.isNotEmpty()) right -= p.width(count) + 8
            field.setDimensionsAndPosition(right - left - 3, Control.HEIGHT, left, y)
            return Control.HEIGHT
        }

        override fun draw(p: Painter) {
            p.textRight("${index + 1}", x + NAME_LEFT - 4, y + 5, Theme.TEXT_FAINT)
            p.text(count(), field.right + 5, y + 5, Theme.TEXT_DIM)
            widgets.forEach { it.render(p.context, p.mouseX, p.mouseY, p.delta) }
        }

        override val widgets: List<ClickableWidget> = listOf(toggle, field) + buttons
    }

    private companion object {
        const val NAME_LEFT = 46
    }
}
