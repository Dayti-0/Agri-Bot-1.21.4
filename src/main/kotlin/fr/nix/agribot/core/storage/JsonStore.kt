package fr.nix.agribot.core.storage

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import fr.nix.agribot.core.journal.Journal
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.Executor

/**
 * Un objet enregistré dans un fichier JSON.
 *
 * - Une valeur absente ou du mauvais type est remplacée seule : le reste du fichier est gardé.
 * - Un fichier illisible est mis de côté (nom.json.corrompu), puis la dernière sauvegarde valide est utilisée.
 * - Un fichier secret n'est jamais copié : ni sauvegarde, ni copie du fichier illisible.
 *
 * @param writer Exécute les écritures, pour ne pas faire attendre le jeu
 * @param defaults Valeurs utilisées pour tout ce que le fichier ne contient pas
 * @param repair Corrige les valeurs impossibles ; ajoute une ligne à la liste pour chaque correction
 */
class JsonStore<T : Any>(
    private val file: Path,
    private val type: Class<T>,
    private val journal: Journal,
    private val secret: Boolean = false,
    private val writer: Executor = Executor { it.run() },
    private val defaults: () -> T,
    private val repair: (T, MutableList<String>) -> T = { value, _ -> value },
) {
    private val backup = file.resolveSibling("${file.fileName}.backup")
    private val name = file.fileName.toString()

    fun exists(): Boolean = Files.exists(file)

    fun load(): T {
        if (!exists()) return defaults()
        read(file)?.let { value ->
            if (!secret) attempt { Files.copy(file, backup, REPLACE_EXISTING) }
            return value
        }

        if (secret) {
            journal.error("agribot.log.secrets_unreadable", name)
            return defaults()
        }
        attempt { Files.copy(file, file.resolveSibling("$name.corrompu"), REPLACE_EXISTING) }
        val restored = if (Files.exists(backup)) read(backup) else null
        journal.error(if (restored != null) "agribot.log.file_restored" else "agribot.log.file_reset", name)
        return (restored ?: defaults()).also { save(it) }
    }

    /** Enregistre l'objet. Une erreur d'écriture est signalée dans le journal. */
    fun save(value: T) {
        val text = GSON.toJson(value)
        writer.execute { attempt { SafeFiles.write(file, text, secret) } }
    }

    private fun read(source: Path): T? = try {
        val loaded = JsonParser.parseString(Files.readString(source)) as? JsonObject
        if (loaded == null) null else {
            val repairs = mutableListOf<String>()
            val merged = overlay(GSON.toJsonTree(defaults()).asJsonObject, loaded, "", repairs)
            val value = repair(GSON.fromJson(merged, type), repairs)
            // La ligne contient l'ancienne valeur : ne garder que le nom pour un secret
            repairs.forEach { journal.warn("agribot.log.file_repaired", name, if (secret) it.substringBefore(':') else it) }
            value
        }
    } catch (e: IOException) {
        journal.error("agribot.log.file_error", name, e.toString())
        null
    } catch (e: RuntimeException) {
        // Gson signale un JSON mal formé ou un nombre impossible par plusieurs types d'exceptions
        journal.error("agribot.log.file_error", name, e.toString())
        null
    }

    private fun attempt(block: () -> Unit) {
        try {
            block()
        } catch (e: IOException) {
            journal.error("agribot.log.file_error", name, e.toString())
        }
    }

    companion object {
        // Les valeurs nulles sont écrites : elles montrent les propriétés facultatives, voir overlay
        val GSON: Gson = GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create()

        /**
         * Reprend dans [base] chaque valeur de [loaded] de la même forme.
         * Les listes et les dictionnaires sont repris en entier.
         */
        internal fun overlay(base: JsonObject, loaded: JsonObject, path: String, repairs: MutableList<String>): JsonObject {
            for ((key, expected) in base.entrySet().toList()) {
                val value = loaded.get(key) ?: continue
                when {
                    expected.isJsonNull -> base.add(key, value)
                    // Un texte écrit sans guillemets, par exemple un mot de passe tout en chiffres
                    isText(expected) && value is JsonPrimitive -> base.addProperty(key, value.asString)
                    !sameShape(expected, value) -> repairs.add("$path$key: $value")
                    expected is JsonObject && expected.size() > 0 ->
                        base.add(key, overlay(expected, value.asJsonObject, "$path$key.", repairs))
                    else -> base.add(key, value)
                }
            }
            return base
        }

        private fun sameShape(expected: JsonElement, value: JsonElement): Boolean {
            if (expected !is JsonPrimitive || value !is JsonPrimitive) return expected.javaClass == value.javaClass
            return when {
                expected.isNumber -> value.isNumber && (isDecimal(expected) || !isDecimal(value))
                else -> value.isBoolean
            }
        }

        private fun isText(element: JsonElement): Boolean = element is JsonPrimitive && element.isString

        private fun isDecimal(number: JsonPrimitive): Boolean = number.asString.any { it == '.' || it == 'e' || it == 'E' }
    }
}
