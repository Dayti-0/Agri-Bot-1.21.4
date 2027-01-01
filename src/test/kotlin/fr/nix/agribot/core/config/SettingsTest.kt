package fr.nix.agribot.core.config

import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.plant.PlantPrice
import fr.nix.agribot.core.storage.JsonStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock

class SettingsTest {
    @TempDir
    lateinit var folder: Path
    private val journal = Journal(Clock.systemUTC())
    private val file get() = folder.resolve("settings.json")
    private fun store() = JsonStore(file, Settings::class.java, journal, defaults = ::Settings, repair = Settings::repaired)

    private fun load(json: String): Settings {
        Files.writeString(file, json)
        return store().load()
    }

    @Test
    fun `des reglages enregistres sont relus a l'identique`() {
        val settings = Settings(
            stations = listOf(Station("st1"), Station("st2", enabled = false), Station("ferme", pots = listOf(Pot(-12, 64, 8), Pot(-10, 64, 8, enabled = false)))),
            homes = Homes(buckets = "", seeds = "graines"),
            crop = CropSettings("Tomates", 12.5f, 300),
            hud = HudSettings(corner = HudCorner.BOTTOM_RIGHT),
            prices = mapOf("Zucchini" to PlantPrice(90.0, 1125.0)),
        )
        store().save(settings)
        assertEquals(settings, store().load())
        assertEquals(1125.0, store().load().plantBook.find("Zucchini")!!.revenue)
        assertFalse("plantBook" in Files.readString(file))
    }

    @Test
    fun `les reglages par defaut sont valides`() {
        val repairs = mutableListOf<String>()
        assertEquals(Settings(), Settings().repaired(repairs))
        assertEquals(emptyList<String>(), repairs)
    }

    @Test
    fun `un fichier incomplet garde ses valeurs et complete le reste`() {
        val settings = load("""{"crop": {"plant": "Tomates"}, "stations": [{"name": " st1 "}]}""")
        assertEquals("Tomates", settings.crop.plant)
        assertEquals(29f, settings.crop.boost)
        assertEquals(listOf(Station("st1")), settings.stations)
        assertEquals(Homes(), settings.homes)
    }

    @Test
    fun `des pots abimes ou en double sont retires`() {
        val settings = load("""{"stations": [
            {"name": "st1", "pots": null},
            {"name": "ferme", "pots": [{"x": 1, "y": 64, "z": 2}, null, {"x": 1, "y": 64, "z": 2}, {"x": 3, "y": 64, "z": 2, "enabled": false}]},
            {"name": "serre", "pots": [{"x": 3, "y": 64, "z": 2}, {"x": 5, "y": 64, "z": 2}]}
        ]}""")
        assertEquals(listOf(
            Station("st1"),
            Station("ferme", pots = listOf(Pot(1, 64, 2), Pot(3, 64, 2, enabled = false))),
            Station("serre", pots = listOf(Pot(5, 64, 2))),
        ), settings.stations)
    }

    @Test
    fun `chaque valeur impossible est remplacee seule`() {
        val settings = load("""{
            "server": {"address": "   "},
            "crop": {"plant": "Cactus", "boost": -5, "waterMinutes": 725},
            "stations": [{"name": "st1"}, null, {"name": ""}, {"name": "ST1"}, {"name": "st2", "enabled": false}],
            "buckets": {"target": 99, "singleStart": 5000},
            "schedule": {"harvestMarginMinutes": 7, "eventPauseMinutes": -1},
            "timings": {"afterTeleportMs": "vite", "menuSettleMs": 3.5},
            "limits": {"bucketsPerStation": 0},
            "autoReply": {"damnFriends": ["neige", null, ""]},
            "hud": {"corner": "MILIEU", "visible": "oui"},
            "serverTexts": {"stationFull": " ", "forcedTeleport": []},
            "prices": {"Tomates": {"cost": 1, "revenue": 2}, "Cactus": {"cost": 1, "revenue": 2}, "Chou": {"cost": -1, "revenue": 2}}
        }""")
        assertEquals("play.survivalworld.fr", settings.server.address)
        assertEquals(CropSettings("Brocoli", 29f, 720), settings.crop)
        assertEquals(listOf(Station("st1"), Station("st2", false)), settings.stations)
        assertEquals(BucketSettings(), settings.buckets)
        assertEquals(ScheduleSettings(harvestMarginMinutes = 7), settings.schedule)
        assertEquals(Timings(), settings.timings)
        assertEquals(Limits(), settings.limits)
        assertEquals(listOf("neige"), settings.autoReply.damnFriends)
        assertEquals(HudSettings(), settings.hud)
        assertEquals(ServerTexts().stationFull, settings.serverTexts.stationFull)
        assertEquals(setOf("Tomates"), settings.prices.keys)
        assertTrue(journal.entries.count { it.text.key == "agribot.log.file_repaired" } >= 12) { journal.entries.joinToString("\n") }
    }

    @Test
    fun `des textes serveur vides ou un null ne font rien planter`() {
        val settings = load("""{"server": null, "homes": null, "stations": null, "prices": null, "serverTexts": {"forcedTeleport": [""]}}""")
        assertEquals(Settings(), settings)
    }

    @Test
    fun `une duree d'eau inconnue est arrondie en dessous`() {
        assertEquals(300, load("""{"crop": {"waterMinutes": 10}}""").crop.waterMinutes)
        assertEquals(620, load("""{"crop": {"waterMinutes": 650}}""").crop.waterMinutes)
        assertEquals(720, load("""{"crop": {"waterMinutes": 9999}}""").crop.waterMinutes)
    }

    @Test
    fun `problemes a corriger avant de demarrer`() {
        val problems = findProblems(Settings(), Secrets())
        assertEquals(setOf("agribot.problem.no_password", "agribot.problem.no_station"), problems.filter { it.blocking }.map { it.text.key }.toSet())
        assertTrue(problems.first().blocking)

        val ready = Settings(stations = listOf(Station("st1")))
        assertEquals(emptyList<Problem>(), findProblems(ready, Secrets("x")).filter { it.blocking })
        // Un serveur sans /login n'a pas besoin de mot de passe, et une IA sans clé n'empêche plus de farmer
        val open = ready.copy(server = ServerSettings(useLogin = false), autoReply = AutoReplySettings(enabled = true))
        assertEquals(emptyList<Problem>(), findProblems(open, Secrets()).filter { it.blocking })
        assertTrue(findProblems(open, Secrets()).any { it.page == SettingsPage.AUTO_REPLY } || System.getenv("MISTRAL_API_KEY") != null)
    }

    @Test
    fun `les secrets ne s'affichent jamais`() {
        val secrets = Secrets("monMotDePasse", "maCle123")
        assertFalse("monMotDePasse" in secrets.toString())
        assertFalse("maCle123" in secrets.toString())
        assertEquals("login **** puis ****", secrets.redact("login monMotDePasse puis maCle123"))
        assertEquals("rien", Secrets("", "").redact("rien"))
    }
}
