package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.config.AlertSettings
import fr.nix.agribot.core.config.HudCorner
import fr.nix.agribot.core.config.HudSettings
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.ui.kit.Banner
import fr.nix.agribot.ui.kit.Block
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.Control
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Paragraph
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tr
import net.minecraft.util.Util

/** Mode du mod, affichage en jeu, alertes et fichiers. */
class OptionsPage(panel: AgriScreen) : Page(panel) {
    /** Fichiers de la version 1, relus seulement quand la page est construite */
    private var hasOldFiles = core.legacy.oldFiles().isNotEmpty()

    override fun version() = hasOldFiles

    override fun build() = column {
        card(tr("agribot.mode"), Icon.SETTINGS) {
            paragraph(Theme.AMBER, Icon.WARNING) { tr("agribot.mode.rules") }
            Mode.entries.forEach { add(ModeCard(it)) }
        }
        card(tr("agribot.hud"), Icon.SHOW) {
            setting("agribot.hud.visible", toggle("agribot.hud.visible", { it.hud.visible }) { hud { copy(visible = it) } })
            setting("agribot.hud.corner", choice("agribot.hud.corner", HudCorner.entries, { it.hud.corner }, { tr("agribot.hud.corner.${it.name.lowercase()}") }) { hud { copy(corner = it) } })
            setting("agribot.hud.idle", toggle("agribot.hud.idle", { it.hud.idle }) { hud { copy(idle = it) } })
        }
        card(tr("agribot.alerts"), Icon.BELL) {
            setting("agribot.alerts.toasts", toggle("agribot.alerts.toasts", { it.alerts.toasts }) { alerts { copy(toasts = it) } })
            setting("agribot.alerts.sounds", toggle("agribot.alerts.sounds", { it.alerts.sounds }) { alerts { copy(sounds = it) } })
            setting("agribot.alerts.attention", toggle("agribot.alerts.attention", { it.alerts.attention }) { alerts { copy(attention = it) } })
        }
        files()
        card(tr("agribot.about"), Icon.INFO) {
            paragraph { tr("agribot.about.version", Versions.mod) }
            paragraph { tr("agribot.about.key", panel.openKeyName) }
        }
    }

    private fun Settings.hud(change: HudSettings.() -> HudSettings) = copy(hud = hud.change())
    private fun Settings.alerts(change: AlertSettings.() -> AlertSettings) = copy(alerts = alerts.change())

    private fun BlockList.files() = card(tr("agribot.files"), Icon.FOLDER) {
        paragraph { tr("agribot.files.hint", core.folder.toString()) }
        if (hasOldFiles) {
            val delete = Button({ tr("agribot.files.delete_old") }, Icon.TRASH) {
                panel.confirm("agribot.files.delete_old") {
                    core.legacy.deleteOldFiles()
                    hasOldFiles = core.legacy.oldFiles().isNotEmpty()
                }
            }
            add(Banner({ Theme.AMBER }, Icon.WARNING, { tr("agribot.files.old") }, delete))
        }
        buttons(Button({ tr("agribot.button.open_folder") }, Icon.FOLDER) { Util.getOperatingSystem().open(core.folder) })
    }

    /** Un mode à choisir, avec ce qu'il implique. */
    private inner class ModeCard(private val mode: Mode) : Block() {
        private val key = "agribot.mode.${mode.name.lowercase()}"
        private val text = Paragraph { tr("$key.hint") }
        private val isCurrent get() = settings.mode == mode

        private val control = object : Control({ tr(key) }) {
            override fun preferredWidth(painter: Painter) = 0

            override fun onPress() = edit { it.copy(mode = mode) }

            override fun draw(p: Painter) {
                p.box(x, y, width, height, if (isLit) Theme.HOVER else Theme.RAISED, if (isCurrent) Theme.GREEN else if (isLit) Theme.HOVER else Theme.RAISED)
                p.box(x + 7, y + 7, 7, 7, if (isCurrent) Theme.GREEN else Theme.FIELD, if (isCurrent) Theme.GREEN else Theme.TEXT_FAINT)
                p.text(tr(key), x + 20, y + 7, Theme.TEXT)
                text.draw(p)
            }
        }

        override fun layout(p: Painter): Int {
            val height = 20 + text.place(p, x + 20, y + 19, width - 28) + 7
            control.refresh()
            control.setDimensionsAndPosition(width, height, x, y)
            return height
        }

        override fun draw(p: Painter) = control.render(p.context, p.mouseX, p.mouseY, p.delta)

        override val widgets = listOf(control)
    }
}
