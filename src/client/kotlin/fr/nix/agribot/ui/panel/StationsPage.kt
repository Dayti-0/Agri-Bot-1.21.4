package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.ui.kit.Block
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

/** Liste des stations, dans l'ordre de visite. */
class StationsPage(panel: AgriScreen) : Page(panel) {
    /** Une ligne peut exister sans nom, le temps que le joueur l'écrive : elle n'est pas encore enregistrée */
    private class Row(var name: String, var isEnabled: Boolean)

    private var rows = settings.stations.map { Row(it.name, it.enabled) }.toMutableList()
    private var saved = settings.stations
    private var fields: List<Field> = emptyList()

    // Série de stations numérotées
    private var prefix = "station"
    private var first = 1
    private var last = 10

    override fun version(): Any {
        // Liste changée ailleurs, par exemple par une remise à zéro des réglages
        if (settings.stations != saved) {
            saved = settings.stations
            rows = saved.map { Row(it.name, it.enabled) }.toMutableList()
        }
        return rows.toList()
    }

    private fun save() {
        val stations = rows.filter { it.name.isNotEmpty() }.map { Station(it.name, it.isEnabled) }
        saved = stations
        edit { it.copy(stations = stations) }
        saved = settings.stations
    }

    override fun build(): Block {
        val lines = rows.mapIndexed { index, row -> StationRow(index, row) }
        fields = lines.map { it.field }
        val forget = Button({ tr("agribot.stations.forget") }, Icon.REFRESH, ButtonStyle.QUIET) { panel.confirm("agribot.stations.forget") { core.ledger.forgetStations() } }
        return column {
            card(tr("agribot.stations.list"), Icon.STATIONS, action = forget.takeIf { rows.isNotEmpty() }, gap = 3) {
                paragraph { tr("agribot.stations.hint") }
                lines.forEach(::add)
                add(Buttons(listOf(Button({ tr("agribot.stations.add") }, Icon.PLUS, enabled = { rows.size < Settings.MAX_STATIONS }) { addRow() })))
            }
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

    private fun rangeField(key: String, value: () -> Int, change: (Int) -> Unit) = Field(tr(key), { value().toString() }, 3) { text ->
        val number = text.trim().toIntOrNull()?.takeIf { it in 0..999 }
        number?.let(change)
        number != null
    }.tooltip(tr(key))

    private fun addRow() {
        rows.add(Row("", true))
        panel.rebuild()
        panel.type(fields.last())
    }

    /** Stations de la série qui ne sont pas encore dans la liste */
    private fun series(): List<String> {
        val known = rows.map { it.name.lowercase() }.toSet()
        return (first..last).map { "$prefix$it" }.filter { it.lowercase() !in known }.take(Settings.MAX_STATIONS - rows.size)
    }

    private fun addSeries() {
        series().forEach { rows.add(Row(it, true)) }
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

    /** Interrupteur, numéro, nom, puis les boutons pour déplacer et supprimer. */
    private inner class StationRow(private val index: Int, private val row: Row) : Block() {
        private val toggle = Toggle({ tr("agribot.stations.enabled", row.name) }, { row.isEnabled }) {
            row.isEnabled = it
            save()
        }.tooltip(tr("agribot.stations.enabled.hint"))
        val field = Field(tr("agribot.stations.name", index + 1), { row.name }, 32, tr("agribot.stations.placeholder")) { text -> rename(text) }
        private val buttons = listOf<Control>(
            Button({ tr("agribot.stations.up") }, Icon.UP, ButtonStyle.QUIET, iconOnly = true, enabled = { index > 0 }) { move(index, -1) },
            Button({ tr("agribot.stations.down") }, Icon.DOWN, ButtonStyle.QUIET, iconOnly = true, enabled = { index < rows.lastIndex }) { move(index, 1) },
            Button({ tr("agribot.stations.remove") }, Icon.TRASH, ButtonStyle.QUIET, iconOnly = true) { remove(index) },
        )

        private fun rename(text: String): Boolean {
            val name = text.trim().removePrefix("/home ").trim()
            val isValid = name.isNotEmpty() && name.none { it.isWhitespace() } && rows.none { it !== row && it.name.equals(name, ignoreCase = true) }
            if (isValid) {
                row.name = name
                save()
            }
            return isValid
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
            field.setDimensionsAndPosition(right - left - 3, Control.HEIGHT, left, y)
            return Control.HEIGHT
        }

        override fun draw(p: Painter) {
            p.textRight("${index + 1}", x + NAME_LEFT - 4, y + 5, Theme.TEXT_FAINT)
            widgets.forEach { it.render(p.context, p.mouseX, p.mouseY, p.delta) }
        }

        override val widgets: List<ClickableWidget> = listOf(toggle, field) + buttons
    }

    private companion object {
        const val NAME_LEFT = 46
    }
}
