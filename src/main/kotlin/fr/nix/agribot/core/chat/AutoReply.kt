package fr.nix.agribot.core.chat

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.TextMatch
import fr.nix.agribot.core.config.AutoReplySettings
import fr.nix.agribot.core.journal.Journal
import fr.nix.agribot.core.msg
import java.time.Clock
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import kotlin.random.Random

/**
 * Répond dans le chat aux messages adressés au joueur, pendant les minutes qui suivent chaque arrivée du bot.
 *
 * Une réponse automatique est annoncée par « [auto] », sauf si le joueur désactive cette marque.
 * À la question « es-tu un bot ? », le mod ne répond jamais : il prévient le joueur, puis se tait avec cette personne.
 *
 * Tout se passe sur le thread du jeu : les réponses de l'IA sont relevées à chaque [tick].
 */
class AutoReply(
    private val settings: () -> AutoReplySettings,
    private val accountName: () -> String,
    private val ai: ReplyAi,
    private val send: (String) -> Unit,
    private val onBotQuestion: (ChatLine) -> Unit,
    private val journal: Journal,
    private val clock: Clock,
    private val random: Random = Random.Default,
) {
    /** Échange avec un joueur */
    private class Conversation(val author: String) {
        val history = ArrayDeque<HistoryLine>()
        val replies = ArrayDeque<String>()
        val unread = mutableListOf<String>()
        var unreadSince = 0L
        var lastReplyAt = 0L
        var thinking: Thinking? = null

        /** Le joueur doit répondre lui-même à cette personne */
        var leftToPlayer = false
    }

    private data class HistoryLine(val at: Long, val text: String)
    private class Thinking(val question: Question, val isMentioned: Boolean, val category: CompletableFuture<Category>) {
        var reply: CompletableFuture<String>? = null
    }
    private data class Outgoing(val at: Long, val text: String)
    private data class EarlyMessage(val at: Long, val line: ChatLine)

    private var openUntil = 0L
    private var isConnecting = false
    private val early = ArrayDeque<EarlyMessage>()
    private val seen = LinkedHashSet<ChatLine>()
    private val conversations = HashMap<String, Conversation>()
    private val outbox = mutableListOf<Outgoing>()
    private var requests = 0

    private val player: String get() = settings().username.ifBlank(accountName)

    /** Temps d'écoute restant, 0 quand le mod ne répond pas */
    val secondsLeft: Int get() = ((openUntil - clock.millis()).coerceAtLeast(0) / 1000).toInt()

    /** Le bot se connecte : garder les messages reçus en attendant l'arrivée */
    fun onConnecting() {
        reset()
        isConnecting = true
    }

    /** Le bot est arrivé sur le serveur de jeu : commencer à répondre */
    fun onArrived() {
        isConnecting = false
        val now = clock.millis()
        val waiting = early.filter { now - it.at < MAX_EARLY_AGE_MS }.map { it.line }
        early.clear()
        if (!settings().enabled) return
        openUntil = now + settings().windowSeconds * 1000L
        waiting.forEach(::onMessage)
    }

    fun reset() {
        openUntil = 0
        isConnecting = false
        early.clear()
        seen.clear()
        conversations.clear()
        outbox.clear()
        requests = 0
    }

    /** Message écrit par un joueur dans le chat */
    fun onMessage(line: ChatLine) {
        val now = clock.millis()
        if (!settings().enabled || line.author.equals(player, ignoreCase = true)) return
        if (now >= openUntil) {
            if (isConnecting) {
                if (early.size == MAX_EARLY) early.removeFirst()
                early.addLast(EarlyMessage(now, line))
            }
            return
        }
        if (!seen.add(line)) return
        if (seen.size > MAX_SEEN) seen.remove(seen.first())

        val conversation = conversations.getOrPut(TextMatch.normalize(line.author)) { Conversation(line.author) }
        if (conversation.leftToPlayer) return
        conversation.remember(now, "[${line.author}] ${line.text}")

        val isAddressed = isMentioned(line.text) || conversation.isActive(now)
        val fixed = fixedReply(line, settings())
        when {
            fixed != null -> schedule(fixed)
            isAddressed && asksIfBot(line.text) -> leaveToPlayer(conversation, line)
            else -> {
                if (conversation.unread.isEmpty()) conversation.unreadSince = now
                conversation.unread.add(line.text)
            }
        }
    }

    /** À appeler à chaque tick du jeu */
    fun tick() {
        val now = clock.millis()
        outbox.filter { it.at <= now }.forEach {
            outbox.remove(it)
            send(it.text)
            journal.info("agribot.log.reply_sent", it.text)
        }
        for (conversation in conversations.values) {
            val thinking = conversation.thinking
            when {
                thinking != null -> advance(conversation, thinking, now)
                // Plusieurs messages envoyés coup sur coup reçoivent une seule réponse
                conversation.unread.isNotEmpty() && now - conversation.unreadSince >= GROUPING_MS -> think(conversation, now)
            }
        }
    }

    private fun think(conversation: Conversation, now: Long) {
        val text = conversation.unread.joinToString(" | ")
        conversation.unread.clear()
        if (!ai.isConfigured || requests >= MAX_REQUESTS) return
        requests++
        val question = Question(
            author = conversation.author,
            text = text,
            player = player,
            isConversation = conversation.isActive(now),
            history = conversation.history.filter { now - it.at < MAX_HISTORY_AGE_MS }.map { it.text },
            recentReplies = conversation.replies.toList(),
        )
        conversation.thinking = Thinking(question, isMentioned(text), ai.classify(question))
    }

    private fun advance(conversation: Conversation, thinking: Thinking, now: Long) {
        val reply = thinking.reply
        val step = reply ?: thinking.category
        if (!step.isDone) return
        conversation.thinking = null
        try {
            if (reply == null) {
                val category = thinking.category.join()
                when {
                    category == Category.BOT_QUESTION && (thinking.isMentioned || thinking.question.isConversation) ->
                        leaveToPlayer(conversation, ChatLine(conversation.author, thinking.question.text))
                    shouldReply(category, thinking.isMentioned, thinking.question.isConversation) -> {
                        thinking.reply = ai.write(thinking.question, category)
                        conversation.thinking = thinking
                    }
                }
                return
            }
            val text = ChatText.cleanReply(reply.join())
            if (text.isEmpty()) return
            schedule(text)
            conversation.lastReplyAt = now
            conversation.remember(now, "[Toi] $text")
            conversation.replies.addLast(text.lowercase())
            if (conversation.replies.size > MAX_REPLIES) conversation.replies.removeFirst()
        } catch (e: CompletionException) {
            journal.warn("agribot.log.ai_error", describe(e))
        }
    }

    private fun leaveToPlayer(conversation: Conversation, line: ChatLine) {
        conversation.leftToPlayer = true
        conversation.unread.clear()
        journal.warn("agribot.log.bot_question", line.author, line.text)
        onBotQuestion(line)
    }

    private fun schedule(text: String) {
        val marked = if (settings().mark) "$MARK $text" else text
        outbox.add(Outgoing(clock.millis() + typingDelayMs(text), marked))
    }

    /** Temps de lecture et de frappe, pour ne pas répondre avant la fin de la phrase suivante */
    private fun typingDelayMs(text: String): Long {
        val typing = text.length / random.nextDouble(4.0, 8.0) * 1000
        return (random.nextLong(800, 2500) + typing * random.nextDouble(0.8, 1.2)).toLong()
    }

    private fun isMentioned(text: String): Boolean = TextMatch.normalize(text).contains(TextMatch.normalize(player))

    private fun Conversation.isActive(now: Long) = lastReplyAt > 0 && now - lastReplyAt < CONVERSATION_MS

    private fun Conversation.remember(now: Long, text: String) {
        history.addLast(HistoryLine(now, text))
        if (history.size > MAX_HISTORY) history.removeFirst()
    }

    /** Résultat d'un essai depuis le panneau, sans rien envoyer dans le chat */
    data class Preview(val category: Category?, val reply: String?, val explanation: Msg)

    /** Montre ce que le mod ferait d'un message */
    fun preview(author: String, text: String): CompletableFuture<Preview> {
        val line = ChatLine(author, text)
        fixedReply(line, settings())?.let { return done(null, it, "fixed") }
        if (asksIfBot(text)) return done(Category.BOT_QUESTION, null, "bot_question")
        if (!ai.isConfigured) return done(null, null, "no_key")
        val question = Question(author, text, player)
        return ai.classify(question).thenCompose { category ->
            when {
                category == Category.BOT_QUESTION -> done(category, null, "bot_question")
                shouldReply(category, isMentioned(text), isConversation = false) ->
                    ai.write(question, category).thenApply { Preview(category, ChatText.cleanReply(it), msg("agribot.preview.replies")) }
                else -> done(category, null, "ignored")
            }
        }.exceptionally { Preview(null, null, describe(it)) }
    }

    private fun done(category: Category?, reply: String?, reason: String): CompletableFuture<Preview> =
        CompletableFuture.completedFuture(Preview(category, reply, msg("agribot.preview.$reason")))

    companion object {
        /** Annonce une réponse automatique */
        const val MARK = "[auto]"

        private const val GROUPING_MS = 2_000L
        private const val CONVERSATION_MS = 30_000L
        private const val MAX_HISTORY_AGE_MS = 120_000L
        private const val MAX_EARLY_AGE_MS = 30_000L
        private const val MAX_EARLY = 50
        private const val MAX_SEEN = 100
        private const val MAX_HISTORY = 5
        private const val MAX_REPLIES = 5

        /** Limite les appels payants si quelqu'un inonde le chat */
        private const val MAX_REQUESTS = 30

        private val RE = setOf("re", "re!", "re.", "re !")
        private val BOT_WORDS = listOf("bot", "robot", "macro", "autoclick", "auto click", "ia", "chatgpt", "script", "afk")

        /** Réponses qui n'ont pas besoin de l'IA */
        internal fun fixedReply(line: ChatLine, settings: AutoReplySettings): String? {
            val text = TextMatch.normalize(line.text).trim()
            val author = TextMatch.normalize(line.author)
            val isDamnFriend = settings.damnFriends.any { it.isNotBlank() && author.contains(TextMatch.normalize(it)) }
            return when {
                isDamnFriend && (text == "damn" || text.contains("damn neige")) -> "damn neige"
                text in RE -> "re"
                else -> null
            }
        }

        internal fun asksIfBot(text: String): Boolean {
            val normalized = TextMatch.normalize(text)
            return BOT_WORDS.any { TextMatch.containsNormalized(normalized, it) }
        }

        /**
         * Une salutation reçoit toujours une réponse. Le reste, seulement si le message nomme le joueur
         * ou poursuit une conversation.
         */
        internal fun shouldReply(category: Category, isMentioned: Boolean, isConversation: Boolean): Boolean = when (category) {
            Category.GREETING, Category.GREETING_WITH_STATE -> true
            Category.CONFUSION -> isConversation
            Category.QUESTION_COMMERCIAL, Category.INVITATION, Category.QUESTION_HELP, Category.QUESTION_LOCATION -> isMentioned || isConversation
            Category.BOT_QUESTION, Category.ACKNOWLEDGMENT, Category.IGNORE -> false
        }

        private fun describe(error: Throwable): Msg {
            val cause = if (error is CompletionException) error.cause ?: error else error
            return (cause as? AiException)?.text ?: msg("agribot.error.ai_network", cause.toString())
        }
    }
}
