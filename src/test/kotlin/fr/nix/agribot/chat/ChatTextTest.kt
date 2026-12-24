package fr.nix.agribot.chat

import fr.nix.agribot.util.TextUtils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatTextTest {
    @Test
    fun `lit les formats de chat du serveur`() {
        assertEquals(ChatContent("Pseudo", "salut"), ChatText.parse("[12] 《Guilde》Pseudo★ » salut"))
        assertEquals(ChatContent("Pseudo", "salut"), ChatText.parse("[Admin] Pseudo » salut"))
        assertEquals(ChatContent("Pseudo", "a » b"), ChatText.parse("Pseudo » a » b"))
        assertEquals(ChatContent("Pseudo", "salut"), ChatText.parse("§7[3] §aPseudo §8» §fsalut"))
        assertEquals(ChatContent("Pseudo", "salut"), ChatText.parse("[12:00:00] [Render thread/INFO]: [System] [CHAT] Pseudo » salut"))
    }

    @Test
    fun `lit le format solo`() {
        assertEquals(ChatContent("Pseudo", "salut"), ChatText.parse("<Pseudo> salut"))
    }

    @Test
    fun `ignore les messages du serveur`() {
        assertNull(ChatText.parse("SurvivalWorld » Bienvenue"))
        assertNull(ChatText.parse("Votre station est vide"))
        assertNull(ChatText.parse("ab » pseudo trop court"))
    }

    @Test
    fun `masque le mot de passe des commandes`() {
        assertEquals("login ****", ChatText.maskCommand("login secret"))
        assertEquals("LOGIN ****", ChatText.maskCommand("LOGIN secret avec espace"))
        assertEquals("register ****", ChatText.maskCommand("register secret secret"))
        assertEquals("home coffre", ChatText.maskCommand("home coffre"))
        assertEquals("eau", ChatText.maskCommand("eau"))
    }

    @Test
    fun `reconnait les messages du mod`() {
        assertTrue(ChatText.isLocalMessage("§6[AgriBot]§r Station sautee"))
        assertFalse(ChatText.isLocalMessage("Pseudo » [AgriBot] coucou"))
    }

    @Test
    fun `nettoie les reponses avant envoi`() {
        assertEquals("salut", ChatText.cleanResponse("\"salut\""))
        assertEquals("salut", ChatText.cleanResponse("Réponse : « salut »"))
        assertEquals("premiere", ChatText.cleanResponse("\n  premiere\ndeuxieme"))
        assertEquals("home coffre", ChatText.cleanResponse("/home coffre"))
        assertEquals("rouge", ChatText.cleanResponse("§crouge\u0007"))
        assertEquals("", ChatText.cleanResponse("  \n "))
        assertTrue(ChatText.cleanResponse("a".repeat(200)).length <= ChatText.MAX_RESPONSE_LENGTH)
    }

    @Test
    fun `ne coupe pas un emoji en deux`() {
        assertEquals("a".repeat(49), ChatText.cleanResponse("a".repeat(49) + "😀"))
    }

    @Test
    fun `normalise les accents et la casse`() {
        assertEquals("ame gelee", TextUtils.normalize("Âme Gelée"))
    }
}
