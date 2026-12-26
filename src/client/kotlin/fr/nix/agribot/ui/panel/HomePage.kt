package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.bot.ManualAction
import fr.nix.agribot.core.bot.Phase
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.farm.Stage
import fr.nix.agribot.core.farm.StationStatus
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.farm.Work
import fr.nix.agribot.core.text.Numbers
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.Banner
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Buttons
import fr.nix.agribot.ui.kit.Canvas
import fr.nix.agribot.ui.kit.Choice
import fr.nix.agribot.ui.kit.Control
import fr.nix.agribot.ui.kit.Grid
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.Wide
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tooltip
import fr.nix.agribot.ui.kit.tr
import java.time.Instant

/** Accueil : ce que fait le bot, ce qu'il va faire, et l'état de chaque station. */
class HomePage(panel: AgriScreen) : Page(panel) {
    private val bot get() = core.bot

    /** Attente choisie avant le démarrage, en minutes */
    private var delay = 0

    override fun version() = listOf(settings.activeStations, core.problems, settings.mode, core.ledger.wasInterrupted)

    override fun build() = column {
        if (core.ledger.wasInterrupted && settings.mode == Mode.BOT) interrupted()
        headline()
        if (settings.activeStations.isNotEmpty()) stations()
        totals()
        if (settings.mode == Mode.BOT) manualActions()
    }

    /** Réglages à corriger, chacun avec un bouton vers la bonne page */
    private fun BlockList.problems() {
        for (problem in core.problems) {
            val fix = Button({ tr("agribot.button.fix") }) { panel.show(Tab.of(problem.page)) }
            add(Banner({ if (problem.blocking) Theme.AMBER else Theme.TEXT_FAINT }, if (problem.blocking) Icon.WARNING else Icon.INFO, { problem.text.tr() }, fix))
        }
    }

    /** Le jeu a été fermé pendant le travail du bot : proposer de reprendre, sans jamais le faire tout seul */
    private fun BlockList.interrupted() {
        val resume = Button({ tr("agribot.button.resume") }, Icon.PLAY) { bot.start() }
        add(Banner({ Theme.BLUE }, Icon.INFO, { tr("agribot.home.interrupted") }, resume))
    }

    // ------------------------------------------------------------ état du bot

    private val start = Button({ tr(if (delay == 0) "agribot.button.start" else "agribot.button.schedule") }, Icon.PLAY, ButtonStyle.PRIMARY, enabled = panel::canStart) { bot.start(delay) }
    private val startEverything = Button({ tr("agribot.button.full_tour") }, Icon.REFRESH, enabled = panel::canStart) { bot.start(delay, everything = true) }
        .tooltip(tr("agribot.button.full_tour.hint"))
    private val delayChoice = Choice({ tr("agribot.home.delay") }, DELAYS, { delay }, enabled = panel::canStart, nameOf = ::delayName) { delay = it }
        .tooltip(tr("agribot.home.delay"))
    private val leaveNow = Button({ tr(leaveNowKey()) }, Icon.SKIP, ButtonStyle.PRIMARY) { bot.leaveNow() }
    private val pause = Button({ tr("agribot.button.pause") }, Icon.PAUSE) { bot.pause() }
    private val resume = Button({ tr("agribot.button.resume") }, Icon.PLAY, ButtonStyle.PRIMARY) { bot.resume() }
    private val stop = Button({ tr("agribot.button.stop") }, Icon.STOP, ButtonStyle.DANGER) { bot.stop() }

    private fun delayName(minutes: Int) = if (minutes == 0) tr("agribot.home.delay.none") else tr("agribot.home.delay.in", TimeText.minutes(minutes))

    private fun leaveNowKey() = when (bot.plan?.reason) {
        WaitReason.GROWTH -> "agribot.button.harvest_now"
        WaitReason.WATER -> "agribot.button.water_now"
        else -> "agribot.button.leave_now"
    }

