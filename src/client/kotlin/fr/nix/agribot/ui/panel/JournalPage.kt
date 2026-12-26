package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.journal.JournalEntry
import fr.nix.agribot.core.journal.Level
import fr.nix.agribot.core.journal.diagnostic
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.Block
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tooltip
import fr.nix.agribot.ui.kit.tr
import net.minecraft.client.MinecraftClient
import net.minecraft.util.Util

/** Ce que le mod a fait, de la ligne la plus récente à la plus ancienne. */
class JournalPage(panel: AgriScreen) : Page(panel) {
    private var onlyProblems = false
    private var copiedAt = 0L
    private val isCopied: Boolean get() = core.clock.millis() - copiedAt < COPIED_MS

    override fun build() = column {
        val filter = Button({ tr(if (onlyProblems) "agribot.journal.show_all" else "agribot.journal.show_problems") }, Icon.WARNING, ButtonStyle.QUIET) { onlyProblems = !onlyProblems }
        card(tr("agribot.journal"), Icon.JOURNAL, action = filter) {
            buttons(
                Button({ tr(if (isCopied) "agribot.journal.copied" else "agribot.journal.copy") }, { if (isCopied) Icon.CHECK else Icon.COPY }) { copyReport() }
                    .tooltip(tr("agribot.journal.copy.hint")),
                Button({ tr("agribot.button.open_folder") }, Icon.FOLDER) { Util.getOperatingSystem().open(core.folder) },
                Button({ tr("agribot.journal.clear") }, Icon.TRASH) { core.journal.clear() },
            )
            add(Lines())
        }
    }

    private fun copyReport() {
        MinecraftClient.getInstance().keyboard.clipboard = core.diagnostic(Versions.describe()) { it.tr() }
        copiedAt = core.clock.millis()
    }

    private class Line(val time: String, val text: String, val color: Int)

    /** Les lignes du journal. Elles ne sont mises en page que si elles changent, et seules les visibles sont dessinées. */
    private inner class Lines : Block() {
        private var lines: List<Line> = emptyList()
        private var laidOut: Any? = null

        override fun layout(p: Painter): Int {
            val key = Triple(core.journal.revision, onlyProblems, width)
            if (key != laidOut) {
                laidOut = key
                lines = core.journal.entries.asReversed().filter { !onlyProblems || it.level != Level.INFO }.flatMap { describe(it, p) }
            }
            return (lines.size * LINE).coerceAtLeast(LINE)
        }

        private fun describe(entry: JournalEntry, p: Painter): List<Line> {
            val color = when (entry.level) {
                Level.INFO -> Theme.TEXT_DIM
                Level.WARN -> Theme.AMBER
                Level.ERROR -> Theme.RED
            }
            val time = TimeText.preciseClock(entry.time, core.zone)
            return p.flow.wrap(core.secrets.redact(entry.text.tr()), width - TIME).mapIndexed { index, text -> Line(if (index == 0) time else "", text, color) }
        }

        override fun draw(p: Painter) {
            if (lines.isEmpty()) return p.text(tr("agribot.journal.empty"), x, y, Theme.TEXT_FAINT)
            val first = ((p.visibleTop - y) / LINE).coerceIn(0, lines.size)
            val last = ((p.visibleBottom - y) / LINE + 1).coerceIn(first, lines.size)
            for (index in first until last) {
                val line = lines[index]
                p.text(line.time, x, y + index * LINE, Theme.TEXT_FAINT)
                p.text(line.text, x + TIME, y + index * LINE, line.color)
            }
        }
    }

    private companion object {
        const val LINE = 10
        const val TIME = 52
        const val COPIED_MS = 2_000L
    }
}
