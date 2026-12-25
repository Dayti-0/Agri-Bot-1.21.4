package fr.nix.agribot.core.farm

import fr.nix.agribot.core.config.CropSettings
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.time.TimeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class PlannerTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val planner = Planner(paris)
    private val names = listOf("a", "b", "c")

    /** Laitue : 10 minutes ; Ail : 2 heures ; Iris Pyrobrase : 24 heures. Sans boost pour compter facilement. */
    private fun settings(plant: String = "Ail", water: Int = 720) =
        Settings(stations = names.map { Station(it) }, crop = CropSettings(plant, 0f, water))

    private fun at(text: String): Instant = LocalDateTime.parse(text).atZone(paris).toInstant()
    private fun millis(text: String) = at(text).toEpochMilli()
    private val margin = Duration.ofMinutes(Settings().schedule.harvestMarginMinutes.toLong())

    @Test
    fun `part quand la derniere station sera prete a l'arrivee du bot`() {
        val records = mapOf(
            "a" to StationRecord("Ail", plantedAt = millis("2026-03-10T14:00"), wateredAt = millis("2026-03-10T14:00")),
            "b" to StationRecord("Ail", plantedAt = millis("2026-03-10T14:01"), wateredAt = millis("2026-03-10T14:01")),
            "c" to StationRecord("Ail", plantedAt = millis("2026-03-10T14:02"), wateredAt = millis("2026-03-10T14:02")),
        )
        val plan = planner.next(at("2026-03-10T14:03"), settings(), names, records::getValue)
        assertEquals(Work.HARVEST, plan.work)
        assertEquals(at("2026-03-10T16:02") + margin - Planner.FASTEST_VISIT.multipliedBy(2), Instant.ofEpochMilli(plan.at))
    }

    @Test
    fun `revient arroser avant que la premiere station soit a sec`() {
        val planted = StationRecord("Iris Pyrobrase", plantedAt = millis("2026-03-10T08:00"), wateredAt = millis("2026-03-10T08:00"))
        val plan = planner.next(at("2026-03-10T08:05"), settings("Iris Pyrobrase", water = 300), names) { planted }
        assertEquals(Work.WATER, plan.work)
        assertEquals(at("2026-03-10T13:00") - Planner.WATER_MARGIN - Planner.SLOWEST_VISIT.multipliedBy(2), Instant.ofEpochMilli(plan.at))
    }

    @Test
    fun `ne prevoit pas d'arrosage quand l'eau tient jusqu'a la recolte`() {
        val planted = StationRecord("Ail", plantedAt = millis("2026-03-10T08:00"), wateredAt = millis("2026-03-10T08:00"))
        assertNull(planner.nextWatering(settings(water = 300), names) { planted })
        assertFalse(planner.needsWater(at("2026-03-10T08:01"), settings(water = 300), planted))
    }

    @Test
    fun `arrose si l'eau ne tiendra pas jusqu'a la fin de la pousse`() {
        val planted = StationRecord("Ail", plantedAt = millis("2026-03-10T12:00"), wateredAt = millis("2026-03-10T08:00"))
        assertTrue(planner.needsWater(at("2026-03-10T12:01"), settings(water = 300), planted))
        assertTrue(planner.needsWater(at("2026-03-10T12:01"), settings(), StationRecord()))
    }

    @Test
    fun `une station en panne ne decale pas les autres`() {
        val records = mapOf(
            "a" to StationRecord("Ail", plantedAt = millis("2026-03-10T10:00"), wateredAt = millis("2026-03-10T10:00")),
            "b" to StationRecord("Ail", plantedAt = millis("2026-03-10T14:00"), wateredAt = millis("2026-03-10T09:00"), failedAt = millis("2026-03-10T14:01")),
            "c" to StationRecord(),
        )
        assertEquals(at("2026-03-10T12:00") + margin, planner.nextHarvest(at("2026-03-10T14:02"), settings(), names, records::getValue))
        assertNull(planner.nextWatering(settings(), names, records::getValue))
    }

    @Test
    fun `une station replantee a la main ne fait pas attendre les autres`() {
        val records = mapOf(
            "a" to StationRecord("Ail", plantedAt = millis("2026-03-10T11:00"), wateredAt = millis("2026-03-10T11:00")),
            "b" to StationRecord("Ail", plantedAt = millis("2026-03-10T13:30"), wateredAt = millis("2026-03-10T13:30")),
            "c" to StationRecord("Ail", plantedAt = millis("2026-03-10T11:20"), wateredAt = millis("2026-03-10T11:20")),
        )
        fun next(now: String) = Instant.ofEpochMilli(planner.next(at(now), settings(), names, records::getValue).at)
        val departure = at("2026-03-10T13:20") + margin - Planner.FASTEST_VISIT
        assertEquals(departure, next("2026-03-10T13:00"))
        assertEquals(departure, next("2026-03-10T13:10"))
        assertEquals(listOf("a", "c"), planner.stationsToHarvest(departure, settings(), names, records::getValue))
    }

    @Test
    fun `une recolte passe avant un arrosage plus tardif`() {
        val records = mapOf(
            "a" to StationRecord("Ail", plantedAt = millis("2026-03-10T10:00"), wateredAt = millis("2026-03-10T10:00")),
            "b" to StationRecord("Iris Pyrobrase", plantedAt = millis("2026-03-10T10:00"), wateredAt = millis("2026-03-10T10:00")),
            "c" to StationRecord("Iris Pyrobrase", plantedAt = millis("2026-03-10T10:00"), wateredAt = millis("2026-03-10T10:00")),
        )
        val plan = planner.next(at("2026-03-10T10:05"), settings(water = 300), names, records::getValue)
        assertEquals(Work.HARVEST to at("2026-03-10T12:00") + margin, plan.work to Instant.ofEpochMilli(plan.at))
    }

    @Test
    fun `sans rien savoir, attend une pousse complete`() {
        val plan = planner.next(at("2026-03-10T14:00"), settings(), names) { StationRecord() }
        assertEquals(at("2026-03-10T16:00") + margin, Instant.ofEpochMilli(plan.at))
        assertEquals(WaitReason.GROWTH, plan.reason)
    }

    @Test
    fun `ne repart jamais avant une minute`() {
        val late = StationRecord("Laitue", plantedAt = millis("2026-03-10T10:00"), wateredAt = millis("2026-03-10T10:00"))
        val plan = planner.next(at("2026-03-10T14:00"), settings("Laitue"), names) { late }
        assertEquals(at("2026-03-10T14:01"), Instant.ofEpochMilli(plan.at))
    }

    @Test
    fun `repousse un depart qui tomberait pendant le redemarrage`() {
        val planted = StationRecord("Ail", plantedAt = millis("2026-03-10T03:39"), wateredAt = millis("2026-03-10T03:39"))
        val plan = planner.next(at("2026-03-10T03:41"), settings(), names) { planted }
        val restart = Settings().restartWindow
        assertNull(restart.currentAt(Instant.ofEpochMilli(plan.at), paris))
        assertTrue(Instant.ofEpochMilli(plan.at) >= at("2026-03-10T06:30"))
    }

    @Test
    fun `un arrosage prevu pendant le redemarrage se fait juste avant`() {
        val planted = StationRecord("Iris Pyrobrase", plantedAt = millis("2026-03-10T01:00"), wateredAt = millis("2026-03-10T01:00"))
        fun next(now: String) = Instant.ofEpochMilli(planner.next(at(now), settings("Iris Pyrobrase", water = 300), names) { planted }.at)
        val restart = Settings().restartWindow.currentAt(at("2026-03-10T05:50"), paris)!!
        assertEquals(restart.start - Planner.SLOWEST_VISIT.multipliedBy(5), next("2026-03-10T02:00"))
        // Trop tard pour passer avant : attendre la fin du redémarrage
        assertTrue(next(TimeText.clock(restart.start - Duration.ofMinutes(2), paris).let { "2026-03-10T$it" }) >= restart.end)
    }

    @Test
    fun `une plante pas prete a l'heure prevue decale la visite suivante`() {
        val planted = StationRecord("Ail", plantedAt = millis("2026-03-10T10:00"), notReadyAt = millis("2026-03-10T12:05"))
        val pause = Duration.ofMinutes(Settings().schedule.notReadyPauseMinutes.toLong())
        assertEquals(at("2026-03-10T12:05") + pause, planted.readyAt(settings(), paris))
        // De moins en moins souvent : une heure de retard, une heure d'attente
        assertEquals(at("2026-03-10T14:00"), planted.copy(notReadyAt = millis("2026-03-10T13:00")).readyAt(settings(), paris))
        // Une fois replantée, l'ancienne observation ne compte plus
        assertEquals(at("2026-03-10T14:10"), planted.copy(plantedAt = millis("2026-03-10T12:10")).readyAt(settings(), paris))
    }

    @Test
    fun `stations a recolter et a arroser maintenant`() {
        val records = mapOf(
            "a" to StationRecord("Ail", plantedAt = millis("2026-03-10T10:00"), wateredAt = millis("2026-03-10T10:00")),
            "b" to StationRecord("Ail", plantedAt = millis("2026-03-10T13:00"), wateredAt = millis("2026-03-10T08:30")),
            "c" to StationRecord(),
        )
        val now = at("2026-03-10T13:10")
        assertEquals(listOf("a", "c"), planner.stationsToHarvest(now, settings(water = 300), names, records::getValue))
        assertEquals(listOf("b", "c"), planner.stationsToWater(now, settings(water = 300), names, records::getValue))
    }

    @Test
    fun `garde la duree de la plante semee meme si le joueur en choisit une autre`() {
        val planted = StationRecord("Laitue", plantedAt = millis("2026-03-10T10:00"))
        assertEquals(at("2026-03-10T10:10"), planted.readyAt(settings("Iris Pyrobrase"), paris))
        assertEquals(at("2026-03-10T12:00"), planted.copy(plant = "Disparue").readyAt(settings("Ail"), paris))
    }
}