    /** Boutons utiles dans l'état actuel */
    private fun controls(): List<Control> = when {
        settings.mode == Mode.ASSISTANT -> emptyList()
        !bot.isRunning -> listOf(start, startEverything, delayChoice)
        bot.isPaused -> listOf(resume, stop)
        bot.phase == Phase.WAITING -> listOf(leaveNow, pause, stop)
        else -> listOf(pause, stop)
    }

    private fun BlockList.headline() = card {
        add(Canvas({ if (panel.status.until != null) 30 else 12 }) { p ->
            val status = panel.status
            val color = Theme.of(status.tone)
            p.box(x, y + 2, 6, 6, color)
            p.text(p.flow.clip(status.title.tr(), width - 60), x + 11, y + 1, Theme.TEXT)
            val until = status.until ?: return@Canvas
            p.textRight(tr("agribot.home.at", TimeText.clock(Instant.ofEpochMilli(until), core.zone)), x + width, y + 1, Theme.TEXT_DIM)
            p.bigText(TimeText.countdown((until - core.clock.millis()) / 1000), x, y + 14, 2f, color)
        })
        add(Canvas({ if (panel.status.progress != null) 4 else 0 }) { p ->
            p.bar(x, y, width, 4, panel.status.progress ?: 0f, Theme.of(panel.status.tone))
        })
        // Un réglage manquant est expliqué juste en dessous, avec un bouton pour le corriger
        paragraph(Theme.TEXT) { if (isSetupNeeded()) "" else panel.status.detail?.tr().orEmpty() }
        paragraph { summary() }
        problems()
        add(Buttons(::controls, listOf(start, startEverything, delayChoice, leaveNow, pause, resume, stop)))
    }

    private fun isSetupNeeded() = !bot.isRunning && core.problems.any { it.blocking }

    /** Ligne de rappel : ce qui est planté, ou ce qui va se passer */
    private fun summary(): String {
        val session = bot.session
        val stations = settings.activeStations.size
        return when {
            session != null && session.skipped.isNotEmpty() -> tr("agribot.home.skipped", session.skipped.joinToString(", "))
            isSetupNeeded() || stations == 0 || settings.mode == Mode.ASSISTANT -> ""
            !bot.isRunning -> firstSession()
            else -> tr("agribot.home.crop", settings.plant.name, stations, TimeText.minutes(settings.plant.growthMinutes(settings.crop.boost)))
        }
    }

    /** Annonce ce que fera « Démarrer » */
    private fun firstSession(): String {
        val now = core.clock.instant()
        val due = core.planner.stationsToHarvest(now, settings, settings.activeStations, core.ledger::station).size
        if (due > 0) return tr("agribot.home.first_now", due)
        val plan = core.planner.next(now, settings, settings.activeStations, core.ledger::station)
        return tr(if (plan.work == Work.WATER) "agribot.home.first_water" else "agribot.home.first_harvest", TimeText.rough((plan.at - core.clock.millis()) / 1000))
    }

    // ------------------------------------------------------------ stations

    private fun BlockList.stations() {
        val tiles = settings.activeStations.map { Wide(StationTile(it), TILE_HEIGHT) }
        card(tr("agribot.home.stations"), Icon.STATIONS) { add(Grid(TILE_WIDTH, 4, tiles, maxColumns = 5)) }
    }

    /** Pousse et eau d'une station. Un clic y envoie le bot quand il est arrêté. */
    private inner class StationTile(private val name: String) : Control({ name }, enabled = { panel.canPerform }) {
        override fun preferredWidth(painter: Painter) = TILE_WIDTH

        override fun onPress() = panel.perform(ManualAction.VisitStation(name))

        override fun draw(p: Painter) {
            val station = StationStatus.of(name, core.ledger.station(name), settings, core.clock.instant(), core.zone)
            p.box(x, y, width, height, if (isHovered) Theme.HOVER else Theme.RAISED, if (isLit) Theme.GREEN else if (isHovered) Theme.HOVER else Theme.RAISED)
            val (label, color) = stationLabel(station)
            p.textRight(label, x + width - 5, y + 5, color)
            p.text(p.flow.clip(name, width - p.width(label) - 16), x + 5, y + 5, Theme.TEXT)
            if (station.stage == Stage.GROWING || station.stage == Stage.READY) p.bar(x + 5, y + 16, width - 10, 3, station.growth, Theme.GREEN)
            station.water?.let { p.bar(x + 5, y + 20, width - 10, 2, it, Theme.BLUE) }
            if (isHovered) panel.showTooltip(stationDetails(station))
        }
    }

