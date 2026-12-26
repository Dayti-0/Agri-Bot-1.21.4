package fr.nix.agribot.core.config

import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class LegacyImportTest {
    @TempDir
    lateinit var folder: Path

    private fun write(name: String, text: String) = Files.writeString(folder.resolve(name), text)

    /** Aucune valeur n'est celle par défaut : un réglage oublié se verrait */
    private fun writeOldFiles() {
        write("agribot.json", """{
            "serverAddress": "play.ferme.fr", "loginPassword": "azerty12", "selectedPlant": "Tomates", "growthBoost": 31.5,
            "stations": ["st1", "", " st2 ", ""], "homeCoffre": "seaux", "homeBackup": "secours", "homeGraines": "graines", "homeMouvement": "spawn",
            "targetBucketCount": 12, "waterDurationMinutes": 620, "startupDelayMinutes": 0, "delayAfterTeleport": 2500,
            "maxMenuOpenAttempts": 4, "maxChestOpenAttempts": 5, "connectionRetryDelaySeconds": 45, "teleportTimeoutSeconds": 12,
            "bucketRefillTimeoutSeconds": 8, "maxHarvestingRetries": 6, "autoRecoveryEnabled": false
        }""")
        write("agribot_autoresponse.json", """{"mistralApiKey": "cle-api-1", "enabled": true, "testModeActive": true,
            "detectionWindowSeconds": 90, "playerUsername": "Dayti", "damnFriends": ["neige", "alex"]}""")
        write("agribot_stats.json", """{"totalSessions": 12, "totalStationsCompleted": 30, "totalRevenue": 100.0, "totalCost": 40.0, "totalProfit": 60.0,
            "plantStats": {"Tomates": {"sessions": 12, "stations": 30, "revenue": 100.0, "cost": 40.0, "profit": 60.0}}}""")
    }

    @Test
    fun `reprend tous les reglages de la version 1`() {
        writeOldFiles()
        val farm = Farm(folder = folder)
        val settings = farm.core.settings
        assertEquals("play.ferme.fr", settings.server.address)
        assertEquals(CropSettings("Tomates", 31.5f, 620), settings.crop)
        assertEquals(listOf(Station("st1"), Station("st2")), settings.stations)
        assertEquals(Homes("seaux", "secours", "graines", "spawn"), settings.homes)
        assertEquals(BucketSettings(target = 12), settings.buckets)
        assertEquals(Timings(afterTeleportMs = 2500, teleportTimeoutSeconds = 12, bucketRefillTimeoutSeconds = 8), settings.timings)
        assertEquals(Limits(menuAttempts = 4, chestAttempts = 5, harvestAttempts = 6, errorRetrySeconds = 45, autoRecovery = false), settings.limits)
        assertEquals(AutoReplySettings(true, 90, "Dayti", listOf("neige", "alex"), mark = true), settings.autoReply)
        assertEquals(Secrets("azerty12", "cle-api-1"), farm.core.secrets)
        assertEquals(12, farm.core.stats.stats.sessions)
        assertEquals(60.0, farm.core.stats.stats.total.profit)
        assertEquals(30, farm.core.stats.stats.plants.getValue("Tomates").harvested)
        assertEquals("agribot.log.imported", farm.journal.entries.last().text.key)
    }

    @Test
    fun `n'importe qu'une fois et laisse les anciens fichiers intacts`() {
        writeOldFiles()
        val before = Files.readString(folder.resolve("agribot.json"))
        val farm = Farm(folder = folder)
        farm.core.save(farm.core.settings.copy(crop = CropSettings("Vixen")))
        farm.restartGame()
        assertEquals("Vixen", farm.core.settings.crop.plant)
        assertFalse(farm.core.isFirstLaunch)
        assertEquals(before, Files.readString(folder.resolve("agribot.json")))
    }

    @Test
    fun `efface les anciens fichiers sur demande`() {
        writeOldFiles()
        write("agribot.json.backup", "{}")
        val farm = Farm(folder = folder)
        assertEquals(4, farm.core.legacy.oldFiles().size)
        farm.core.legacy.deleteOldFiles()
        assertEquals(emptyList<Path>(), farm.core.legacy.oldFiles())
        assertTrue(Files.exists(folder.resolve("agribot/settings.json")))
        assertEquals("azerty12", farm.core.secrets.password)
    }

    @Test
    fun `l'auto-reponse activee par defaut mais sans cle n'est pas reprise`() {
        write("agribot_autoresponse.json", """{"mistralApiKey": "", "enabled": true}""")
        assertFalse(Farm(folder = folder).core.settings.autoReply.enabled)
    }

    @Test
    fun `se rabat sur la sauvegarde, et ne plante pas sur un fichier abime`() {
        write("agribot.json", "{ pas du json")
        write("agribot.json.backup", """{"selectedPlant": "Ail", "loginPassword": 1234}""")
        write("agribot_stats.json", "[]")
        val farm = Farm(folder = folder)
        assertEquals("Ail", farm.core.settings.crop.plant)
        assertEquals("1234", farm.core.secrets.password)
    }

    @Test
    fun `sans ancien fichier, part des reglages par defaut`() {
        val farm = Farm(folder = folder)
        assertTrue(farm.core.isFirstLaunch)
        assertEquals(Settings(), farm.core.settings)
        assertNull(farm.core.legacy.read())
    }
}
