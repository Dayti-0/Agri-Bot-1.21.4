package fr.nix.agribot.core.bot

import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.Homes
import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.core.game.countBuckets
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.time.Duration
import kotlin.random.Random

/** Des jours entiers d'incidents tirés au hasard, à n'importe quel moment du travail. */
class EnduranceTest {
    private class Trouble(val farm: Farm, val random: Random) {
        private class Repair(val at: Long, val action: () -> Unit)

        private val repairs = mutableListOf<Repair>()
        val history = mutableListOf<String>()

        init {
            farm.server.afterHarvest = { hide("récolte") { if (random.nextBoolean()) farm.server.kick("Timed out") else farm.server.forceCloseMenu() } }
            farm.server.afterSowing = { hide("semis") { farm.server.kick("Timed out") } }
        }

        /** Le geste a réussi, mais le bot n'en voit pas le résultat */
        private fun hide(what: String, trouble: () -> Unit) {
            if (random.nextInt(GESTURES_BETWEEN_TROUBLES) > 0) return
            history.add("$what cachée à ${farm.server.placeName} à ${farm.clock.instant().atZone(farm.zone).toLocalDateTime()}")
            trouble()
        }

        private fun after(minutes: Double, action: () -> Unit) {
            repairs.add(Repair(farm.clock.millis() + (minutes * 60_000).toLong(), action))
        }

        /** Le joueur finit par revenir quand le bot l'attend */
        fun callPlayer() {
            if (farm.bot.attention == null || !farm.bot.isPaused || repairs.isNotEmpty()) return
            after(minutes = 15.0) {
                farm.server.captcha = false
                farm.bot.resume()
            }
        }

        fun repair(all: Boolean = false) {
            val due = repairs.filter { all || it.at <= farm.clock.millis() }
            repairs.removeAll(due)
            due.forEach { it.action() }
        }

        fun end() {
            repair(all = true)
            farm.server.afterHarvest = {}
            farm.server.afterSowing = {}
        }

        fun strike() {
            val server = farm.server
            val kind = random.nextInt(15)
            history.add("$kind à ${farm.clock.instant().atZone(farm.zone).toLocalDateTime()} pendant ${farm.bot.task}")
            when (kind) {
                0 -> server.kick("Timed out")
                1 -> if (server.isAtFarm) server.sendToHub(remembers = random.nextInt(3) > 0)
                2 -> if (server.isAtFarm) server.startEvent("Vous avez été téléporté à l'event !")
                3 -> server.message("Steve souhaite se téléporter à vous. /tpaccept pour accepter")
                4 -> server.message("Téléportation des joueurs vers l'arène dans 5 minutes")
                5 -> {
                    val place = server.places.keys.random(random)
                    server.closedPlaces += place
                    after(minutes = 3.0) { server.closedPlaces -= place }
                }
                6 -> {
                    server.eauWorks = false
                    after(minutes = 1.0) { server.eauWorks = true }
                }
                7 -> {
                    server.captcha = true
                    server.kick("Connexion perdue")
                    after(minutes = 10.0) { server.solveCaptcha() }
                }
                8 -> {
                    server.refusesConnection = "Connection refused"
                    server.kick("Serveur en maintenance")
                    after(minutes = 25.0) { server.refusesConnection = null }
                }
                9 -> {
                    farm.bot.pause()
                    after(minutes = 2.0) { farm.bot.resume() }
                }
                10 -> {
                    server.isPlayerBusy = true
                    after(minutes = 0.5) { server.isPlayerBusy = false }
                }
                11 -> server.forceCloseMenu()
                12 -> {
                    farm.restartGame()
                    farm.bot.start()
                }
                13 -> {
                    val block = (server.pots.keys + NEAR_CHESTS).random(random)
                    server.closedBlocks += block
                    after(minutes = 3.0) { server.closedBlocks -= block }
                }
                // Poussé par un animal ou un autre joueur
                14 -> server.position?.let { server.body.put(it.copy(x = it.x + random.nextDouble(-1.0, 1.0), z = it.z + random.nextDouble(-1.0, 1.0))) }
            }
        }
    }

