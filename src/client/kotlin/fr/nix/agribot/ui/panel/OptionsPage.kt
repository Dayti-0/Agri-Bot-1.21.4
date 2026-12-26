package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.config.AlertSettings
import fr.nix.agribot.core.config.HudCorner
import fr.nix.agribot.core.config.HudSettings
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.ui.kit.Banner
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tr
import net.minecraft.util.Util

/** Affichage en jeu, alertes et fichiers. */
class OptionsPage(panel: AgriScreen) : Page(panel) {
    /** Fichiers de la version 1, relus seulement quand la page est construite */
    private var hasOldFiles = core.legacy.oldFiles().isNotEmpty()

    override fun version() = hasOldFiles

    override fun build() = column {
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
}
