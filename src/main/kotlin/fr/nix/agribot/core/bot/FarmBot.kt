package fr.nix.agribot.core.bot

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.NoticeKind
import fr.nix.agribot.core.Notifier
import fr.nix.agribot.core.config.ChestsFound
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.findProblems
import fr.nix.agribot.core.farm.FarmLedger
import fr.nix.agribot.core.farm.Plan
import fr.nix.agribot.core.farm.Planner
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.farm.Work
import fr.nix.agribot.core.game.Game
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import fr.nix.agribot.core.server.DisconnectCause
import fr.nix.agribot.core.server.Identification
import fr.nix.agribot.core.server.ServerSignals
import fr.nix.agribot.core.stats.SessionSummary
import fr.nix.agribot.core.stats.StatsBook
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Où en est le bot. */
enum class Phase {
    STOPPED,

    /** Il attend le prochain départ, voir [FarmBot.plan] */
    WAITING,
    CONNECTING,
    WORKING,

    /** Le joueur a repris la main, ou doit intervenir, voir [FarmBot.attention] */
    PAUSED,
}

/** Suit les arrivées et les départs du bot sur le serveur de jeu, et ce qu'il y découvre. */
interface BotListener {
    fun onConnecting() {}
    fun onArrived() {}
    fun onLeft() {}
    fun onStationsFound(found: Neighbourhood) {}
    fun onChestsFound(found: ChestsFound) {}
}

/**
 * Le bot : attend le bon moment, se connecte, visite les stations, se déconnecte, et recommence.
 *
 * Tout ce qui peut mal tourner revient dans [live], qui choisit quoi faire ensuite : attendre, se reconnecter,
 * appeler le joueur ou s'arrêter. Le passage en cours reprend toujours là où il s'était arrêté.
 *
 * À utiliser seulement depuis le thread du jeu.
 */
