package fr.nix.agribot.core.config

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.msg

/** Page des réglages où un problème se corrige. */
enum class SettingsPage { STATIONS, CROP, CHESTS, CONNECTION, AUTO_REPLY }

/**
 * Un réglage à corriger.
 * @param blocking Le bot ne peut pas démarrer tant qu'il n'est pas corrigé
 */
data class Problem(val text: Msg, val page: SettingsPage, val blocking: Boolean)

/** Ce qui empêche le bot de démarrer, puis ce qui mérite l'attention du joueur. */
fun findProblems(settings: Settings, secrets: Secrets): List<Problem> = buildList {
    fun blocking(key: String, page: SettingsPage) = add(Problem(msg("agribot.problem.$key"), page, blocking = true))
    fun warning(key: String, page: SettingsPage) = add(Problem(msg("agribot.problem.$key"), page, blocking = false))

    if (settings.activeStations.isEmpty()) blocking("no_station", SettingsPage.STATIONS)
    if (settings.plant.profit < 0) warning("plant_at_a_loss", SettingsPage.CROP)
    // Le mode assistant n'agit jamais : il n'a besoin ni du mot de passe, ni des coffres
    if (settings.mode == Mode.ASSISTANT) return@buildList

    if (settings.server.useLogin && secrets.password.isBlank()) blocking("no_password", SettingsPage.CONNECTION)
    if (settings.homes.buckets.isBlank()) warning("no_bucket_chest", SettingsPage.CHESTS)
    if (settings.homes.seeds.isBlank()) warning("no_seed_chest", SettingsPage.CHESTS)
    if (settings.autoReply.enabled && secrets.apiKey.isBlank()) warning("no_api_key", SettingsPage.AUTO_REPLY)
}.sortedByDescending { it.blocking }
