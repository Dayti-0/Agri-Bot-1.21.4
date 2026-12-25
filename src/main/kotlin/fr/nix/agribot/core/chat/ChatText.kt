package fr.nix.agribot.core.chat

/** Message de chat écrit par un joueur. */
data class ChatLine(val author: String, val text: String)

/** Lecture et nettoyage des textes du chat. */
object ChatText {
    /** Longueur maximale d'une réponse automatique */
    const val MAX_REPLY_LENGTH = 50

    // Le pseudo est le mot juste avant « » », quels que soient le niveau, la guilde ou le grade affichés devant :
    // [12] 《Guilde》Pseudo★ » message, [Admin] Pseudo » message, Pseudo » message
    private val SERVER_LINE = Regex("""(?<!\w)(?=\d*[A-Za-z_])(\w{1,32})[★☆⚡☠🌙✨🔥❄☢⭐]*\s*»\s*(.+)$""")

    // Format de Minecraft sans plugin : <Pseudo> message
    private val VANILLA_LINE = Regex("""^<\s*(\S+)\s*>\s*(.+)$""")

    private val COLOR_CODE = Regex("§[0-9a-fk-orxA-FK-ORX]")

    // Mots qui précèdent « » » dans les annonces du serveur sans être des pseudos
    private val NOT_PLAYERS = setOf("survivalworld", "sw", "server", "serveur", "system", "admin", "venu", "mail", "email")

    private val PSEUDO_LENGTH = 3..16

    private val QUOTES = charArrayOf('"', '\'', '«', '»', ' ')
    private val REPLY_LABEL = Regex("^(Reponse|Réponse|Message)\\s*:\\s*", RegexOption.IGNORE_CASE)

    fun withoutColors(text: String): String = COLOR_CODE.replace(text, "")

    /** Auteur et contenu d'un message de joueur, ou null pour une annonce du serveur */
    fun parse(raw: String): ChatLine? {
        val message = withoutColors(raw)
        val serverLine = SERVER_LINE.find(message)
        if (serverLine != null) {
            val (author, text) = serverLine.destructured
            if (author.lowercase() in NOT_PLAYERS || author.length !in PSEUDO_LENGTH) return null
            return ChatLine(author, text.trim())
        }
        val (author, text) = VANILLA_LINE.find(message)?.destructured ?: return null
        return ChatLine(author, text.trim())
    }

    /**
     * Prépare une réponse générée avant de l'envoyer : une seule ligne, sans guillemets,
     * sans caractère qui ferait expulser le joueur (§, contrôles), et sans « / » au début
     * pour ne jamais devenir une commande.
     */
    fun cleanReply(text: String, maxLength: Int = MAX_REPLY_LENGTH): String {
        val line = withoutColors(text).lineSequence().firstOrNull { it.isNotBlank() } ?: return ""
        return line
            .filter { it != '§' && !it.isISOControl() }
            .trim(*QUOTES)
            .replace(REPLY_LABEL, "")
            .trim(*QUOTES)
            .trimStart('/', ' ')
            .take(maxLength)
            // Ne pas garder la moitié d'un émoji
            .trimEnd { it.isWhitespace() || it.isHighSurrogate() }
    }
}
