package fr.nix.agribot.core.chat

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import fr.nix.agribot.core.msg
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture

/** L'API Mistral. Les messages du chat à analyser lui sont envoyés. */
class MistralAi(
    private val apiKey: () -> String,
    private val endpoint: URI = URI("https://api.mistral.ai/v1/chat/completions"),
) : ReplyAi {
    // Créé au premier message : il démarre ses propres threads
    private val http by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build() }

    override val isConfigured: Boolean get() = apiKey().isNotBlank()

    override fun classify(question: Question): CompletableFuture<Category> =
        ask(ReplyPrompts.classification(question), ReplyPrompts.classificationRequest(question)).thenApply(::readCategory)

    override fun write(question: Question, category: Category): CompletableFuture<String> =
        ask(ReplyPrompts.reply(question, category), ReplyPrompts.replyRequest(question))
            .thenApply { if (it.uppercase().startsWith(ReplyPrompts.NO_REPLY)) "" else it }

    private fun ask(instructions: String, message: String): CompletableFuture<String> {
        val key = apiKey()
        if (key.isBlank()) return CompletableFuture.failedFuture(AiException(msg("agribot.problem.no_api_key")))
        val body = JsonObject().apply {
            addProperty("model", MODEL)
            add("messages", JsonArray().apply {
                add(message("system", instructions))
                add(message("user", message))
            })
            addProperty("temperature", 0.7)
            addProperty("max_tokens", 100)
        }
        val request = HttpRequest.newBuilder(endpoint)
            .timeout(Duration.ofSeconds(30))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $key")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(::readAnswer)
    }

    private fun message(role: String, content: String) = JsonObject().apply {
        addProperty("role", role)
        addProperty("content", content)
    }

    private fun readAnswer(response: HttpResponse<String>): String {
        when (response.statusCode()) {
            200 -> Unit
            401, 403 -> throw AiException(msg("agribot.error.ai_key"))
            429 -> throw AiException(msg("agribot.error.ai_quota"))
            else -> throw AiException(msg("agribot.error.ai_status", response.statusCode()))
        }
        return try {
            JsonParser.parseString(response.body()).asJsonObject
                .getAsJsonArray("choices").get(0).asJsonObject
                .getAsJsonObject("message").get("content").asString.trim()
        } catch (_: RuntimeException) {
            throw AiException(msg("agribot.error.ai_answer"))
        }
    }

    internal companion object {
        private const val MODEL = "mistral-small-latest"

        /** Lit « GREETING - explication ». Une réponse incompréhensible vaut IGNORE : dans le doute, se taire. */
        fun readCategory(answer: String): Category {
            val code = answer.trim().uppercase().takeWhile { it.isLetter() || it == '_' }
            return Category.entries.find { it.name == code } ?: Category.IGNORE
        }
    }
}