class FarmBot(
    private val game: Game,
    private val settings: () -> Settings,
    private val secrets: () -> Secrets,
    signals: ServerSignals,
    identification: Identification,
    private val ledger: FarmLedger,
    private val stats: StatsBook,
    private val planner: Planner,
    private val journal: Journal,
    private val notifier: Notifier,
    private val listener: BotListener,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    private val script = TickScript()
    private val controls = Controls(script, game, settings, signals)
    private val walker = Walker(controls)
    private val chestVisits = ChestVisits(controls, walker)
    private val buckets = Buckets(controls, chestVisits, journal, zone, ::report)
    private val seeds = Seeds(controls, chestVisits, journal, ::report)
    private val stationWork = StationWork(controls, walker, buckets, seeds, ledger, stats, planner, journal, clock, zone, ::report)
    private val survey = Survey(controls, walker, ChestFinder(controls, chestVisits, journal, ::report), journal, ::report)
    private val joiner = ServerJoiner(controls, identification, secrets, journal, ::report, ::onCaptcha)

    var phase = Phase.STOPPED
        private set

    /** Ce que le bot est en train de faire */
    var task: Msg? = null
        private set

    /** Prochain départ, quand le bot attend */
    var plan: Plan? = null
        private set

    var session: Session? = null
        private set

    /** Ce que le joueur doit faire pour débloquer le bot */
    var attention: Msg? = null
        private set

    /** Pourquoi le bot s'est arrêté tout seul, jusqu'au prochain démarrage ou jusqu'à ce que le joueur l'ait lu */
    var stopReason: Msg? = null
        private set

    val isRunning: Boolean get() = phase != Phase.STOPPED

    /** Le bot agit dans le jeu en ce moment */
    val isActing: Boolean get() = phase == Phase.CONNECTING || phase == Phase.WORKING

    /** Ce qui empêche le bot de démarrer, ou null */
    val obstacle: Msg? get() = findProblems(settings(), secrets()).firstOrNull { it.blocking }?.text

    // Départ immédiat demandé par le joueur
    private var hurry = false

    // Échecs de suite, remis à zéro par la première station réussie
    private var connectionFailures = 0
    private var errors = 0
    private var stationFailures = 0
    private var skippedInARow = 0
    private var sentAwayInARow = 0

    /**
     * Démarre le bot.
     *
     * Il commence tout de suite s'il y a du travail. Si tout pousse encore, il attend la prochaine récolte.
     *
     * @param delayMinutes Attente avant de commencer
     * @param everything Visiter toutes les stations sans tenir compte de ce que le mod sait d'elles
     * @return false si un réglage l'empêche de démarrer, voir [obstacle]
     */
    fun start(delayMinutes: Int = 0, everything: Boolean = false): Boolean {
        if (isRunning) return true
        obstacle?.let {
            journal.warn("agribot.log.cannot_start", it)
            return false
        }

        stopReason = null
        attention = null
        session = null
        hurry = false
        controls.pauseRequested = false
        connectionFailures = 0
        errors = 0
        stationFailures = 0
        skippedInARow = 0
        sentAwayInARow = 0
        val departure = clock.instant() + Duration.ofMinutes(delayMinutes.toLong())
        journal.info("agribot.log.started", settings().activeStations.size, settings().plant.name)
        ledger.setRunning(true)
        phase = Phase.WAITING
        plan = if (delayMinutes > 0) planner.avoidRestart(Plan(departure.toEpochMilli(), Work.HARVEST, WaitReason.SCHEDULED), settings()) else null
        script.start {
            plan?.let { waitFor(it) }
            if (everything) session = Session(Work.HARVEST, settings().activeStations, clock.instant())
            else planFirstSession()
            live()
        }
        return true
    }

    /** Arrête tout et oublie le passage en cours. Ce qui est connu des stations est gardé. */
    fun stop() {
        if (!isRunning) return
        journal.info("agribot.log.stopped")
        shutDown(reason = null)
    }

    /** Rend la main au joueur, sans quitter le serveur ni oublier où en est le bot. */
    fun pause() {
        if (!isRunning || controls.pauseRequested) return
        controls.pauseRequested = true
        journal.info("agribot.log.paused")
    }

    fun resume() {
        if (!controls.pauseRequested) return
        controls.pauseRequested = false
        attention = null
        journal.info("agribot.log.resumed")
    }

    val isPaused: Boolean get() = controls.pauseRequested

    /** Le joueur a lu pourquoi le bot s'était arrêté */
    fun forgetStopReason() {
        stopReason = null
    }

    /** Part sans attendre l'heure prévue, ni que le joueur soit libre */
    fun leaveNow() {
        if (phase == Phase.WAITING) hurry = true
        resume()
    }

    /** Fait une seule action, demandée par le joueur, sur le serveur où il se trouve. */
    fun perform(action: ManualAction): Boolean {
        if (isRunning || game.link != Link.ONLINE) return false
        stopReason = null
        attention = null
        controls.pauseRequested = false
        phase = Phase.WORKING
        journal.info("agribot.log.manual_action", action.title)
        script.start {
            val problem = runOnce(action)
            controls.release()
            controls.pauseRequested = false
            phase = Phase.STOPPED
            task = null
            stopReason = problem
            if (problem == null) return@start journal.info("agribot.log.manual_action_done")
            journal.warn("agribot.log.manual_action_failed", problem)
            notifier.notify(NoticeKind.WARNING, action.title, problem, callPlayer = false)
        }
        return true
    }

    /** @return ce qui a empêché l'action, ou null */
    private suspend fun runOnce(action: ManualAction): Msg? = try {
        controls.signals.reset()
        controls.watch = Watch.FARM
        when (action) {
            ManualAction.AdjustBuckets -> buckets.prepare(clock.instant())
            ManualAction.FillBuckets -> if (!buckets.refill()) throw BotFailure(msg("agribot.error.no_empty_bucket"))
            ManualAction.FetchSeeds -> {
                if (settings().seedDepots.isEmpty()) throw BotFailure(msg("agribot.error.no_seed_chest"))
                seeds.fetch(settings().plant)
            }
            is ManualAction.VisitStation -> stationWork.harvest(action.station, first = true)
            is ManualAction.FindStations -> {
                val found = survey.around(action.home)
                listener.onStationsFound(found)
                notifier.notify(NoticeKind.SUCCESS, action.title, msg("agribot.notice.stations_found.text", found.pots.size, found.chests.count), callPlayer = false)
            }
            is ManualAction.FindChests -> {
                val found = survey.chestsAround(action.home)
                listener.onChestsFound(found)
                if (found.count == 0) throw BotFailure(msg("agribot.error.no_chest_around", action.home))
                notifier.notify(NoticeKind.SUCCESS, action.title, msg("agribot.notice.chests_found.text", found.count), callPlayer = false)
            }
        }
        null
    } catch (e: Interruption) {
        describe(e)
    } catch (e: StationFailure) {
        e.text
    } catch (e: BotFailure) {
        e.text
    } catch (e: Exception) {
        // Le joueur est là : lui rendre la main sans le déconnecter
        logger.error("Erreur inattendue pendant une action", e)
        msg("agribot.error.unexpected", e.javaClass.simpleName)
    }

    /** À appeler à chaque tick du jeu */
    fun tick() {
        try {
            script.tick()
        } catch (e: Exception) {
            // Dernier filet : le jeu ne doit jamais planter à cause du bot
            logger.error("Arrêt du bot après une erreur inattendue", e)
            journal.error("agribot.log.crash", e.toString())
            shutDown(msg("agribot.error.unexpected", e.javaClass.simpleName))
        }
    }

    // ------------------------------------------------------------------ cycle

    private suspend fun live() {
        while (true) {
            val departure = (plan ?: restartInProgress())?.let { waitFor(it) }
            if (session == null) session = newSession(departure)
            if (session == null) {
                // Le joueur a tout fait lui-même entre-temps
                plan = nextPlan()
                continue
            }
            try {
                waitUntilPlayerIsFree(expected = departure == null || departure.isHurried)
                connect()
                work()
            } catch (e: Interruption) {
                handle(e)
            } catch (e: PlayerNeeded) {
                needPlayer(e.text)
            } catch (e: BotFailure) {
                if (e.fatal || !settings().limits.autoRecovery) return shutDown(e.text)
                recover(e.text)
            } catch (e: Exception) {
                logger.error("Erreur inattendue du bot", e)
                recover(msg("agribot.error.unexpected", e.javaClass.simpleName))
            } finally {
                controls.release()
            }
            if (phase == Phase.STOPPED) return
            waitWhilePaused()
        }
    }

    private fun nextPlan(): Plan = planner.next(clock.instant(), settings(), settings().activeStations, ledger::station)

    /** Choisit le premier passage : tout de suite s'il y a du travail, sinon à la prochaine récolte. */
    private fun planFirstSession() {
        val now = clock.instant()
        val stations = settings().activeStations
        val due = planner.stationsToHarvest(now, settings(), stations, ledger::station)
        val next = planner.nextHarvest(now, settings(), stations, ledger::station)
        // D'autres stations sont bientôt prêtes : mieux vaut un seul passage
        val isWorthWaiting = next != null && next > now && Duration.between(now, next) < Planner.TOGETHER
        if (due.isNotEmpty() && !isWorthWaiting) session = Session(Work.HARVEST, due, now) else plan = nextPlan()
    }

    /** Le serveur redémarre en ce moment : inutile d'essayer de s'y connecter */
    private fun restartInProgress(): Plan? {
        if (arrived) return null
        val now = Plan(clock.millis(), session?.work ?: Work.HARVEST, WaitReason.RESTART)
        return planner.avoidRestart(now, settings()).takeIf { it.at > now.at }
    }

    /** @param isHurried Le joueur a demandé à partir sans attendre */
    private class Departure(val work: Work, val isHurried: Boolean)

    private suspend fun waitFor(next: Plan): Departure {
        phase = Phase.WAITING
        task = null
        plan = next
        var current = next
        var memory = ledger.memory
        var settings = settings()
        while (!hurry && (controls.pauseRequested || clock.millis() < current.at)) {
            script.nextTick()
            if (ledger.memory === memory && settings() === settings) continue
            // Le joueur a travaillé à la ferme ou changé un réglage : la prévision change aussi
            memory = ledger.memory
            settings = settings()
            if (current.reason == WaitReason.GROWTH || current.reason == WaitReason.WATER) current = nextPlan()
            plan = current
        }
        plan = null
        return Departure(current.work, hurry).also { hurry = false }
    }

    /** @return null s'il n'y a rien à faire pour l'instant */
    private fun newSession(departure: Departure?): Session? {
        val now = clock.instant()
        val stations = settings().activeStations
        val toWater = if (departure?.work == Work.WATER) planner.stationsToWater(now, settings(), stations, ledger::station) else emptyList()
        if (toWater.isNotEmpty()) return Session(Work.WATER, toWater, now)
        // Le joueur n'a pas voulu attendre : tout visiter
        val toHarvest = if (departure?.isHurried == true) stations else planner.stationsToHarvest(now, settings(), stations, ledger::station)
        return if (toHarvest.isNotEmpty()) Session(Work.HARVEST, toHarvest, now) else null
    }

    /**
     * Le bot ne sort jamais le joueur d'un autre monde de lui-même, et le prévient avant de prendre la main.
     * @param expected Le joueur vient de demander le départ : il n'y a rien à lui annoncer
     */
    private suspend fun waitUntilPlayerIsFree(expected: Boolean) {
        if (expected || arrived || game.link == Link.OFFLINE) return
        phase = Phase.WAITING
        if (joiner.isOnServer) {
            notifier.notify(NoticeKind.INFO, msg("agribot.notice.takeover"), msg("agribot.notice.takeover.text", TAKEOVER_SECONDS), callPlayer = true)
            repeat(TAKEOVER_SECONDS * TICKS_PER_SECOND) { if (!hurry) nextTickUnlessPaused() }
        } else {
            attention = msg("agribot.attention.elsewhere")
            notifier.notify(NoticeKind.WARNING, msg("agribot.notice.ready"), msg("agribot.attention.elsewhere"), callPlayer = true)
            while (!hurry && game.link != Link.OFFLINE && !joiner.isOnServer) nextTickUnlessPaused()
        }
    }

    private suspend fun nextTickUnlessPaused() {
        script.nextTick()
        if (controls.pauseRequested) throw Interruption.PauseRequested()
    }

    private suspend fun connect() {
        attention = null
        hurry = false
        // De retour d'une pause en plein travail : rien à refaire
        if (joiner.isOnServer && arrived && !controls.hasCompass()) return
        phase = Phase.CONNECTING
        leave()
        listener.onConnecting()
        joiner.join()
        arrived = true
        connectionFailures = 0
        journal.info("agribot.log.arrived")
        listener.onArrived()
    }

    /** Le bot est passé par toutes les étapes de la connexion et n'a pas quitté le serveur depuis */
    private var arrived = false

    private fun leave() {
        if (arrived) listener.onLeft()
        arrived = false
    }

    private fun disconnect() {
        leave()
        if (game.link != Link.OFFLINE || game.disconnectReason != null) game.disconnect()
    }

    // ----------------------------------------------------------------- travail

    private suspend fun work() {
        phase = Phase.WORKING
        controls.signals.reset()
        controls.watch = Watch.FARM
        val session = checkNotNull(session)
        journal.info("agribot.log.session", work(session.work), session.queue.size)

        controls.waitForInventory()
        buckets.prepare(clock.instant())
        var first = true
        while (true) {
            // Une station peut avoir été retirée des réglages entre-temps
            session.queue.retainAll(settings().activeStations.toSet())
            val station = session.queue.firstOrNull() ?: break
            if (visit(session, station, first)) first = false
            if (session.cameTooEarly) return comeBackLater(session)
            controls.waitMs(settings().timings.betweenStationsMs)
        }
        // Sans aucune visite réussie, le bot est peut-être encore devant un coffre
        if (session.work == Work.HARVEST && !first) stationWork.pourLeftovers()
        finish(session)
    }

    /** @return true si la visite a réussi */
    private suspend fun visit(session: Session, station: String, first: Boolean): Boolean {
        val visit = Visit()
        try {
            when (session.work) {
                Work.HARVEST -> stationWork.harvest(station, first, visit)
                Work.WATER -> stationWork.water(station, first, visit)
            }
            session.finished(station, visit)
            stationFailures = 0
            skippedInARow = 0
            sentAwayInARow = 0
            errors = 0
            return true
        } catch (e: StationFailure) {
            stationFailed(session, station, e.text)
            return false
        } finally {
            session.count(visit)
        }
    }

    /**
     * Une station qui échoue est retentée sur place, puis après une reconnexion,
     * et enfin sautée pour ne pas bloquer toutes les autres.
     */
    private fun stationFailed(session: Session, station: String, cause: Msg) {
        controls.releaseHands()
        // Quelle qu'en soit la raison, repartir du home a plus de chances de marcher
        controls.forgetHome()
        stationFailures++
        val limit = settings().limits.stationFailures
        journal.warn("agribot.log.station_failed", station, stationFailures, limit, cause)
        if (stationFailures < limit) {
            if (stationFailures == 1) return
            throw BotFailure(cause)
        }
        stationFailures = 0
        session.skip(station)
        ledger.failed(station)
        notifier.notify(NoticeKind.WARNING, msg("agribot.notice.station_skipped", station), cause, callPlayer = false)
        if (++skippedInARow >= MAX_SKIPPED_IN_A_ROW) {
            skippedInARow = 0
            throw BotFailure(msg("agribot.error.stations_in_a_row", MAX_SKIPPED_IN_A_ROW))
        }
    }

    private fun comeBackLater(session: Session) {
        session.postpone()
        val minutes = settings().schedule.notReadyPauseMinutes
        journal.info("agribot.log.come_back_later", session.queue.size, minutes)
        disconnect()
        waitUntil(clock.instant() + Duration.ofMinutes(minutes.toLong()), WaitReason.NOT_READY)
    }

    private fun finish(session: Session) {
        val now = clock.instant()
        journal.info("agribot.log.session_done", work(session.work), session.harvested, session.planted, session.watered, session.skipped.size)
        if (session.work == Work.HARVEST) {
            stats.sessionFinished(SessionSummary(
                startedAt = session.startedAt.toEpochMilli(),
                endedAt = now.toEpochMilli(),
                plant = settings().plant.id,
                harvested = session.harvested,
                planted = session.planted,
                watered = session.watered,
                skipped = session.skipped.size,
                profit = session.profit,
            ))
        }
        notifier.notify(
            if (session.skipped.isEmpty()) NoticeKind.SUCCESS else NoticeKind.WARNING,
            msg("agribot.notice.session_done"),
            msg("agribot.notice.session_done.text", session.harvested, session.planted, session.watered),
            callPlayer = false,
        )
        this.session = null
        plan = nextPlan()
        disconnect()
    }

    private fun work(work: Work) = msg("agribot.work.${work.name.lowercase()}")

    // ---------------------------------------------------------------- imprévus

    private fun handle(interruption: Interruption) {
        when (interruption) {
            // La suite se passe dans waitWhilePaused
            is Interruption.PauseRequested -> Unit
            is Interruption.SentAway -> {
                // Le serveur de jeu ne garde personne : y retourner aussitôt ne servirait à rien
                if (++sentAwayInARow >= MAX_SENT_AWAY_IN_A_ROW) return recover(msg("agribot.error.sent_away"))
                journal.warn("agribot.log.sent_away")
                leave()
            }
            is Interruption.Event -> {
                journal.warn("agribot.log.event", interruption.announcement)
                val minutes = settings().schedule.eventPauseMinutes
                notifier.notify(NoticeKind.WARNING, msg("agribot.notice.event"), msg("agribot.notice.event.text", minutes), callPlayer = true)
                disconnect()
                waitUntil(clock.instant() + Duration.ofMinutes(minutes.toLong()), WaitReason.EVENT)
            }
            is Interruption.Disconnected -> disconnected(interruption.reason)
        }
    }

    private fun disconnected(reason: String) {
        val cause = reason.ifBlank { msg("agribot.log.no_reason") }
        journal.warn("agribot.log.disconnected", cause)
        val wasConnecting = phase == Phase.CONNECTING
        when (DisconnectCause.of(reason)) {
            DisconnectCause.REFUSED -> return shutDown(msg("agribot.error.refused", reason))
            DisconnectCause.OTHER_LOCATION -> {
                leave()
                return needPlayer(msg("agribot.attention.other_location"))
            }
            DisconnectCause.TEMPORARY -> disconnect()
        }
        if (wasConnecting) retryConnection(msg("agribot.error.connection", cause))
        else retryWork(settings().schedule.reconnectPauseSeconds, WaitReason.DISCONNECTED, msg("agribot.log.disconnected", cause))
    }

    /** Déconnecte le bot et réessaie plus tard, en attendant de plus en plus longtemps. */
    private fun recover(cause: Msg) {
        journal.error("agribot.log.error", cause)
        val wasConnecting = phase == Phase.CONNECTING
        disconnect()
        if (wasConnecting) retryConnection(cause)
        else retryWork(settings().limits.errorRetrySeconds, WaitReason.ERROR, cause)
    }

    /** @param pause Attente après un premier incident. Elle s'allonge tant que le bot n'a pu s'occuper d'aucune station. */
    private fun retryWork(pause: Int, reason: WaitReason, cause: Msg) {
        errors++
        if (errors == ERRORS_BEFORE_ALERT) notifier.notify(NoticeKind.ERROR, msg("agribot.notice.error"), cause, callPlayer = true)
        val delay = RetryPolicy.errorDelaySeconds(pause, errors)
        waitUntil(clock.instant() + Duration.ofSeconds(delay.toLong()), reason, cause)
    }

    private fun retryConnection(cause: Msg) {
        connectionFailures++
        val delay = if (connectionFailures < RetryPolicy.CONNECTION_ATTEMPTS) {
            RetryPolicy.connectionDelaySeconds(connectionFailures)
        } else {
            connectionFailures = 0
            notifier.notify(NoticeKind.ERROR, msg("agribot.notice.unreachable"), cause, callPlayer = true)
            RetryPolicy.CONNECTION_COOLDOWN_SECONDS
        }
        waitUntil(clock.instant() + Duration.ofSeconds(delay.toLong()), WaitReason.ERROR, cause)
    }

    private fun waitUntil(at: Instant, reason: WaitReason, detail: Msg? = null) {
        val wanted = Plan(at.toEpochMilli(), session?.work ?: Work.HARVEST, reason, detail)
        val possible = planner.avoidRestart(wanted, settings())
        plan = if (possible.at == wanted.at) wanted else possible.copy(reason = WaitReason.RESTART)
    }

    private fun onCaptcha(isWaiting: Boolean) {
        attention = if (isWaiting) msg("agribot.attention.captcha") else null
        if (!isWaiting) return
        journal.warn("agribot.log.captcha")
        notifier.notify(NoticeKind.WARNING, msg("agribot.notice.captcha"), msg("agribot.attention.captcha"), callPlayer = true)
    }

    private fun needPlayer(text: Msg) {
        attention = text
        controls.pauseRequested = true
        journal.warn("agribot.log.player_needed", text)
        notifier.notify(NoticeKind.WARNING, msg("agribot.notice.player_needed"), text, callPlayer = true)
    }

    private suspend fun waitWhilePaused() {
        if (!controls.pauseRequested) return
        phase = Phase.PAUSED
        task = null
        while (controls.pauseRequested) script.nextTick()
    }

    private fun shutDown(reason: Msg?) {
        if (reason != null) {
            journal.error("agribot.log.stopped_by_error", reason)
            notifier.notify(NoticeKind.ERROR, msg("agribot.notice.stopped"), reason, callPlayer = true)
        }
        phase = Phase.STOPPED
        script.stop()
        controls.release()
        leave()
        if (reason != null) disconnect()
        controls.pauseRequested = false
        session = null
        plan = null
        task = null
        attention = null
        stopReason = reason
        ledger.setRunning(false)
    }

    private fun report(text: Msg) {
        task = text
    }

    private fun describe(interruption: Interruption): Msg = when (interruption) {
        is Interruption.Disconnected -> msg("agribot.error.connection_lost")
        is Interruption.SentAway -> msg("agribot.error.sent_away")
        is Interruption.Event -> msg("agribot.notice.event")
        is Interruption.PauseRequested -> msg("agribot.error.cancelled")
    }

    private companion object {
        val logger = LoggerFactory.getLogger("agribot")

        const val TAKEOVER_SECONDS = 10

        const val MAX_SKIPPED_IN_A_ROW = 3
        const val MAX_SENT_AWAY_IN_A_ROW = 3

        /** Un incident isolé se règle tout seul : ne déranger le joueur que s'il se répète */
        const val ERRORS_BEFORE_ALERT = 3
    }
}

/** Action isolée, lancée par le joueur depuis le panneau. */
sealed class ManualAction(val title: Msg) {
    /** Aller chercher ou déposer des seaux, selon l'heure et les réglages */
    data object AdjustBuckets : ManualAction(msg("agribot.action.adjust_buckets"))
    data object FillBuckets : ManualAction(msg("agribot.action.fill_buckets"))
    data object FetchSeeds : ManualAction(msg("agribot.action.fetch_seeds"))
    data class VisitStation(val station: String) : ManualAction(msg("agribot.action.visit_station", station))

    /** Repérer les stations autour d'un home, pour les faire toutes à pied, et leurs coffres */
    data class FindStations(val home: String) : ManualAction(msg("agribot.action.find_stations", home))

    /** Repérer seulement les coffres autour d'un home et de ses stations */
    data class FindChests(val home: String) : ManualAction(msg("agribot.action.find_chests", home))
}
