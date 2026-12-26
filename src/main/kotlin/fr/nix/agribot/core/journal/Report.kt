package fr.nix.agribot.core.journal

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.status
import fr.nix.agribot.core.storage.JsonStore
import fr.nix.agribot.core.time.TimeText

/**
 * Rapport à joindre à un signalement de problème : versions, état, réglages et dernières lignes du journal.
 * Le mot de passe et la clé API n'y figurent jamais.
 *
 * @param versions Versions du mod, du jeu et du système
 * @param translate Traduit un texte du mod
 */
fun AgriCore.diagnostic(versions: List<String>, translate: (Msg) -> String): String {
    val state = status()
    val text = buildString {
        appendLine("=== AgriBot ===")
        versions.forEach(::appendLine)
        appendLine("Date: ${TimeText.date(clock.instant(), zone)} ${TimeText.preciseClock(clock.instant(), zone)}")
        appendLine("État: ${bot.phase} - ${translate(state.title)}${state.detail?.let { " - ${translate(it)}" }.orEmpty()}")
        problems.forEach { appendLine("À corriger: ${translate(it.text)}") }
        appendLine()
        appendLine("=== Réglages ===")
        appendLine(JsonStore.GSON.toJson(settings))
        appendLine()
        appendLine("=== Mémoire de la ferme ===")
        appendLine(JsonStore.GSON.toJson(ledger.memory))
        appendLine()
        appendLine("=== Journal ===")
        journal.entries.takeLast(MAX_LINES).forEach { appendLine("${TimeText.preciseClock(it.time, zone)} [${it.level}] ${translate(it.text)}") }
    }
    return secrets.redact(text)
}

private const val MAX_LINES = 200
