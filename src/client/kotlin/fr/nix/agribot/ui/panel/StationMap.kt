package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.walk.StationPlan
import fr.nix.agribot.ui.kit.Block
import fr.nix.agribot.ui.kit.Control
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.tr
import net.minecraft.client.gui.widget.ClickableWidget

/**
 * Les stations d'un même home vues du dessus, reliées dans l'ordre de visite.
 *
 * @param pots Stations à montrer : toutes, ou celles d'un même étage
 * @param station Relue à chaque image
 * @param toggle Le joueur a cliqué sur une station : la sauter, ou la remettre
 */
class StationMap(private val pots: List<Spot>, private val station: () -> Station, private val showTooltip: (String) -> Unit, private val toggle: (Spot) -> Unit) : Block() {
    private val tiles = pots.map { Tile(it) }
    private var plan = StationPlan(pots, TILE_WIDTH, TILE_WIDTH, TILE_HEIGHT)
    private var plannedWidth = -1

    override fun layout(p: Painter): Int {
        if (width != plannedWidth) {
            plan = StationPlan(pots, width, TILE_WIDTH, TILE_HEIGHT)
            plannedWidth = width
        }
        tiles.forEachIndexed { index, tile ->
            tile.refresh()
            tile.setDimensionsAndPosition(plan.tileWidth, plan.tileHeight, x + plan.tiles[index].x, y + plan.tiles[index].y)
        }
        return plan.height
    }

    override fun draw(p: Painter) {
        // Le bot va droit d'une station à la suivante, sans passer par celles qu'il saute
        val stops = station().pots.filter { it.enabled }.map { stop -> tiles.find { it.pot == stop.spot } }
        for ((from, to) in stops.zipWithNext()) {
            if (from != null && to != null) p.line(from.x + from.width / 2, from.y + from.height / 2, to.x + to.width / 2, to.y + to.height / 2, Theme.TEXT_FAINT)
        }
        tiles.forEach { it.render(p.context, p.mouseX, p.mouseY, p.delta) }
    }

    override val widgets: List<ClickableWidget> get() = tiles

    private inner class Tile(val pot: Spot) : Control({ tr("agribot.stations.enabled", station().stops.first { it.pot == pot }.name) }, enabled = { station().enabled }) {
        override fun preferredWidth(painter: Painter) = TILE_WIDTH

        override fun onPress() = toggle(pot)

        override fun draw(p: Painter) {
            val index = station().pots.indexOfFirst { it.spot == pot }
            val isVisited = active && station().pots[index].enabled
            val fill = if (isVisited) { if (isLit) Theme.GREEN_FILL_HOVER else Theme.GREEN_FILL } else if (isLit) Theme.HOVER else Theme.FIELD
            p.box(x, y, width, height, fill, if (isVisited) fill else Theme.FIELD_BORDER)
            if (plan.hasNumbers) p.textCentered("${index + 1}", x, width + 1, y + 3, if (isVisited) Theme.TEXT_ON_ACCENT else Theme.TEXT_FAINT)
            if (isHovered) showTooltip(listOf(station().stops[index].name, "x ${pot.x}, y ${pot.y}, z ${pot.z}", tr(if (isVisited) "agribot.stations.map.skip" else "agribot.stations.map.visit")).joinToString("\n"))
        }
    }

    private companion object {
        const val TILE_WIDTH = 17
        const val TILE_HEIGHT = 13
    }
}
