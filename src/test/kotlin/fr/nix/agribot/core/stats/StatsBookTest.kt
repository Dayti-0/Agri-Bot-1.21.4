package fr.nix.agribot.core.stats

import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.storage.JsonStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class StatsBookTest {
    @TempDir
    lateinit var folder: Path
    private val clock = Clock.fixed(Instant.ofEpochMilli(1_000_000), ZoneOffset.UTC)
    private val file get() = folder.resolve("stats.json")
    private fun book() = StatsBook(JsonStore(file, FarmStats::class.java, Journal(clock), defaults = ::FarmStats, repair = FarmStats::repaired), clock)

    @Test
    fun `compte les recoltes et les graines plantees`() {
        val book = book()
        val brocoli = Plants.default
        book.planted(brocoli)
        assertEquals(-brocoli.cost, book.stats.total.profit)
        book.harvested(brocoli)
        assertEquals(brocoli.profit, book.stats.total.profit)
        assertEquals(PlantTotals(1, 1, brocoli.revenue, brocoli.cost), book().stats.plants["Brocoli"])
        assertEquals(1_000_000, book.stats.since)
    }

    @Test
    fun `garde les soixante derniers passages`() {
        val book = book()
        repeat(70) { book.sessionFinished(SessionSummary(startedAt = it.toLong(), plant = "Brocoli")) }
        assertEquals(70, book.stats.sessions)
        assertEquals((10L..69L).toList(), book().stats.recent.map { it.startedAt })
    }

    @Test
    fun `remise a zero`() {
        val book = book()
        book.harvested(Plants.default)
        book.reset()
        assertTrue(book().stats.isEmpty)
    }

    @Test
    fun `repare un fichier modifie a la main`() {
        Files.writeString(file, """{"sessions": -3, "plants": {"Ail": {"harvested": 2, "revenue": 10}, "Chou": {"harvested": -1}, "Pois": null},
            "recent": [{"plant": "Ail", "profit": 5}, null, {"plant": null}]}""")
        val stats = book().stats
        assertEquals(0, stats.sessions)
        assertEquals(mapOf("Ail" to PlantTotals(harvested = 2, revenue = 10.0)), stats.plants)
        assertEquals(listOf("Ail"), stats.recent.map { it.plant })
    }
}
