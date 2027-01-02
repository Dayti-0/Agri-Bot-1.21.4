package fr.nix.agribot.core.bot

import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Item
import fr.nix.agribot.core.game.Items
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalTime

/** Ce qui peut mal tourner sur le serveur, et comment le bot s'en sort. */
class FarmBotIncidentsTest {
    private fun farm(stations: Int = 4, start: String = "2026-03-10T14:00", seeds: Int = 64): Farm {
        val farm = Farm(start)
        repeat(stations) { farm.server.addStation("st$it") }
        if (seeds > 0) farm.server.give(0, Farm.seeds(seeds))
        farm.server.give(1, FakeServer.buckets(16))
        farm.configure()
        return farm
    }

    private fun Farm.startAndReach(visits: Int) {
        assertTrue(bot.start())
        runUntil("$visits visites") { server.visits.size == visits }
    }

    private fun Farm.finishTour() = runUntil("fin du tour", maxMinutes = 300) { bot.plan?.reason in setOf(WaitReason.GROWTH, WaitReason.WATER) }

    private fun Farm.waitMinutes(): Long = (bot.plan!!.at - clock.millis()) / 60_000

    /** Une ferme semée par le bot, au moment où il revient la récolter */
    private fun farmToHarvest(): Farm {
        val farm = farm()
        farm.bot.start()
        farm.finishTour()
        farm.skipToDeparture()
        farm.runUntil("départ") { farm.bot.isActing }
        return farm
    }

