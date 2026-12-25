package fr.nix.agribot.core.journal

import fr.nix.agribot.core.simulation.FakeClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset

class JournalTest {
    @TempDir
    lateinit var folder: Path
    private val clock = FakeClock(Instant.parse("2026-03-10T14:00:00Z"), ZoneOffset.UTC)

    @Test
    fun `garde les dernieres lignes et previent a chaque nouvelle ligne`() {
        val journal = Journal(clock, capacity = 3)
        val received = mutableListOf<String>()
        journal.sink = { received += it.text.key }
        repeat(5) { journal.info("ligne$it") }
        assertEquals(listOf("ligne2", "ligne3", "ligne4"), journal.entries.map { it.text.key })
        assertEquals(5, received.size)
        assertEquals(5, journal.revision)
        journal.clear()
        assertEquals(6, journal.revision)
        assertTrue(journal.entries.isEmpty())
    }

    @Test
    fun `le fichier ne grossit pas sans fin`() {
        val file = folder.resolve("dossier/journal.log")
        val journal = JournalFile(file, ZoneOffset.UTC, maxBytes = 1000)
        repeat(100) { journal.append(clock.instant(), Level.WARN, "événement $it\nsuite") }
        assertTrue(Files.size(file) <= 1100)
        assertTrue(Files.size(folder.resolve("dossier/journal.log.1")) <= 1100)
        assertEquals("2026-03-10 14:00:00 [WARN] événement 99 suite", Files.readAllLines(file).last())
        assertEquals(2, Files.list(file.parent).use { it.count() })
    }

    @Test
    fun `un dossier inaccessible ne fait rien planter`() {
        Files.writeString(folder.resolve("fichier"), "")
        repeat(2) { JournalFile(folder.resolve("fichier/journal.log"), ZoneOffset.UTC).append(clock.instant(), Level.INFO, "texte") }
    }
}