    private fun stationLabel(station: StationStatus): Pair<String, Int> = when {
        station.isDry -> tr("agribot.stage.dry") to Theme.AMBER
        station.stage == Stage.GROWING -> "${(station.growth * 100).toInt()} %" to Theme.TEXT_DIM
        station.stage == Stage.READY -> tr("agribot.stage.ready") to Theme.GREEN
        station.stage == Stage.EMPTY -> tr("agribot.stage.empty") to Theme.TEXT_DIM
        station.stage == Stage.FAILED -> tr("agribot.stage.failed") to Theme.RED
        else -> tr("agribot.stage.unknown") to Theme.TEXT_FAINT
    }

    private fun stationDetails(station: StationStatus): String = buildList {
        add(station.name)
        add(tr("agribot.stage.${station.stage.name.lowercase()}.detail"))
        station.plant?.let { add(tr("agribot.stage.plant", it.name)) }
        station.readyAt?.takeIf { station.stage == Stage.GROWING }?.let { add(tr("agribot.stage.ready_at", TimeText.clock(it, core.zone))) }
        station.dryAt?.let { add(tr(if (station.water == 0f) "agribot.stage.dry_since" else "agribot.stage.dry_at", TimeText.clock(it, core.zone))) }
        if (panel.canPerform) add(tr("agribot.home.visit_station"))
    }.joinToString("\n")

    // ------------------------------------------------------------ résumé et actions

    private fun BlockList.totals() {
        val stats = core.stats
        add(Grid(86, 6, listOf(
            tile("agribot.stats.profit", Icon.COIN) { Numbers.short(stats.stats.total.profit) + " $" },
            tile("agribot.stats.harvests", Icon.CROP) { Numbers.format(stats.stats.total.harvested) },
            tile("agribot.stats.sessions", Icon.CLOCK) { Numbers.format(stats.stats.sessions) },
        )))
    }

    private val adjustBuckets = manualButton(ManualAction.AdjustBuckets, Icon.CHEST)
    private val fillBuckets = manualButton(ManualAction.FillBuckets, Icon.WATER)
    private val fetchSeeds = manualButton(ManualAction.FetchSeeds, Icon.SEEDS)

    private fun manualButton(action: ManualAction, icon: Icon) = Button({ action.title.tr() }, icon, enabled = { panel.canPerform }) { panel.perform(action) }

    private fun BlockList.manualActions() = card(tr("agribot.home.actions"), Icon.MOVE) {
        paragraph { tr(if (panel.canPerform) "agribot.home.actions.hint" else "agribot.home.actions.unavailable") }
        buttons(adjustBuckets, fillBuckets, fetchSeeds)
    }

    private companion object {
        const val TILE_WIDTH = 92
        const val TILE_HEIGHT = 25
        val DELAYS = listOf(0, 10, 20, 30, 45, 60, 90, 120, 180, 240, 300, 360, 480, 600, 720)
    }
}

/** Chiffre important, avec son nom au-dessus. */
internal fun tile(key: String, icon: Icon, value: () -> String) = Canvas(34) { p ->
    p.box(x, y, width, height, Theme.CARD, Theme.CARD_BORDER)
    p.icon(icon, x + 7, y + 6, Theme.GREEN)
    p.text(p.flow.clip(tr(key), width - 26), x + 20, y + 7, Theme.TEXT_DIM)
    p.text(p.flow.clip(value(), width - 14), x + 7, y + 20, Theme.TEXT)
}
