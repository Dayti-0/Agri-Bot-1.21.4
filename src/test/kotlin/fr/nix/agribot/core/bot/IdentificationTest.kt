package fr.nix.agribot.core.bot

import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.simulation.FakeServer
import fr.nix.agribot.core.simulation.Farm
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

/** Le mot de passe part quand le serveur attend que le joueur s'identifie, et à aucun autre moment. */
class IdentificationTest {
    /** Où le joueur doit s'identifier */
    enum class Network { LOGIN_SERVER, HUB, SINGLE_SERVER }

    private val farm = Farm()
    private val server get() = farm.server
    private val bot get() = farm.bot

    init {
        repeat(3) { server.addStation("st$it") }
        server.give(0, Farm.seeds())
        server.give(1, FakeServer.buckets(16))
        farm.configure()
    }

    private fun build(network: Network) {
        server.loginServer = if (network == Network.LOGIN_SERVER) 40 else null
        server.hasHub = network != Network.SINGLE_SERVER
    }

    private fun finishTour() = farm.runUntil("fin du tour", maxMinutes = 300) { bot.plan?.reason in setOf(WaitReason.GROWTH, WaitReason.WATER) }

    /**
     * Le bot finit son tour et n'a envoyé le mot de passe que s'il le fallait.
     * @param logins Mots de passe reçus par le serveur, ceux du joueur compris
     * @param connections Connexions, celle du joueur comprise
     */
    private fun checkTour(logins: Int, connections: Int) {
        finishTour()
        assertEquals(List(3) { 1 }, server.stations.map { it.plantings }, farm.report())
        checkLogins(logins, connections)
    }

    private fun checkLogins(logins: Int, connections: Int) {
        assertEquals(0, server.uselessLogins, farm.report())
        assertEquals(logins to connections, server.commands.count { it.startsWith("login") } to server.connections, farm.report())
    }

    private fun startAndReach(visits: Int) {
        assertTrue(bot.start())
        farm.runUntil("$visits visites") { server.visits.size == visits }
    }

    /** Le joueur se connecte lui-même et reste devant la demande du serveur */
    private fun connectByHand() {
        server.connect(server.address)
        farm.runUntil("connexion", maxMinutes = 1) { server.link == Link.ONLINE }
    }

    @Test
    fun `demarre en jeu sans renvoyer le mot de passe`() {
        server.joinByHand(server.address)
        bot.start()
        checkTour(logins = 0, connections = 0)
    }

    @Test
    fun `prend la main sur un joueur en jeu sans renvoyer le mot de passe`() {
        bot.start()
        finishTour()
        farm.skipToDeparture()
        server.joinByHand(server.address)
        farm.runUntil("départ", maxMinutes = 1) { bot.isActing }
        finishTour()
        assertEquals(List(3) { 1 }, server.stations.map { it.harvests }, farm.report())
        checkLogins(logins = 1, connections = 1)
    }

    @ParameterizedTest
    @EnumSource
    fun `arrete puis redemarre, n'envoie le mot de passe qu'une fois`(network: Network) {
        build(network)
        startAndReach(visits = 1)
        farm.tick(100)
        bot.stop()
        farm.tick(100)
        bot.start()
        checkTour(logins = 1, connections = 1)
    }

    @Test
    fun `renvoye au hub, retourne en jeu sans renvoyer le mot de passe`() {
        startAndReach(visits = 1)
        server.sendToHub()
        checkTour(logins = 1, connections = 1)
    }

    @ParameterizedTest
    @ValueSource(ints = [0, 20, 38, 60, 100, 200])
    fun `attend que le reseau l'envoie au hub, meme lentement`(ticks: Int) {
        server.loginServer = ticks
        bot.start()
        checkTour(logins = 1, connections = 1)
        assertTrue("agribot.log.sent_away" !in farm.journalKeys()) { farm.report() }
    }

    @ParameterizedTest
    @CsvSource("LOGIN_SERVER, true", "LOGIN_SERVER, false", "HUB, true", "HUB, false", "SINGLE_SERVER, true", "SINGLE_SERVER, false")
    fun `identifie le joueur qui ne l'a pas fait avant de demarrer`(network: Network, isAskedInChat: Boolean) {
        build(network)
        server.asksLogin = isAskedInChat
        connectByHand()
        farm.tick(10)
        bot.start()
        checkTour(logins = 1, connections = 1)
    }

    @ParameterizedTest
    @EnumSource
    fun `le joueur a tape lui-meme son mot de passe`(network: Network) {
        build(network)
        connectByHand()
        farm.tick(60)
        server.command("login ${server.password}")
        farm.tick(10)
        bot.start()
        checkTour(logins = 1, connections = 1)
    }

    @ParameterizedTest
    @EnumSource
    fun `le joueur s'est trompe de mot de passe`(network: Network) {
        build(network)
        connectByHand()
        farm.tick(60)
        server.command("login oups")
        farm.tick(200)
        bot.start()
        checkTour(logins = 2, connections = 1)
    }

    @Test
    fun `s'identifie a nouveau si le hub ne reconnait plus le joueur`() {
        startAndReach(visits = 1)
        server.sendToHub(remembers = false)
        checkTour(logins = 2, connections = 1)
    }

    @Test
    fun `s'identifie a nouveau s'il est renvoye au serveur d'identification`() {
        build(Network.LOGIN_SERVER)
        startAndReach(visits = 1)
        farm.runUntil("arrosage") { bot.task?.key == "agribot.task.water" }
        server.sendToLoginServer()
        checkTour(logins = 2, connections = 1)
    }

    @Test
    fun `une demande oubliee par le serveur ne compte plus`() {
        server.joinByHand(server.address)
        // Le serveur reconnaît le joueur juste après avoir commencé à lui demander son mot de passe
        server.message(FakeServer.LOGIN_REQUEST)
        farm.tick(20 * 30)
        bot.start()
        checkTour(logins = 0, connections = 0)
    }

    @Test
    fun `un joueur qui parle de login ne fait pas partir le mot de passe`() {
        server.joinByHand(server.address)
        server.listedPlayers += "Steve"
        server.message("Steve » tape /login puis ton mot de passe")
        farm.tick(10)
        bot.start()
        checkTour(logins = 0, connections = 0)
    }

    @Test
    fun `sans l'option, n'envoie jamais de mot de passe`() {
        farm.configure { it.copy(server = it.server.copy(useLogin = false)) }
        connectByHand()
        farm.tick(60)
        bot.start()
        farm.tick(20 * 30)
        checkLogins(logins = 0, connections = 1)
    }
}
