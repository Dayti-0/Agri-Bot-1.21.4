package fr.nix.agribot.core.chat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class ChatTextTest {
    @Test
    fun `lit les formats de chat du serveur`() {
        assertEquals(ChatLine("Pseudo", "salut"), ChatText.parse("[12] 《Guilde》Pseudo★ » salut"))
        assertEquals(ChatLine("Pseudo", "salut"), ChatText.parse("[Admin] Pseudo » salut"))
        assertEquals(ChatLine("Pseudo", "a » b"), ChatText.parse("Pseudo » a » b"))
        assertEquals(ChatLine("Pseudo", "salut"), ChatText.parse("§7[3] §aPseudo §8» §fsalut"))
        assertEquals(ChatLine("Pseudo", "salut"), ChatText.parse("[12:00:00] [Render thread/INFO]: [System] [CHAT] Pseudo » salut"))
    }

    @Test
    fun `reconnait un pseudo qui commence par un chiffre`() {
        assertEquals(ChatLine("3mile", "salut"), ChatText.parse("[8] 3mile » salut"))
        assertEquals(ChatLine("Pseudo", "salut"), ChatText.parse("[8] 12 Pseudo » salut"))
    }

    @Test
    fun `lit le format de Minecraft sans plugin`() {
        assertEquals(ChatLine("Pseudo", "salut"), ChatText.parse("<Pseudo> salut"))
    }

    @Test
    fun `ignore les messages du serveur`() {
        assertNull(ChatText.parse("SurvivalWorld » Bienvenue"))
        assertNull(ChatText.parse("Votre station est vide"))
        assertNull(ChatText.parse("ab » pseudo trop court"))
        assertNull(ChatText.parse("12 » 34"))
        assertNull(ChatText.parse("UnPseudoBeaucoupTropLong » salut"))
    }

    @Test
    fun `un message tordu ne ralentit pas le jeu`() {
        assertTimeoutPreemptively(Duration.ofMillis(500)) {
            repeat(200) { ChatText.parse("a".repeat(5000)) }
            repeat(200) { ChatText.parse("★ ".repeat(2000)) }
        }
    }

    @Test
    fun `nettoie les reponses avant envoi`() {
        assertEquals("salut", ChatText.cleanReply("\"salut\""))
        assertEquals("salut", ChatText.cleanReply("Réponse : « salut »"))
        assertEquals("premiere", ChatText.cleanReply("\n  premiere\ndeuxieme"))
        assertEquals("home coffre", ChatText.cleanReply("/home coffre"))
        assertEquals("rouge", ChatText.cleanReply("§crouge\u0007"))
        assertEquals("", ChatText.cleanReply("  \n "))
        assertTrue(ChatText.cleanReply("a".repeat(200)).length <= ChatText.MAX_REPLY_LENGTH)
    }

    @Test
    fun `ne coupe pas un emoji en deux`() {
        assertEquals("a".repeat(49), ChatText.cleanReply("a".repeat(49) + "😀"))
    }
}
