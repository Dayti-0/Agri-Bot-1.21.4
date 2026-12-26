package fr.nix.agribot.core.config

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.stats.FarmStats
import fr.nix.agribot.core.stats.PlantTotals
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * Reprend les fichiers de la version 1 du mod (agribot.json, agribot_autoresponse.json, agribot_stats.json).
 * Ils ne sont pas modifiés : l'ancienne version peut toujours les utiliser.
 */
class LegacyImport(private val folder: Path, private val journal: Journal) {
    data class Result(val settings: Settings, val secrets: Secrets, val stats: FarmStats)

    /** Fichiers de la version 1 encore présents. Ils contiennent le mot de passe en clair. */
    fun oldFiles(): List<Path> = listOf(SETTINGS, AUTO_REPLY, STATS)
        .flatMap { listOf(it, "$it.backup", "$it.corrompu") }
        .map(folder::resolve)
        .filter { Files.exists(it) }

    fun deleteOldFiles() = oldFiles().forEach { file ->
        try {
            Files.delete(file)
        } catch (e: IOException) {
            journal.error("agribot.log.file_error", file.fileName.toString(), e.toString())
        }
    }

    /** @return null s'il n'y a rien à reprendre */
    fun read(): Result? {
        val old = readFile(SETTINGS)
        val oldReply = readFile(AUTO_REPLY)
        val oldStats = readFile(STATS)
        if (old == null && oldReply == null && oldStats == null) return null

        val secrets = Secrets(
            password = old?.text("loginPassword").orEmpty(),
            mistralApiKey = oldReply?.text("mistralApiKey").orEmpty(),
        )
        val settings = settings(old ?: JsonObject()).copy(autoReply = autoReply(oldReply ?: JsonObject(), secrets))
        return Result(settings, secrets, stats(oldStats ?: JsonObject()))
    }

    private fun settings(old: JsonObject): Settings {
        val default = Settings()
        val water = old.int("waterDurationMinutes") ?: default.crop.waterMinutes
        return Settings(
            server = default.server.copy(address = old.text("serverAddress") ?: default.server.address),
            crop = CropSettings(
                plant = old.text("selectedPlant") ?: default.crop.plant,
                boost = old.number("growthBoost")?.toFloat() ?: default.crop.boost,
                waterMinutes = water,
            ),
            stations = (old.get("stations") as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.asString }
                .filter { it.isNotBlank() }.map { Station(it.trim()) },
            homes = Homes(
                buckets = old.text("homeCoffre") ?: default.homes.buckets,
                backup = old.text("homeBackup").orEmpty(),
                seeds = old.text("homeGraines").orEmpty(),
                movement = old.text("homeMouvement").orEmpty(),
            ),
            buckets = default.buckets.copy(target = old.int("targetBucketCount") ?: default.buckets.target),
            timings = default.timings.copy(
                afterTeleportMs = old.int("delayAfterTeleport") ?: default.timings.afterTeleportMs,
                teleportTimeoutSeconds = old.int("teleportTimeoutSeconds") ?: default.timings.teleportTimeoutSeconds,
                bucketRefillTimeoutSeconds = old.int("bucketRefillTimeoutSeconds") ?: default.timings.bucketRefillTimeoutSeconds,
            ),
            limits = default.limits.copy(
                menuAttempts = old.int("maxMenuOpenAttempts") ?: default.limits.menuAttempts,
                chestAttempts = old.int("maxChestOpenAttempts") ?: default.limits.chestAttempts,
                harvestAttempts = old.int("maxHarvestingRetries") ?: default.limits.harvestAttempts,
                errorRetrySeconds = old.int("connectionRetryDelaySeconds") ?: default.limits.errorRetrySeconds,
                autoRecovery = old.flag("autoRecoveryEnabled") ?: default.limits.autoRecovery,
            ),
        )
    }

    private fun autoReply(old: JsonObject, secrets: Secrets): AutoReplySettings {
        val default = AutoReplySettings()
        return AutoReplySettings(
            // Active par défaut dans la version 1, même sans clé : ne garder que ce qui servait vraiment
            enabled = old.flag("enabled") == true && secrets.mistralApiKey.isNotBlank(),
            windowSeconds = old.int("detectionWindowSeconds") ?: default.windowSeconds,
            username = old.text("playerUsername").orEmpty(),
            damnFriends = (old.get("damnFriends") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.asString } ?: default.damnFriends,
        )
    }

    private fun stats(old: JsonObject): FarmStats {
        val plants = (old.get("plantStats") as? JsonObject)?.entrySet().orEmpty().mapNotNull { (plant, value) ->
            val totals = value as? JsonObject ?: return@mapNotNull null
            val stations = totals.int("stations") ?: 0
            // La version 1 comptait chaque station visitée comme récoltée et semée
            plant to PlantTotals(stations, stations, totals.number("revenue") ?: 0.0, totals.number("cost") ?: 0.0)
        }
        return FarmStats(sessions = old.int("totalSessions") ?: 0, plants = plants.toMap())
    }

    private fun readFile(name: String): JsonObject? =
        listOf(name, "$name.backup").map(folder::resolve).filter { Files.exists(it) }.firstNotNullOfOrNull { file ->
            try {
                JsonParser.parseString(Files.readString(file)) as? JsonObject
            } catch (e: IOException) {
                unreadable(file, e)
            } catch (e: RuntimeException) {
                unreadable(file, e)
            }
        }

    private fun unreadable(file: Path, error: Exception): JsonObject? {
        journal.warn("agribot.log.file_error", file.fileName.toString(), error.toString())
        return null
    }

    private fun JsonArray?.orEmpty(): List<JsonElement> = this?.toList().orEmpty()

    private fun JsonObject.primitive(key: String): JsonPrimitive? = get(key) as? JsonPrimitive
    private fun JsonObject.text(key: String): String? = primitive(key)?.asString
    private fun JsonObject.number(key: String): Double? = primitive(key)?.takeIf { it.isNumber }?.asDouble
    private fun JsonObject.int(key: String): Int? = number(key)?.toInt()
    private fun JsonObject.flag(key: String): Boolean? = primitive(key)?.takeIf { it.isBoolean }?.asBoolean

    private companion object {
        const val SETTINGS = "agribot.json"
        const val AUTO_REPLY = "agribot_autoresponse.json"
        const val STATS = "agribot_stats.json"
    }
}
