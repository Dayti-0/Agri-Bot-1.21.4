package fr.nix.agribot.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.readLines

/** Le cœur du bot doit rester testable sans lancer Minecraft. */
class ArchitectureTest {
    @Test
    fun `le coeur n'utilise ni Minecraft ni Fabric`() {
        val sources = Files.walk(Path.of("src/main/kotlin")).use { files -> files.filter { it.extension == "kt" }.toList() }
        assertTrue(sources.size > 30)
        val forbidden = Regex("""\b(net\.minecraft|net\.fabricmc|com\.mojang|fr\.nix\.agribot\.(game|ui))\b""")
        val offenders = sources.flatMap { file -> file.readLines().filter { forbidden.containsMatchIn(it) }.map { "$file : $it" } }
        assertEquals(emptyList<String>(), offenders)
    }
}
