package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.bot.ManualAction
import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.ChestRole
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Field
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Setting
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tr
import fr.nix.agribot.ui.roleButton

/** Coffres que le bot rejoint à pied, coffres qui ont leur propre home, et gestion des seaux. */
class ChestsPage(panel: AgriScreen) : Page(panel) {
    /** Home autour duquel chercher des coffres */
    private var center = settings.stations.firstOrNull()?.name.orEmpty()

    /** Le nom de chaque coffre est écrit à la construction de la page, ses rôles sont relus à chaque image */
    override fun version() = settings.chests.map { it.spot to it.home }

    override fun build() = column {
        near()
        card(tr("agribot.chests.homes"), Icon.HOME) {
            paragraph { tr("agribot.chests.homes.hint") }
            setting("agribot.chests.buckets", homeField("agribot.chests.buckets", { it.homes.buckets }) { copy(homes = homes.copy(buckets = it)) })
            setting("agribot.chests.backup", homeField("agribot.chests.backup", { it.homes.backup }) { copy(homes = homes.copy(backup = it)) })
            setting("agribot.chests.seeds", homeField("agribot.chests.seeds", { it.homes.seeds }) { copy(homes = homes.copy(seeds = it)) })
            setting("agribot.chests.movement", homeField("agribot.chests.movement", { it.homes.movement }) { copy(homes = homes.copy(movement = it)) })
        }
        card(tr("agribot.buckets"), Icon.WATER) {
            setting("agribot.buckets.target", numberField("agribot.buckets.target", 1..16, { it.buckets.target }) { copy(buckets = buckets.copy(target = it)) }, width = 50)
            setting("agribot.buckets.single", toggle("agribot.buckets.single", { it.buckets.singleInMorning }) { copy(buckets = buckets.copy(singleInMorning = it)) })
            setting(
                "agribot.buckets.single_hours",
                clockField("agribot.buckets.single_hours", { it.buckets.singleStart }) { copy(buckets = buckets.copy(singleStart = it)) },
                clockField("agribot.buckets.single_hours", { it.buckets.singleEnd }) { copy(buckets = buckets.copy(singleEnd = it)) },
                width = CLOCKS,
            )
        }
    }

    /** Coffres posés près des stations, que le bot trouve lui-même ou que le joueur a choisis en les ouvrant */
    private fun BlockList.near() = card(tr("agribot.chests.near"), Icon.CHEST) {
        val field = Field(tr("agribot.chests.near.home"), { center }, 32, tr("agribot.stations.placeholder")) { text -> homeName(text)?.also { center = it } != null }
        paragraph { tr("agribot.chests.near.hint") }
        settings.chests.forEach { chest(it) }
        setting("agribot.chests.near.home", field)
        paragraph(Theme.TEXT_FAINT) { if (panel.canPerform) "" else tr("agribot.action.unavailable") }
        // Le nom en cours de frappe compte déjà
        buttons(Button({ tr("agribot.chests.find") }, Icon.CHEST, enabled = { panel.canPerform && !homeName(field.text).isNullOrEmpty() }) {
            panel.perform(ManualAction.FindChests(center))
        })
    }

    private fun BlockList.chest(shown: Chest) {
        fun current() = settings.chests.find { it.spot == shown.spot } ?: shown
        fun replaceWith(new: Chest?) = edit { it.copy(chests = it.chests.mapNotNull { chest -> if (chest.spot == shown.spot) new else chest }) }
        val roles = ChestRole.entries.map { role -> roleButton(role, { current().has(role) }) { replaceWith(current().with(role, !current().has(role))) } }
        val forget = Button({ tr("agribot.chests.forget") }, Icon.TRASH, ButtonStyle.QUIET, iconOnly = true) { replaceWith(null) }
        add(Setting(tr("agribot.chests.near.chest", shown.spot), tr("agribot.chests.near.from", shown.home), roles + forget, controlWidth = null))
    }
}

/** Largeur de deux heures côte à côte */
internal const val CLOCKS = 90