    @ParameterizedTest
    @MethodSource("seeds")
    fun `se remet de tout et ne perd pas le compte`(seed: Int) {
        val farm = Farm()
        // Trois stations seules, et quatre autour d'un même home
        val pots = Farm.HORSESHOE.drop(3).take(4)
        repeat(3) { farm.server.addStation("st$it") }
        pots.forEach { farm.server.addPot(it) }
        farm.server.addPlace("ferme", Farm.HORSESHOE_HOME)
        // Des coffres loin des stations, à côté d'elles, ou les deux
        val hasFar = seed % 3 != 1
        val hasNear = seed % 3 != 0
        val seeds = Array(27) { Farm.seeds() }
        val buckets = arrayOf(FakeServer.buckets(16), FakeServer.buckets(16))
        val chests = mutableListOf<Array<Item?>>()
        if (hasFar) chests += listOf(farm.server.addChest("graines", *seeds), farm.server.addChest("coffre", *buckets))
        if (hasNear) chests += NEAR_CHESTS.zip(listOf(seeds, buckets)).map { (spot, items) -> farm.server.putChest(spot, items = items) }
        farm.configure {
            it.copy(
                stations = it.stations + Station("ferme", pots = pots.map { pot -> Pot(pot) }),
                chests = if (hasNear) listOf(Chest("ferme", NEAR_CHESTS[0], seeds = true), Chest("ferme", NEAR_CHESTS[1], buckets = true)) else emptyList(),
                homes = if (hasFar) Homes(buckets = "coffre", seeds = "graines") else Homes(buckets = ""),
            )
        }
        fun allBuckets() = (chests.flatMap { it.toList() } + farm.server.carried + farm.server.dropped).countBuckets()
        val bucketsAtFirst = allBuckets()
        farm.server.predictsWater = seed % 2 == 0
        farm.server.blocksDelay = seed % 4 * 20
        farm.server.loginServer = (seed % 5 * 20).takeIf { seed % 3 == 0 }
        farm.bot.start()

        val trouble = Trouble(farm, Random(seed))
        val start = farm.clock.millis()
        var lastTour = start
        while (farm.clock.millis() < start + DAYS * DAY_MS) {
            trouble.repair()
            trouble.callPlayer()
            val plan = farm.bot.plan
            val wait = if (farm.bot.phase == Phase.WAITING && plan != null) plan.at - farm.clock.millis() else 0
            // Rien n'arrive pendant une longue attente : y sauter
            if (wait > 60_000 && !farm.bot.isPaused) farm.clock.advance(Duration.ofMillis(minOf(wait - 1000, 60_000)))
            farm.tick()
            if (farm.bot.isActing && trouble.random.nextInt(TICKS_BETWEEN_TROUBLES) == 0) trouble.strike()

            fun story() = "graine $seed\n${trouble.history.takeLast(8).joinToString("\n")}\n${farm.report()}"
            assertTrue(farm.bot.isRunning) { "le bot s'est arrêté, ${story()}" }
            if (plan?.reason == WaitReason.GROWTH || plan?.reason == WaitReason.WATER) lastTour = farm.clock.millis()
            assertTrue(farm.clock.millis() - lastTour < DAY_MS / 2) { "plus aucun passage terminé depuis 12 h, ${story()}" }
        }

        // Le calme revient : après une visite de chaque station, tout est en ordre
        trouble.end()
        farm.bot.resume()
        farm.runUntil("fin du tour", maxMinutes = 600) { farm.bot.plan?.reason.let { it == WaitReason.GROWTH || it == WaitReason.WATER } }
        farm.bot.stop()
        farm.bot.start(everything = true)
        farm.runUntil("tour complet", maxMinutes = 600) { farm.bot.plan?.reason.let { it == WaitReason.GROWTH || it == WaitReason.WATER } }
        fun story() = "graine $seed, ${trouble.history.size} incidents\n${trouble.history.joinToString("\n")}\n${farm.report()}"
        assertTrue(farm.server.keysHeld.isEmpty()) { story() }
        assertTrue(farm.server.stations.all { it.plant != null }) { story() }
        assertTrue(farm.core.settings.activeStations.all { farm.core.ledger.station(it).isPlanted }) { story() }
        assertTrue("agribot.log.crash" !in farm.journalKeys()) { story() }
        assertEquals(0, farm.server.uselessLogins, "mots de passe envoyés pour rien, ${story()}")

        val possible = DAYS * 24 * 60 / Plants.default.growthMinutes(farm.core.settings.crop.boost)
        val harvests = farm.server.stations.map { it.harvests }
        println("graine $seed : ${trouble.history.size} incidents, récoltes $harvests sur $possible, connexions ${farm.server.connections}, sec ${farm.server.stations.sumOf { it.dryMinutes }} min, stats ${farm.core.stats.stats.total}")
        assertTrue(harvests.all { it >= possible / 2 }) { "$harvests sur $possible possibles, ${story()}" }
        assertEquals(harvests.sum(), farm.core.stats.stats.total.harvested, "récoltes comptées, ${story()}")
        assertEquals(farm.server.stations.sumOf { it.plantings }, farm.core.stats.stats.total.planted, "semis comptés, ${story()}")
        assertEquals(bucketsAtFirst, allBuckets(), "seaux, ${story()}")
    }

    companion object {
        /** Dix tirages, ou plus avec `./gradlew test -Pendurance=200` */
        @JvmStatic
        fun seeds(): List<Int> = (1..Integer.getInteger("agribot.endurance", 10)).toList()

        const val DAYS = 6
        const val DAY_MS = 24L * 3600 * 1000

        /** Graines, puis seaux */
        val NEAR_CHESTS = listOf(Spot(210, 64, 6), Spot(198, 64, 1))

        /** Un incident toutes les minutes de travail, en moyenne */
        const val TICKS_BETWEEN_TROUBLES = 60 * TICKS_PER_SECOND

        /** Une récolte ou un semis sur dix, en moyenne */
        const val GESTURES_BETWEEN_TROUBLES = 10
    }
}
