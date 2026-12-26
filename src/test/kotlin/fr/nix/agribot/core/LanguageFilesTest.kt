package fr.nix.agribot.core

import com.google.gson.JsonParser
import fr.nix.agribot.core.chat.Category
import fr.nix.agribot.core.config.HudCorner
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.farm.Stage
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.farm.Work
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readText

/** Les textes du mod : le code n'utilise que des clés qui existent, avec le bon nombre de valeurs. */
class LanguageFilesTest {
    private val french = load("fr_fr")
    private val english = load("en_us")
    private val sources = listOf("src/main/kotlin", "src/client/kotlin").flatMap { folder ->
        Files.walk(Path.of(folder)).use { files -> files.filter { it.extension == "kt" }.map { it.readText() }.toList() }
    }

    private fun load(language: String): Map<String, String> =
        JsonParser.parseString(Path.of("src/main/resources/assets/agribot/lang/$language.json").readText())
            .asJsonObject.asMap().mapValues { it.value.asString }

    /** Clés écrites dans le code. Une partie calculée devient un joker. */
    private val usedKeys = sources.flatMap { KEY.findAll(it).map { match -> match.groupValues[1] } }.filterNot { it.endsWith(".json") }.toSet()

    @Test
    fun `les deux langues disent la meme chose`() {
        assertEquals(french.keys, english.keys)
        assertEquals(emptyList<String>(), french.keys.filter { placeholders(french.getValue(it)) != placeholders(english.getValue(it)) })
        for ((key, text) in french + english) {
            assertTrue(text.isNotBlank()) { key }
            // Le jeu remplace un texte mal formé par « Format error »
            assertTrue(text.replace("%s", "").replace("%%", "").none { it == '%' }) { "$key : $text" }
        }
    }

    @Test
    fun `chaque texte utilise existe`() {
        val missing = usedKeys.filterNot { used -> french.keys.any(pattern(used)::matches) || "$used.title" in french }
        assertEquals(emptyList<String>(), missing)
    }

    @Test
    fun `les textes choisis selon une valeur existent tous`() {
        val names = { values: List<Enum<*>> -> values.map { it.name.lowercase() } }
        val expected = names(Work.entries).flatMap { listOf("agribot.work.$it", "agribot.status.$it") } +
            names(WaitReason.entries).map { "agribot.wait.$it" } +
            names(Stage.entries).map { "agribot.stage.$it.detail" } +
            names(HudCorner.entries).map { "agribot.hud.corner.$it" } +
            names(Mode.entries).flatMap { listOf("agribot.mode.$it", "agribot.mode.$it.hint") } +
            names(Category.entries).map { "agribot.category.$it" }
        assertEquals(emptyList<String>(), expected.filterNot(french::containsKey))
    }

    @Test
    fun `aucun texte n'est inutile`() {
        val patterns = usedKeys.map(::pattern)
        val unused = french.keys.filterNot { key ->
            val base = SUFFIXES.firstOrNull(key::endsWith)?.let(key::removeSuffix)
            patterns.any { it.matches(key) || base != null && it.matches(base) }
        }
        assertEquals(emptyList<String>(), unused)
    }

    @Test
    fun `chaque texte recoit autant de valeurs qu'il en attend`() {
        var checked = 0
        for (source in sources) for (call in CALL.findAll(source)) {
            val arguments = arguments(source, call.range.last + 1)
            // Valeurs transmises en bloc
            if (arguments.any { it.startsWith("*") }) continue
            for (key in KEY.findAll(arguments.firstOrNull() ?: continue).map { it.groupValues[1] }.filter(french::containsKey)) {
                assertEquals(placeholders(french.getValue(key)), arguments.size - 1) { "$key dans ${call.value}${arguments.joinToString()})" }
                checked++
            }
        }
        assertTrue(checked > 200) { "$checked appels seulement" }
    }

    private fun placeholders(text: String) = text.split("%s").size - 1

    private fun pattern(key: String) = Regex(VARIABLE.split(key).joinToString("[a-z0-9_]+") { Regex.escape(it) })

    /** Découpe les paramètres d'un appel. @param start Juste après la parenthèse ouvrante */
    private fun arguments(source: String, start: Int): List<String> {
        val arguments = mutableListOf<String>()
        var from = start
        var index = start
        var depth = 0
        while (true) {
            when (source[index]) {
                '(', '[', '{' -> depth++
                '"' -> index = endOfString(source, index)
                ')', ']', '}' -> if (depth-- == 0) return (arguments + source.substring(from, index).trim()).filter { it.isNotEmpty() }
                ',' -> if (depth == 0) {
                    arguments += source.substring(from, index).trim()
                    from = index + 1
                }
            }
            index++
        }
    }

    /** @return la position du guillemet fermant */
    private fun endOfString(source: String, start: Int): Int {
        var index = start + 1
        while (source[index] != '"') {
            when {
                source[index] == '\\' -> index++
                source.startsWith("\${", index) -> index = endOfTemplate(source, index + 2)
            }
            index++
        }
        return index
    }

    private fun endOfTemplate(source: String, start: Int): Int {
        var index = start
        while (source[index] != '}') {
            if (source[index] == '"') index = endOfString(source, index)
            index++
        }
        return index
    }

    private companion object {
        val KEY = Regex(""""(agribot\.[^"\s]+)"""")
        val VARIABLE = Regex("""\$\{[^}]*\}|\$\w+""")
        val CALL = Regex("""\b(msg|tr|Msg|info|warn|error)\(""")

        /** Textes qui accompagnent un réglage ou une question */
        val SUFFIXES = listOf(".hint", ".title", ".text", ".confirm")
    }
}
