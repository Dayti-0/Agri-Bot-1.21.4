package fr.nix.agribot.core.chat

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CompletionException

/** L'IA face à un faux serveur HTTP local : aucun appel à la vraie API. */
class MistralAiTest {
    private lateinit var server: HttpServer
    private var status = 200
    private var body = answer("GREETING - salutation")
    private var key = "clé-test"
    private var received: JsonObject? = null
    private var authorization: String? = null

    private val ai by lazy { MistralAi({ key }, URI("http://127.0.0.1:${server.address.port}/v1/chat/completions")) }
    private val question = Question(author = "Steve", text = "salut \"Dayti\"", player = "Dayti")

    @BeforeEach
    fun start() {
        key = "cle-test"
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            authorization = exchange.requestHeaders.getFirst("Authorization")
            received = JsonParser.parseString(exchange.requestBody.readAllBytes().decodeToString()).asJsonObject
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @AfterEach
    fun stop() = server.stop(0)

    private fun answer(content: String) = JsonObject().apply {
        add("choices", com.google.gson.JsonArray().apply {
            add(JsonObject().apply { add("message", JsonObject().apply { addProperty("content", content) }) })
        })
    }.toString()

    private fun failure(): String {
        val error = assertThrows(CompletionException::class.java) { ai.classify(question).join() }
        return (error.cause as AiException).text.key
    }

    @Test
    fun `classe un message`() {
        assertEquals(Category.GREETING, ai.classify(question).join())
        assertEquals("Bearer cle-test", authorization)
        assertEquals("mistral-small-latest", received!!.get("model").asString)
        val messages = received!!.getAsJsonArray("messages").map { it.asJsonObject.get("content").asString }
        assertTrue("salut \"Dayti\"" in messages[1])
        assertTrue("CONVERSATION ACTIVE avec" !in messages[0])
    }

    @Test
    fun `donne le contexte de la conversation`() {
        ai.classify(question.copy(isConversation = true, history = listOf("[Toi] yo"))).join()
        val instructions = received!!.getAsJsonArray("messages")[0].asJsonObject.get("content").asString
        assertTrue("CONVERSATION ACTIVE avec Steve" in instructions)
        assertTrue("[Toi] yo" in instructions)
    }

    @Test
    fun `ecrit une reponse, ou se tait si l'IA refuse`() {
        body = answer(" yo ")
        assertEquals("yo", ai.write(question.copy(recentReplies = listOf("salut")), Category.GREETING).join())
        assertTrue("salut" in received!!.getAsJsonArray("messages")[0].asJsonObject.get("content").asString)
        body = answer("IGNORE")
        assertEquals("", ai.write(question, Category.GREETING).join())
    }

    @Test
    fun `explique les erreurs`() {
        status = 401
        assertEquals("agribot.error.ai_key", failure())
        status = 429
        assertEquals("agribot.error.ai_quota", failure())
        status = 500
        assertEquals("agribot.error.ai_status", failure())
        status = 200
        body = "{}"
        assertEquals("agribot.error.ai_answer", failure())
        body = "pas du JSON"
        assertEquals("agribot.error.ai_answer", failure())
    }

    @Test
    fun `sans cle, n'appelle pas l'API`() {
        key = ""
        assertFalse(ai.isConfigured)
        assertEquals("agribot.problem.no_api_key", failure())
        assertEquals(null, received)
    }

    @Test
    fun `lit la categorie, et se tait dans le doute`() {
        assertEquals(Category.GREETING_WITH_STATE, MistralAi.readCategory("GREETING_WITH_STATE - ça va"))
        assertEquals(Category.GREETING, MistralAi.readCategory(" greeting\n"))
        assertEquals(Category.IGNORE, MistralAi.readCategory("Je pense que c'est GREETING"))
        assertEquals(Category.IGNORE, MistralAi.readCategory(""))
    }

    @Test
    fun `chaque categorie a sa consigne`() {
        for (category in Category.entries) assertTrue(ReplyPrompts.reply(question, category).length > 200)
        for (category in Category.entries) assertTrue(category.name in ReplyPrompts.classification(question)) { category.name }
    }
}
