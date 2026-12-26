package fr.nix.agribot.core

import fr.nix.agribot.core.bot.FarmBot
import fr.nix.agribot.core.bot.Phase
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.farm.Plan
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.farm.Work

/** Couleur d'un état : elle dit d'un coup d'œil si tout va bien. */
enum class Tone { NEUTRAL, GOOD, WATER, WARNING, ERROR }

/**
 * Ce que fait le mod en ce moment. Le même résumé sert au bandeau en jeu, au panneau et à l'écran multijoueur.
 *
 * @param detail Précision : tâche en cours, erreur, ou ce que le joueur doit faire
 * @param until Heure de la fin de l'attente, en millisecondes
 * @param progress Avancement de 0 à 1
 */
data class Status(
    val tone: Tone,
    val title: Msg,
    val detail: Msg? = null,
    val until: Long? = null,
    val progress: Float? = null,
)

/** État à montrer au joueur, du plus important au moins important. */
fun AgriCore.status(): Status = when {
    bot.isPaused || bot.phase == Phase.PAUSED -> Status(Tone.WARNING, msg("agribot.status.paused"), bot.attention, progress = sessionProgress(bot))
    bot.attention != null -> Status(Tone.WARNING, msg("agribot.status.attention"), bot.attention)
    bot.phase == Phase.CONNECTING -> Status(Tone.GOOD, msg("agribot.status.connecting"), bot.task)
    bot.phase == Phase.WORKING -> working(bot)
    bot.phase == Phase.WAITING -> bot.plan?.let(::waiting) ?: Status(Tone.GOOD, msg("agribot.status.ready_to_leave"))
    else -> stopped()
}

private fun sessionProgress(bot: FarmBot): Float? = bot.session?.takeIf { it.total > 0 }?.let { it.done.toFloat() / it.total }

private fun working(bot: FarmBot): Status {
    val session = bot.session ?: return Status(Tone.GOOD, msg("agribot.status.manual"), bot.task)
    val tone = if (session.work == Work.WATER) Tone.WATER else Tone.GOOD
    val station = minOf(session.done + 1, session.total)
    return Status(tone, msg("agribot.status.${session.work.name.lowercase()}", station, session.total), bot.task, progress = sessionProgress(bot))
}

private fun AgriCore.waiting(plan: Plan): Status {
    val tone = when (plan.reason) {
        WaitReason.GROWTH, WaitReason.SCHEDULED -> Tone.GOOD
        WaitReason.WATER -> Tone.WATER
        WaitReason.RESTART, WaitReason.EVENT, WaitReason.NOT_READY, WaitReason.DISCONNECTED -> Tone.WARNING
        WaitReason.ERROR -> Tone.ERROR
    }
    return Status(tone, msg("agribot.wait.${plan.reason.name.lowercase()}"), plan.detail, plan.at, if (plan.reason == WaitReason.GROWTH) growthProgress(plan.at) else null)
}

/** Avancement de la pousse, d'après le temps qu'il reste jusqu'à [at] */
private fun AgriCore.growthProgress(at: Long): Float {
    val total = settings.plant.growth(settings.crop.boost).toMillis() + settings.schedule.harvestMarginMinutes * 60_000L
    return (1 - (at - clock.millis()).toFloat() / total).coerceIn(0f, 1f)
}

private fun AgriCore.stopped(): Status {
    val reason = bot.stopReason
    val problem = problems.firstOrNull { it.blocking }
    return when {
        // Sans ce réglage, le bot ne peut pas repartir : c'est le plus utile à savoir
        problem != null -> Status(Tone.WARNING, msg("agribot.status.setup"), problem.text)
        settings.mode == Mode.ASSISTANT -> assistant()
        reason != null -> Status(Tone.ERROR, msg("agribot.status.stopped"), reason)
        else -> Status(Tone.NEUTRAL, msg("agribot.status.ready"), msg("agribot.status.ready.detail", settings.activeStations.size, settings.plant.name))
    }
}

/** En mode assistant, le mod annonce le prochain moment où la ferme aura besoin du joueur. */
private fun AgriCore.assistant(): Status {
    val now = clock.instant()
    val stations = settings.activeStations
    val harvest = planner.nextHarvest(now, settings, stations, ledger::station)
    val water = planner.nextWatering(settings, stations, ledger::station)
    return when {
        harvest != null && harvest <= now -> Status(Tone.GOOD, msg("agribot.status.harvest_ready"), msg("agribot.notice.harvest_ready.text", settings.plant.name), progress = 1f)
        water != null && water <= now -> Status(Tone.WATER, msg("agribot.status.water_low"), msg("agribot.notice.water_low.text"))
        water != null && (harvest == null || water < harvest) -> Status(Tone.WATER, msg("agribot.wait.water"), until = water.toEpochMilli())
        harvest != null -> Status(Tone.GOOD, msg("agribot.wait.growth"), until = harvest.toEpochMilli(), progress = growthProgress(harvest.toEpochMilli()))
        else -> Status(Tone.NEUTRAL, msg("agribot.status.assistant"), msg("agribot.status.assistant.detail"))
    }
}
