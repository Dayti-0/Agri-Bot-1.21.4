package fr.nix.agribot.core.chat

import fr.nix.agribot.core.config.AutoReplySettings
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.simulation.FakeClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CompletableFuture
import kotlin.random.Random

class AutoReplyTest {
    /** IA qui répond ce que le test a prévu, au moment voulu */
    private class FakeAi : ReplyAi {
        override var isConfigured = true
        var category = Category.GREETING
        var reply = "yo"
        var failure: Exception? = null
        val classified = mutableListOf<Question>()
        val written = mutableListOf<Question>()

        override fun classify(question: Question): CompletableFuture<Category> {
            classified += question
            return failure?.let { CompletableFuture.failedFuture(it) } ?: CompletableFuture.completedFuture(category)
        }

        override fun write(question: Question, category: Category): CompletableFuture<String> {
            written += question
            return CompletableFuture.completedFuture(reply)
        }
    }

    private val clock = FakeClock(Instant.parse("2026-03-10T14:00:00Z"), ZoneOffset.UTC)
    private val ai = FakeAi()
    private val sent = mutableListOf<String>()
    private val botQuestions = mutableListOf<ChatLine>()
    private val journal = Journal(clock)
    private var settings = AutoReplySettings(enabled = true, mark = false)
    private val autoReply = AutoReply({ settings }, { "Dayti" }, ai, sent::add, botQuestions::add, journal, clock, Random(1))

    private fun wait(seconds: Int) = repeat(seconds * 20) {
        clock.advance(Duration.ofMillis(50))
        autoReply.tick()
    }

    private fun arrive() {
        autoReply.onConnecting()
        autoReply.onArrived()
    }

    private fun receive(text: String, author: String = "Steve") = autoReply.onMessage(ChatLine(author, text))

    @Test
    fun `salue en retour, une seule fois`() {
        arrive()
        receive("salut")
        receive("salut")
        wait(10)
        assertEquals(listOf("yo"), sent)
    }

    @Test
    fun `annonce ses reponses automatiques`() {
        settings = settings.copy(mark = true)
        arrive()
        receive("salut")
        wait(10)
        assertEquals(listOf("[auto] yo"), sent)
        // L'IA ne voit pas la marque dans l'historique
        receive("ça va ?")
        wait(3)
        assertTrue(ai.classified.last().history.contains("[Toi] yo"))
    }

    @Test
    fun `laisse au joueur la question es-tu un bot, puis se tait`() {
        arrive()
        receive("Dayti t'es un bot ?")
        wait(10)
        assertEquals(listOf(ChatLine("Steve", "Dayti t'es un bot ?")), botQuestions)
        receive("salut Dayti")
        wait(10)
        assertEquals(emptyList<String>(), sent)
        assertTrue(ai.classified.isEmpty())
        // Les autres joueurs reçoivent toujours une réponse
        receive("salut Dayti", author = "Alex")
        wait(10)
        assertEquals(listOf("yo"), sent)
    }

    @Test
    fun `l'IA aussi peut reconnaitre une question sur le bot`() {
        ai.category = Category.BOT_QUESTION
        arrive()
        receive("Dayti tu réponds tout seul là ?")
        wait(10)
        assertEquals(1, botQuestions.size)
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `un message general qui parle de bot n'alerte pas le joueur`() {
        ai.category = Category.IGNORE
        arrive()
        receive("le bot du shop est cassé")
        wait(10)
        assertEquals(emptyList<ChatLine>(), botQuestions)
    }

    @Test
    fun `regroupe les messages envoyes coup sur coup`() {
        arrive()
        receive("salut")
        receive("ça va")
        wait(10)
        assertEquals(listOf("salut | ça va"), ai.classified.map { it.text })
        assertEquals(1, sent.size)
    }

    @Test
    fun `une question n'a de reponse que si elle nomme le joueur ou suit une conversation`() {
        ai.category = Category.QUESTION_HELP
        arrive()
        receive("tu peux m'aider ?")
        wait(10)
        assertEquals(0, sent.size)
        receive("dayti tu peux m'aider ?")
        wait(10)
        assertEquals(1, sent.size)
        receive("allez stp")
        wait(10)
        assertEquals(2, sent.size)
        assertTrue(ai.classified.last().isConversation)
        wait(40)
        receive("toujours pas ?")
        wait(10)
        assertEquals(2, sent.size)
    }

    @Test
    fun `se tait apres la fenetre d'ecoute`() {
        arrive()
        assertEquals(120, autoReply.secondsLeft)
        wait(121)
        receive("salut")
        wait(10)
        assertEquals(emptyList<String>(), sent)
        assertEquals(0, autoReply.secondsLeft)
    }

    @Test
    fun `traite a l'arrivee les messages recus pendant la connexion`() {
        autoReply.onConnecting()
        receive("trop vieux")
        wait(35)
        receive("salut")
        wait(5)
        assertEquals(0, ai.classified.size)
        autoReply.onArrived()
        wait(10)
        assertEquals(listOf("salut"), ai.classified.map { it.text })
    }

    @Test
    fun `ne repond ni a lui-meme ni quand il est desactive`() {
        arrive()
        receive("salut", author = "Dayti")
        settings = settings.copy(enabled = false)
        receive("salut")
        wait(10)
        assertEquals(emptyList<String>(), sent)
        assertTrue(ai.classified.isEmpty())
    }

    @Test
    fun `oublie tout en quittant le serveur`() {
        arrive()
        receive("re")
        autoReply.reset()
        wait(10)
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `reponses qui n'ont pas besoin de l'IA`() {
        ai.isConfigured = false
        arrive()
        receive("Re !")
        receive("damn", author = "Neige_42")
        receive("damn", author = "Steve")
        wait(10)
        assertEquals(listOf("damn neige", "re"), sent.sorted())
    }

    @Test
    fun `une panne de l'IA est signalee sans bloquer la suite`() {
        ai.failure = AiException(fr.nix.agribot.core.msg("agribot.error.ai_quota"))
        arrive()
        receive("salut")
        wait(5)
        assertEquals("agribot.log.ai_error", journal.entries.last().text.key)
        ai.failure = null
        receive("yo")
        wait(10)
        assertEquals(1, sent.size)
    }

    @Test
    fun `ne transforme jamais une reponse de l'IA en commande`() {
        ai.reply = "/pay Steve 1000"
        arrive()
        receive("salut")
        wait(10)
        assertEquals(listOf("pay Steve 1000"), sent)
    }

    @Test
    fun `l'essai montre la decision sans rien envoyer`() {
        val replied = autoReply.preview("Steve", "salut").join()
        assertEquals("yo", replied.reply)
        assertEquals(Category.GREETING, replied.category)

        ai.category = Category.ACKNOWLEDGMENT
        assertNull(autoReply.preview("Steve", "ok").join().reply)
        assertEquals("agribot.preview.bot_question", autoReply.preview("Steve", "t'es un bot").join().explanation.key)
        assertEquals("re", autoReply.preview("Steve", "re").join().reply)

        ai.failure = AiException(fr.nix.agribot.core.msg("agribot.error.ai_key"))
        assertEquals("agribot.error.ai_key", autoReply.preview("Steve", "salut").join().explanation.key)
        ai.isConfigured = false
        assertEquals("agribot.preview.no_key", autoReply.preview("Steve", "salut").join().explanation.key)
        wait(10)
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `limite les appels payants quand le chat est inonde`() {
        ai.category = Category.IGNORE
        arrive()
        repeat(60) { receive("spam $it", author = "Robot$it") }
        wait(5)
        assertEquals(30, ai.classified.size)
    }
}