    @Test
    fun `une recolte et un semis caches par une coupure comptent une seule fois`() {
        val farm = farmToHarvest()
        var harvests = 0
        var sowings = 0
        farm.server.afterHarvest = { if (++harvests == 2) farm.server.kick("Timed out") }
        farm.server.afterSowing = { if (++sowings == 3) farm.server.kick("Timed out") }
        farm.finishTour()
        assertEquals(3, farm.server.connections - 1, farm.report())
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.harvests }, farm.report())
        assertEquals(List(4) { 2 }, farm.server.stations.map { it.plantings }, farm.report())

        val stats = farm.core.stats.stats
        assertEquals(4 to 8, stats.total.harvested to stats.total.planted, farm.report())
        assertEquals(4 to 4, stats.recent.last().let { it.harvested to it.planted }, farm.report())
        assertTrue(farm.core.settings.activeStations.all { farm.core.ledger.station(it).isPlanted }) { farm.report() }
    }

    @Test
    fun `un semis cache par une coupure est compte meme si la station ne repond plus jusqu'a la recolte`() {
        val farm = farm(stations = 1)
        farm.server.afterSowing = {
            farm.server.afterSowing = {}
            farm.server.closedPlaces += "st0"
            farm.server.kick("Timed out")
        }
        farm.bot.start()
        farm.runUntil("station sautée", maxMinutes = 60) { "agribot.log.session_done" in farm.journalKeys() }
        assertEquals(1 to 0, farm.server.stations[0].plantings to farm.core.stats.stats.total.planted, farm.report())
        farm.server.closedPlaces.clear()
        farm.server.places.getValue("st0").station!!.let { station -> repeat(8) { station.pour() } }
        farm.runUntil("récolte", maxMinutes = 600) { farm.core.stats.stats.total.harvested == 1 && farm.bot.plan != null }
        assertEquals(2 to 2, farm.server.stations[0].plantings to farm.core.stats.stats.total.planted, farm.report())
    }

    @Test
    fun `un menu ferme par le serveur pendant la recolte ne fait pas revenir a la station`() {
        val farm = farmToHarvest()
        farm.server.afterHarvest = { farm.server.forceCloseMenu() }
        farm.finishTour()
        assertEquals(8, farm.server.visits.size, farm.report())
        assertEquals(4, farm.core.stats.stats.total.harvested, farm.report())
        assertTrue("agribot.log.station_failed" !in farm.journalKeys()) { farm.report() }
    }

    @Test
    fun `une recolte refusee fait sauter la station, sans revenir en boucle`() {
        val farm = farmToHarvest()
        farm.server.refusesHarvest = true
        farm.finishTour()
        assertEquals(4, farm.core.stats.stats.recent.last().skipped, farm.report())
        assertEquals(0, farm.core.stats.stats.total.harvested)
        assertTrue(farm.waitMinutes() > 200) { farm.report() }
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 40, 80, 120, 160, 200, 240, 300, 400])
    fun `reprend a la meme station apres une deconnexion, sans revisiter les autres`(ticks: Int) {
        val farm = farm()
        farm.startAndReach(visits = 2)
        farm.tick(ticks)
        farm.server.kick("Timed out")
        farm.tick(2)
        assertEquals(WaitReason.DISCONNECTED, farm.bot.plan?.reason, farm.report())
        assertEquals(1, farm.waitMinutes())
        assertTrue(farm.server.keysHeld.isEmpty())

        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
        assertTrue(farm.server.stations.all { it.isFull })
        assertTrue(farm.server.visits.count { it == "st0" } == 1)
        assertEquals(2, farm.server.connections)
    }

    @Test
    fun `se met a l'abri pendant un event puis termine le tour`() {
        val farm = farm()
        farm.startAndReach(visits = 2)
        farm.tick(60)
        farm.server.startEvent("Vous avez été téléporté à l'event !")
        farm.tick(10)
        assertEquals(WaitReason.EVENT, farm.bot.plan?.reason, farm.report())
        assertEquals(119, farm.waitMinutes())
        assertNull(farm.server.serverAddress)

        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `une annonce vague n'est un event que si le joueur est deplace`() {
        val farm = farm()
        farm.startAndReach(visits = 2)
        farm.tick(60)
        farm.server.message("Téléportation des joueurs vers l'arène dans 5 minutes")
        farm.tick(20)
        assertEquals(Phase.WORKING, farm.bot.phase, farm.report())
        farm.server.startEvent(announcement = null)
        farm.tick(10)
        assertEquals(WaitReason.EVENT, farm.bot.plan?.reason, farm.report())
    }

    @Test
    fun `une demande de teleportation d'un joueur n'est pas un event`() {
        val farm = farm()
        farm.startAndReach(visits = 1)
        farm.server.message("Steve souhaite se téléporter à vous. /tpaccept pour accepter")
        farm.finishTour()
        assertEquals(1, farm.server.connections)
    }

    @Test
    fun `retourne en jeu quand le serveur renvoie au hub, a n'importe quel moment`() {
        for (ticks in 0..500 step 10) {
            val farm = farm(stations = 3)
            farm.startAndReach(visits = 1)
            farm.tick(ticks)
            farm.server.sendToHub()
            // L'inventaire du hub n'est pas celui de la ferme : ni les graines ni les seaux n'y manquent
            farm.finishTour()
            val story = "après $ticks ticks\n${farm.report()}"
            assertEquals(1, farm.server.connections, story)
            assertEquals(List(3) { 1 }, farm.server.stations.map { it.plantings }, story)
            assertTrue(farm.server.stations.all { it.isFull }) { story }
            assertEquals(3, farm.core.stats.stats.total.planted, story)
        }
    }

    @Test
    fun `espace ses retours quand le serveur de jeu renvoie sans cesse au hub`() {
        for (stay in listOf(100, 200)) {
            val farm = farm()
            farm.bot.start()
            var returns = 0
            farm.forAnHour(afterTicksAtFarm = stay) {
                farm.server.sendToHub()
                returns++
            }
            assertTrue(returns in 5..15) { "$returns retours en une heure\n${farm.report()}" }
            farm.finishTour()
            assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
        }
    }

    @Test
    fun `espace ses retours et previent le joueur quand le serveur l'expulse sans cesse`() {
        val farm = farm()
        farm.bot.start()
        // Le bot vient de se mettre au travail
        farm.forAnHour(afterTicksAtFarm = 200) { farm.server.kick("Kicked for flying") }
        // 2, 4, 8 puis 10 min entre deux essais
        assertTrue(farm.server.connections in 7..8) { "${farm.server.connections} connexions en une heure\n${farm.report()}" }
        assertEquals(1, farm.notices.count { it.second.key == "agribot.notice.error" })
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    private fun Farm.forAnHour(afterTicksAtFarm: Int, trouble: () -> Unit) {
        var stay = 0
        repeat(20 * 60 * 60) {
            stay = if (server.isAtFarm) stay + 1 else 0
            if (stay == afterTicksAtFarm) trouble()
            tick()
        }
    }

    @Test
    fun `suit un home place sur un autre serveur du reseau`() {
        for (ticks in listOf(0, 10, 20, 40, 50, 60, 80)) {
            val farm = farm()
            farm.server.remotePlaces += farm.server.places.keys.associateWith { ticks }
            farm.bot.start()
            farm.finishTour()
            assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, "$ticks ticks\n${farm.report()}")
            assertTrue(farm.core.journal.entries.none { it.text.key == "agribot.log.sent_away" }) { "$ticks ticks\n${farm.report()}" }
        }
    }

    @Test
    fun `passe par un serveur d'identification, meme lent a envoyer le joueur au hub`() {
        for (ticks in listOf(0, 20, 38, 60, 100, 200)) {
            val farm = farm()
            farm.server.loginServer = ticks
            farm.bot.start()
            farm.finishTour()
            assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, "$ticks ticks\n${farm.report()}")
            assertEquals(1, farm.server.connections)
        }
    }

    @Test
    fun `une station recoltee qui refuse la graine est retentee, sans inventer de recolte`() {
        val farm = farmToHarvest()
        farm.server.afterHarvest = { if (farm.server.placeName == "st1") farm.server.closedPlaces += "st1" }
        farm.finishTour()
        assertEquals(listOf(2, 1, 2, 2), farm.server.stations.map { it.plantings }, farm.report())
        assertEquals(1, farm.core.stats.stats.recent.last().skipped)

        farm.server.closedPlaces.clear()
        farm.server.afterHarvest = {}
        farm.nextSession()
        assertEquals(listOf(3, 2, 3, 3), farm.server.stations.map { it.plantings }, farm.report())
        assertEquals(farm.server.stations.sumOf { it.harvests }, farm.core.stats.stats.total.harvested, farm.report())
    }

    @Test
    fun `n'insiste pas quand une plante pousse plus lentement que prevu`() {
        val farm = farm()
        farm.server.boost = 0f
        // Le menu de certaines stations ne montre rien pendant la pousse
        farm.server.growingShowsNothing = true
        farm.bot.start()
        farm.finishTour()
        val firstTour = farm.server.connections
        farm.runUntil("récolte", maxMinutes = 900) { farm.server.stations.all { it.harvests == 1 } }
        assertTrue(farm.server.connections - firstTour <= 8) { "${farm.server.connections - firstTour} connexions pour une récolte\n${farm.report()}" }
    }

    @Test
    fun `une station bloquee est retentee, puis sautee`() {
        val farm = farm()
        farm.server.closedPlaces += "st1"
        farm.bot.start()
        farm.finishTour()
        assertEquals(listOf(1, 0, 1, 1), farm.server.stations.map { it.plantings }, farm.report())
        // Un essai, un deuxième sur place, un troisième après reconnexion
        assertEquals(3, farm.server.visits.count { it == "st1" })
        assertEquals(2, farm.server.connections)
        assertTrue(farm.notices.any { it.second.key == "agribot.notice.station_skipped" })
        // Elle ne fait pas revenir le bot plus tôt
        assertTrue(farm.waitMinutes() > 200) { farm.report() }
    }

    @Test
    fun `attend de plus en plus longtemps quand plus rien ne repond`() {
        val farm = farm(stations = 6)
        farm.server.closedPlaces += farm.server.places.keys
        farm.bot.start()
        val waits = mutableListOf<Long>()
        repeat(6) {
            farm.runUntil("erreur", maxMinutes = 30) { farm.bot.plan?.reason == WaitReason.ERROR }
            waits += (farm.bot.plan!!.at - farm.clock.millis()) / 1000
            farm.skipToDeparture()
            farm.runUntil("nouvel essai", maxMinutes = 30) { farm.bot.isActing }
        }
        assertEquals(listOf(30L, 60L, 120L, 240L, 480L, 600L), waits, farm.report())
        assertTrue(farm.notices.any { it.second.key == "agribot.notice.error" })
    }

    @Test
    fun `s'arrete si le compte est refuse, sans se reconnecter en boucle`() {
        val farm = farm()
        farm.server.refusesConnection = "Vous êtes banni de ce serveur"
        farm.bot.start()
        farm.tick(20 * 60 * 10)
        assertEquals(1, farm.server.connections)
        assertEquals(Phase.STOPPED, farm.bot.phase)
        assertEquals("agribot.error.refused", farm.bot.stopReason?.key)
    }

    @Test
    fun `ne deconnecte pas le joueur connecte ailleurs`() {
        val farm = farm()
        farm.startAndReach(visits = 1)
        farm.server.kick("You logged in from another location")
        farm.tick(20 * 60 * 30)
        assertEquals(Phase.PAUSED, farm.bot.phase)
        assertEquals(1, farm.server.connections)
        assertEquals("agribot.attention.other_location", farm.bot.attention?.key)

        farm.bot.resume()
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `espace ses tentatives quand le serveur est injoignable`() {
        val farm = farm()
        farm.server.refusesConnection = "Connection refused: no further information"
        farm.bot.start()
        farm.tick(20 * 60 * 60)
        // 5, 5, 10, 20, 40, 80, 160 puis 300 s entre deux essais
        assertTrue(farm.server.connections in 15..18) { "${farm.server.connections} connexions en une heure" }
        farm.server.refusesConnection = null
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `laisse le joueur resoudre le captcha`() {
        val farm = farm()
        farm.server.captcha = true
        farm.bot.start()
        farm.tick(20 * 30)
        assertEquals("agribot.attention.captcha", farm.bot.attention?.key, farm.report())
        assertEquals(1, farm.server.connections)
        assertTrue(farm.notices.any { it.second.key == "agribot.notice.captcha" })

        farm.server.solveCaptcha()
        farm.finishTour()
        assertNull(farm.bot.attention)
        assertEquals(1, farm.server.connections)
    }

    @Test
    fun `une carte gardee par le joueur n'est pas un captcha`() {
        val farm = farm()
        farm.server.give(20, Item(Items.FILLED_MAP, 1, 64))
        farm.server.joinByHand("play.test.fr")
        farm.bot.start()
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
        assertTrue(farm.notices.none { it.second.key == "agribot.notice.captcha" })
    }

    @Test
    fun `attend le joueur si le captcha l'a fait expulser`() {
        val farm = farm()
        farm.server.captcha = true
        farm.bot.start()
        farm.tick(20 * 30)
        farm.server.kick("Captcha non résolu")
        farm.tick(20 * 60 * 20)
        assertEquals(Phase.PAUSED, farm.bot.phase)
        assertEquals(1, farm.server.connections)
    }

    @Test
    fun `n'envoie jamais le mot de passe a un autre serveur`() {
        val farm = farm()
        farm.server.joinByHand("autre.serveur.fr")
        farm.bot.start()
        farm.bot.leaveNow()
        farm.tick(40)
        assertTrue(farm.server.commands.none { it.startsWith("login") })
        farm.finishTour()
        assertEquals("play.test.fr", farm.core.settings.server.address)
    }

    @Test
    fun `ne sort pas le joueur d'un autre monde quand l'heure arrive`() {
        val farm = farm()
        farm.bot.start()
        farm.finishTour()
        farm.skipToDeparture()
        farm.server.joinByHand("autre.serveur.fr")
        farm.tick(20 * 60 * 5)
        assertEquals("autre.serveur.fr", farm.server.serverAddress)
        assertEquals("agribot.attention.elsewhere", farm.bot.attention?.key)

        farm.server.disconnect()
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.harvests }, farm.report())
    }

    @Test
    fun `une pause tient encore quand le joueur quitte l'autre monde`() {
        val farm = farm()
        farm.bot.start()
        farm.finishTour()
        farm.skipToDeparture()
        farm.server.joinByHand("autre.serveur.fr")
        farm.runUntil("départ retenu", maxMinutes = 1) { farm.bot.attention != null }
        farm.bot.pause()
        farm.server.disconnect()
        val connections = farm.server.connections
        farm.tick(20 * 60)
        assertEquals(Phase.PAUSED, farm.bot.phase)
        assertEquals(connections, farm.server.connections)

        farm.bot.resume()
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.harvests }, farm.report())
    }

    @Test
    fun `previent avant de prendre la main sur un joueur deja en jeu`() {
        val farm = farm()
        farm.bot.start()
        farm.finishTour()
        farm.skipToDeparture()
        farm.server.joinByHand("play.test.fr")
        farm.tick(20 * 5)
        assertFalse(farm.bot.isActing)
        assertTrue(farm.notices.any { it.second.key == "agribot.notice.takeover" })
        farm.runUntil("départ", maxMinutes = 1) { farm.bot.isActing }
    }

    @Test
    fun `n'attend pas la fin de l'annonce si le joueur est d'accord`() {
        val farm = farm()
        farm.bot.start()
        farm.finishTour()
        farm.skipToDeparture()
        farm.server.joinByHand("play.test.fr")
        farm.runUntil("annonce", maxMinutes = 1) { farm.notices.any { it.second.key == "agribot.notice.takeover" } }
        farm.bot.leaveNow()
        farm.tick(2)
        assertTrue(farm.bot.isActing)
    }

    @Test
    fun `pause puis reprise sans quitter le serveur`() {
        val farm = farm()
        farm.startAndReach(visits = 2)
        farm.tick(70)
        farm.bot.pause()
        farm.tick(2)
        assertEquals(Phase.PAUSED, farm.bot.phase)
        assertTrue(farm.server.keysHeld.isEmpty())
        assertNull(farm.server.menu)
        val commands = farm.server.commands.size
        farm.tick(20 * 60)
        assertEquals(commands, farm.server.commands.size)
        assertEquals("play.test.fr", farm.server.serverAddress)

        farm.bot.resume()
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
        assertEquals(1, farm.server.connections)
    }

    @ParameterizedTest
    @ValueSource(ints = [1, 60, 150, 250, 400, 500, 550, 600, 650, 700, 800])
    fun `s'arrete proprement a n'importe quel moment`(ticks: Int) {
        val farm = farm()
        farm.bot.start()
        farm.tick(ticks)
        farm.bot.stop()
        farm.tick(5)
        val commands = farm.server.commands.size
        farm.tick(20 * 60)
        assertEquals(Phase.STOPPED, farm.bot.phase)
        assertTrue(farm.server.keysHeld.isEmpty())
        assertNull(farm.server.menu)
        assertNull(farm.server.heldOnCursor)
        assertEquals(commands, farm.server.commands.size)
        assertFalse(farm.core.ledger.memory.running)

        // Et il peut repartir : seules les stations qui en ont besoin sont visitées
        assertTrue(farm.bot.start())
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `une session coupee par la fermeture du jeu reprend la ou elle en etait`() {
        val farm = farm()
        farm.startAndReach(visits = 3)
        farm.restartGame()
        assertTrue(farm.core.ledger.wasInterrupted)
        assertTrue(farm.bot.start())
        farm.finishTour()
        assertEquals(1, farm.server.visits.count { it == "st0" })
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `n'agit pas pendant que le joueur ecrit dans le chat`() {
        val farm = farm()
        farm.startAndReach(visits = 2)
        farm.server.isPlayerBusy = true
        farm.tick(20 * 30)
        assertNull(farm.server.menu)
        assertEquals(2, farm.server.visits.size)
        farm.server.isPlayerBusy = false
        farm.finishTour()
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings }, farm.report())
    }

    @Test
    fun `evite le redemarrage quotidien`() {
        val farm = farm(start = "2026-03-10T05:45")
        farm.bot.start()
        farm.tick(5)
        assertEquals(WaitReason.RESTART, farm.bot.plan?.reason)
        assertEquals(LocalTime.of(6, 40, 1), java.time.Instant.ofEpochMilli(farm.bot.plan!!.at).atZone(farm.zone).toLocalTime())
        assertEquals(0, farm.server.connections)
        farm.finishTour()
        assertEquals(1, farm.server.connections)
    }

    @Test
    fun `revient plus tard quand les plantes suivantes ne sont pas pretes`() {
        val farm = Farm()
        val brocoli = fr.nix.agribot.core.plant.Plants.default
        repeat(2) { farm.server.addStation("pret$it", planted = brocoli) }
        farm.clock.advance(java.time.Duration.ofMinutes(40))
        repeat(5) { farm.server.addStation("tard$it", planted = brocoli) }
        // Une récolte demande 334 minutes : les premières sont prêtes, les autres le seront dans 24 minutes
        farm.clock.advance(java.time.Duration.ofMinutes(310))
        farm.server.give(0, Farm.seeds())
        farm.server.give(1, FakeServer.buckets(16))
        farm.configure()

        farm.bot.start()
        farm.runUntil("retour anticipé", maxMinutes = 30) { farm.bot.plan != null }
        assertEquals(WaitReason.NOT_READY, farm.bot.plan!!.reason, farm.report())
        // Trois stations pas prêtes suffisent pour comprendre : les deux dernières ne sont pas visitées
        assertEquals(5, farm.server.visits.size)
        assertEquals(30, farm.waitMinutes())

        farm.finishTour()
        assertEquals(List(7) { 1 }, farm.server.stations.map { it.harvests }, farm.report())
    }

    @Test
    fun `sans graine ni coffre, s'arrete en expliquant pourquoi`() {
        val farm = farm(seeds = 0)
        farm.bot.start()
        farm.runUntil("arrêt") { !farm.bot.isRunning }
        assertEquals("agribot.error.no_seeds", farm.bot.stopReason?.key)
        assertNull(farm.server.serverAddress)
    }

    @Test
    fun `refuse de demarrer sans station`() {
        val farm = Farm()
        farm.configure()
        assertFalse(farm.bot.start())
        assertEquals("agribot.problem.no_station", farm.bot.obstacle?.key)
    }

    @Test
    fun `mot de passe refuse, home inconnu, le journal garde la reponse du serveur`() {
        val farm = farm()
        farm.configure { it.copy(stations = it.stations + fr.nix.agribot.core.config.Station("inconnue")) }
        farm.bot.start()
        farm.finishTour()
        val failure = farm.journal.entries.first { it.text.key == "agribot.log.station_failed" && it.text.args[0] == "inconnue" }
        assertTrue("n'existe pas" in failure.text.toString()) { failure.text.toString() }
        assertEquals(List(4) { 1 }, farm.server.stations.map { it.plantings })
    }
}
