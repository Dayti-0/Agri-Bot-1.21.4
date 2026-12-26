package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.plant.PlantPrice
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.text.Numbers
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Canvas
import fr.nix.agribot.ui.kit.Control
import fr.nix.agribot.ui.kit.Field
import fr.nix.agribot.ui.kit.Grid
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.Wide
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.itemStack
import fr.nix.agribot.ui.kit.tooltip
import fr.nix.agribot.ui.kit.tr

/** Plante cultivée, boost, durée de l'eau et prix. */
class CropPage(panel: AgriScreen) : Page(panel) {
    private enum class Sort { PROFIT, DURATION, NAME }

    private var sort = Sort.PROFIT

    override fun version() = listOf(sorted().map { it.id }, settings.crop.plant)

    override fun build() = column {
        card(tr("agribot.crop.growth"), Icon.CLOCK) {
            setting("agribot.crop.boost", boostField(), width = 70)
            setting("agribot.crop.water", choice("agribot.crop.water", Settings.WATER_DURATIONS, { it.crop.waterMinutes }, TimeText::minutes) { copy(crop = crop.copy(waterMinutes = it)) })
        }
        selectedPlant()
        plants()
    }

    private fun boostField() = Field(tr("agribot.crop.boost"), { Numbers.format(settings.crop.boost.toDouble(), 2) }, 6) { text ->
        val boost = Numbers.parse(text.trim().removeSuffix("%"))?.toFloat()?.takeIf { it <= Settings.MAX_BOOST }
        if (boost != null) edit { it.copy(crop = it.crop.copy(boost = boost)) }
        boost != null
    }.tooltip(tr("agribot.field.range", 0, Settings.MAX_BOOST.toInt()))

    // ------------------------------------------------------------ plante choisie

    private fun BlockList.selectedPlant() {
        val id = settings.crop.plant
        val icon = itemStack(settings.plant.seed)
        val reset = Button({ tr("agribot.crop.reset_prices") }, Icon.REFRESH, ButtonStyle.QUIET, enabled = { id in settings.prices }) { edit { it.copy(prices = it.prices - id) } }
        card(settings.plant.name, Icon.CROP, action = reset) {
            add(Canvas(20) { p ->
                val plant = settings.plant
                p.box(x, y, 20, 20, Theme.FIELD, Theme.FIELD_BORDER)
                p.item(icon, x + 2, y + 2)
                p.text(p.flow.clip(tr("agribot.crop.growth_time", TimeText.minutes(plant.growthMinutes(settings.crop.boost))), width - 26), x + 26, y + 1, Theme.TEXT)
                p.text(p.flow.clip(tr("agribot.crop.profit", Numbers.format(plant.profit), perHour(plant)), width - 26), x + 26, y + 12, if (plant.profit < 0) Theme.AMBER else Theme.TEXT_DIM)
            })
            setting("agribot.crop.cost", priceField("agribot.crop.cost", Plant::cost) { PlantPrice(it, settings.plant.revenue) }, width = 90)
            setting("agribot.crop.revenue", priceField("agribot.crop.revenue", Plant::revenue) { PlantPrice(settings.plant.cost, it) }, width = 90)
        }
    }

    private fun priceField(key: String, value: (Plant) -> Double, change: (Double) -> PlantPrice) =
        Field(tr(key), { Numbers.format(value(settings.plant), 2) }, 14) { text ->
            val amount = Numbers.parse(text)
            if (amount != null) setPrice(settings.plant.id, change(amount))
            amount != null
        }

    /** Un prix identique à celui du mod n'est pas enregistré : il suivra les prochaines versions */
    private fun setPrice(id: String, price: PlantPrice) = edit {
        val known = Plants.find(id)?.let { plant -> PlantPrice(plant.cost, plant.revenue) }
        it.copy(prices = if (price == known) it.prices - id else it.prices + (id to price))
    }

    private fun perHour(plant: Plant) = Numbers.short(plant.profitPerHour(settings.crop.boost))

    // ------------------------------------------------------------ liste

    private fun sorted(): List<Plant> = when (sort) {
        Sort.PROFIT -> settings.plantBook.byProfitPerHour(settings.crop.boost)
        Sort.DURATION -> settings.plantBook.plants.sortedBy { it.growthMinutes(settings.crop.boost) }
        Sort.NAME -> settings.plantBook.plants
    }

    private fun BlockList.plants() {
        val changeSort = Button({ tr("agribot.crop.sort.${sort.name.lowercase()}") }, Icon.DOWN, ButtonStyle.QUIET) {
            sort = Sort.entries[(sort.ordinal + 1) % Sort.entries.size]
        }.tooltip(tr("agribot.crop.sort.hint"))
        card(tr("agribot.crop.plants"), Icon.SEEDS, action = changeSort) {
            add(Grid(PLANT_WIDTH, 3, sorted().map { Wide(PlantButton(it.id, it.name, it.seed), PLANT_HEIGHT) }))
        }
    }

    /** Une plante de la liste. Ses chiffres suivent le boost et les prix. */
    private inner class PlantButton(private val id: String, name: String, seed: String) : Control({ name }) {
        private val icon = itemStack(seed)

        override fun preferredWidth(painter: Painter) = PLANT_WIDTH

        override fun onPress() = edit { it.copy(crop = it.crop.copy(plant = id)) }

        override fun draw(p: Painter) {
            val plant = settings.plantBook.find(id) ?: return
            val isSelected = settings.crop.plant == id
            p.box(x, y, width, height, if (isLit) Theme.HOVER else Theme.RAISED, if (isSelected) Theme.GREEN else if (isLit) Theme.HOVER else Theme.RAISED)
            p.item(icon, x + 4, y + 4)
            p.text(p.flow.clip(plant.name, width - 30), x + 25, y + 3, Theme.TEXT)
            val figures = tr("agribot.crop.figures", TimeText.minutes(plant.growthMinutes(settings.crop.boost)), perHour(plant))
            p.text(p.flow.clip(figures, width - 30), x + 25, y + 14, if (plant.profit < 0) Theme.AMBER else Theme.TEXT_DIM)
        }
    }

    private companion object {
        const val PLANT_WIDTH = 140
        const val PLANT_HEIGHT = 25
    }
}
