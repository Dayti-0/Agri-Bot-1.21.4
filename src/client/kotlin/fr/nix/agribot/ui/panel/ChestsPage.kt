package fr.nix.agribot.ui.panel

import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tr

/** Homes des coffres et gestion des seaux. */
class ChestsPage(panel: AgriScreen) : Page(panel) {
    override fun build() = column {
        card(tr("agribot.chests.homes"), Icon.CHEST) {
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
}

/** Largeur de deux heures côte à côte */
internal const val CLOCKS = 90
