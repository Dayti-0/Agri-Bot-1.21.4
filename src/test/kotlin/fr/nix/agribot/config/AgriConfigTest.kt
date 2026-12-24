package fr.nix.agribot.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.time.ZoneId

class AgriConfigTest {
    private fun at(hour: Int, minute: Int) = LocalDateTime.of(2026, 1, 15, hour, minute)
    private fun millis(date: LocalDateTime) = date.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun `une configuration valide n'est pas modifiee`() {
        val config = AgriConfig()
        assertTrue(config.repair().isEmpty())
        assertEquals(AgriConfig(), config)
    }

    @Test
    fun `une valeur invalide est corrigee sans toucher au reste`() {
        val config = AgriConfig(loginPassword = "secret", growthBoost = -5f, homeCoffre = "maison")
        config.setStation(3, " station4 ")
        assertEquals(1, config.repair().size)
        assertEquals(AgriConfig.DEFAULT_GROWTH_BOOST, config.growthBoost)
        assertEquals("secret", config.loginPassword)
        assertEquals("maison", config.homeCoffre)
        assertEquals(listOf("station4"), config.getActiveStations())
    }

    @Test
    fun `la liste des stations garde toujours 30 lignes`() {
        val config = AgriConfig(stations = mutableListOf("a", "b"))
        config.repair()
        assertEquals(AgriConfig.STATION_COUNT, config.stations.size)
        assertEquals(listOf("a", "b"), config.getActiveStations())
    }

    @Test
    fun `une duree d'eau inconnue prend la duree connue juste en dessous`() {
        assertEquals(380, AgriConfig(waterDurationMinutes = 400).also { it.repair() }.waterDurationMinutes)
        assertEquals(300, AgriConfig(waterDurationMinutes = 10).also { it.repair() }.waterDurationMinutes)
        assertEquals(720, AgriConfig(waterDurationMinutes = 5000).also { it.repair() }.waterDurationMinutes)
    }

    @Test
    fun `le boost accepte les decimales et refuse le reste`() {
        assertEquals(29f, AgriConfig.parseBoost("29"))
        assertEquals(29.5f, AgriConfig.parseBoost(" 29,5 "))
        assertEquals(1000f, AgriConfig.parseBoost("99999"))
        assertEquals(0f, AgriConfig.parseBoost("-3"))
        assertEquals(null, AgriConfig.parseBoost("NaN"))
        assertEquals(null, AgriConfig.parseBoost("abc"))
        assertEquals("29", AgriConfig.formatBoost(29f))
        assertEquals("29.5", AgriConfig.formatBoost(29.5f))
    }

    @Test
    fun `le redemarrage du serveur va de 5h40 a 6h40`() {
        val config = AgriConfig()
        assertFalse(config.isServerRestartPeriod(at(5, 39)))
        assertTrue(config.isServerRestartPeriod(at(5, 40)))
        assertTrue(config.isServerRestartPeriod(at(6, 39)))
        assertFalse(config.isServerRestartPeriod(at(6, 40)))
        assertEquals(40 * 60_000L, config.getTimeUntilRestartEnd(at(6, 0)))
        assertEquals(0L, config.getTimeUntilRestartEnd(at(7, 0)))
    }

    @Test
    fun `une pause qui finit pendant le redemarrage va jusqu'a 6h40`() {
        val config = AgriConfig()
        assertEquals(3600, config.adjustPauseForServerRestart(3600, at(1, 0)))
        assertEquals(2 * 3600 + 40 * 60 + 1, config.adjustPauseForServerRestart(2 * 3600, at(4, 0)))
        assertEquals(40 * 60 + 1, config.adjustPauseForServerRestart(60, at(6, 0)))
    }

    @Test
    fun `les plantes ne poussent pas pendant le redemarrage`() {
        val config = AgriConfig()
        val start = at(5, 0)
        // 1 h de pousse a partir de 5h00: 40 min avant le redemarrage, 20 min apres -> 7h00
        assertEquals(2 * 3600, config.calculateAdjustedRemainingGrowthTime(millis(start), 3600, start))
        // Pousse finie avant le redemarrage
        assertEquals(1800, config.calculateAdjustedRemainingGrowthTime(millis(start), 1800, start))
        // Redemarrage deja passe: 40 min poussees sur 2 h
        assertEquals(80 * 60, config.calculateAdjustedRemainingGrowthTime(millis(start), 7200, at(6, 40)))
        // Deja mur
        assertEquals(60, config.calculateAdjustedRemainingGrowthTime(millis(start), 60, at(12, 0)))
    }
}
