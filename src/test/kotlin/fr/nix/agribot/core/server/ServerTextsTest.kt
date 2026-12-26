package fr.nix.agribot.core.server

import fr.nix.agribot.core.TextMatch
import fr.nix.agribot.core.config.ServerTexts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ServerTextsTest {
    private fun contains(text: String, phrase: String) = TextMatch.containsNormalized(TextMatch.normalize(text), TextMatch.normalize(phrase))

    @Test
    fun `compare les textes sans accents, majuscules ni forme d'apostrophe`() {
        assertTrue(contains("Vous avez été TÉLÉPORTÉ au spawn", "téléporté"))
        assertTrue(contains("déjà pleine d’eau !", "deja pleine d'eau"))
        assertTrue(contains("[Event] C'est parti", "[event]"))
        assertFalse(contains("Vous allez être téléporter", "téléporté"))
        assertFalse(contains("texte", ""))
        assertFalse(contains("texte", "  "))
    }

    @Test
    fun `compare les adresses de serveur`() {
        assertTrue(ServerAddress.same("play.test.fr", " Play.Test.FR:25565 "))
        assertTrue(ServerAddress.same("play.test.fr.", "play.test.fr"))
        assertTrue(ServerAddress.same("[::1]:25565", "::1"))
        assertFalse(ServerAddress.same("play.test.fr", "play.test.fr:25566"))
        assertFalse(ServerAddress.same("play.test.fr", "play.test.fr.pirate.com"))
        assertFalse(ServerAddress.same(null, "play.test.fr"))
        assertFalse(ServerAddress.same("", ""))
        assertEquals(ServerAddress("play.test.fr", 25566), ServerAddress.parse("play.test.fr:25566"))
    }

    @Test
    fun `comprend pourquoi le serveur a coupe`() {
        assertEquals(DisconnectCause.REFUSED, DisconnectCause.of("Connexion perdue\nVous êtes banni du serveur"))
        assertEquals(DisconnectCause.REFUSED, DisconnectCause.of("You are not white-listed on this server!"))
        assertEquals(DisconnectCause.OTHER_LOCATION, DisconnectCause.of("You logged in from another location"))
        assertEquals(DisconnectCause.OTHER_LOCATION, DisconnectCause.of("Vous vous êtes connecté depuis un autre endroit"))
        for (text in listOf("", "Le serveur redémarre", "Timed out", "Serveur plein", "Trop de connexions, bande passante"))
            assertEquals(DisconnectCause.TEMPORARY, DisconnectCause.of(text), text)
    }

    @Test
    fun `comprend les messages du serveur`() {
        val signals = ServerSignals { ServerTexts() }
        signals.onServerMessage("Votre Station de Croissance est déjà pleine d'eau !")
        assertTrue(signals.stationFull)

        signals.onServerMessage("Téléporté au home: Été 1.")
        assertTrue(signals.teleported)
        assertEquals("ete 1", signals.homeReached)
        assertFalse(signals.forcedTeleport || signals.maybeForcedTeleport)

        signals.reset()
        signals.onServerMessage("Steve vous demande une téléportation")
        assertFalse(signals.forcedTeleport || signals.maybeForcedTeleport)
        assertEquals(1, signals.recentMessages.size)
    }

    @Test
    fun `chaque texte d'event des reglages est reconnu`() {
        val texts = ServerTexts()
        for (text in texts.forcedTeleport) {
            val signals = ServerSignals { texts }
            signals.onServerMessage("★ $text !")
            assertTrue(signals.forcedTeleport, text)
        }
    }

    @Test
    fun `garde les cinq derniers messages pour expliquer une erreur`() {
        val signals = ServerSignals { ServerTexts() }
        repeat(8) { signals.onServerMessage("message $it") }
        signals.onServerMessage("  ")
        assertEquals((3..7).map { "message $it" }, signals.recentMessages)
    }
}
