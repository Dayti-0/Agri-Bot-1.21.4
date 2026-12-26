package fr.nix.agribot.core.chat

import fr.nix.agribot.core.Msg
import java.util.concurrent.CompletableFuture

/** Ce que veut dire un message reçu dans le chat. */
enum class Category {
    /** yo, salut, wesh */
    GREETING,

    /** ça va ? */
    GREETING_WITH_STATE,

    /** t'as du bois à vendre ? */
    QUESTION_COMMERCIAL,

    /** viens pvp */
    INVITATION,

    /** tu peux m'aider ? */
    QUESTION_HELP,

    /** t'es où, tu fais quoi ? */
    QUESTION_LOCATION,

    /** t'es un bot ? Seul le joueur peut répondre. */
    BOT_QUESTION,

    /** ok, nickel : la conversation est finie */
    ACKNOWLEDGMENT,

    /** ? hein ? */
    CONFUSION,

    /** Pas adressé au joueur */
    IGNORE,
}

/**
 * Message à comprendre, avec ce qui l'entoure.
 *
 * @param player Pseudo du joueur dont le mod répond aux messages
 * @param isConversation Le joueur vient d'échanger avec cet auteur
 * @param history Derniers messages échangés, du plus ancien au plus récent
 * @param recentReplies Dernières réponses envoyées à cet auteur, pour ne pas les répéter
 */
data class Question(
    val author: String,
    val text: String,
    val player: String,
    val isConversation: Boolean = false,
    val history: List<String> = emptyList(),
    val recentReplies: List<String> = emptyList(),
)

/** L'IA qui comprend les messages et écrit les réponses. */
interface ReplyAi {
    val isConfigured: Boolean

    fun classify(question: Question): CompletableFuture<Category>

    /** Réponse brute, à passer par [ChatText.cleanReply] avant de l'envoyer */
    fun write(question: Question, category: Category): CompletableFuture<String>
}

/** Erreur de l'IA, expliquée au joueur. */
class AiException(val text: Msg) : RuntimeException(text.toString())
