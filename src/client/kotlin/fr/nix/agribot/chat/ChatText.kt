package fr.nix.agribot.chat

/**
 * Message de chat ecrit par un joueur.
 */
data class ChatContent(val sender: String, val content: String)

/**
 * Lecture et nettoyage des textes du chat.
 * Ne depend pas de Minecraft pour pouvoir etre teste seul.
 */
object ChatText {
    /** Prefixe des messages affiches localement par le mod */
    const val LOCAL_PREFIX = "[AgriBot]"

    /** Longueur maximale d'une reponse automatique */
    const val MAX_RESPONSE_LENGTH = 50

    // Regex pour parser les messages de chat du serveur
    // Capture le pseudo (commençant par une lettre) juste avant le separateur »
    // Fonctionne avec tous les formats:
    // - [niveau] 《Guilde》Pseudo★ » Message
    // - [niveau] Pseudo » Message
    // - [Admin] Pseudo » Message
    // - ShopDeGott Pseudo » Message (format shop sans crochets)
    // - Pseudo » Message (format simple)
    private val CHAT_MESSAGE_REGEX = Regex("""([A-Za-z_][A-Za-z0-9_]*)[★☆⚡☠🌙✨🔥❄☢⭐]*\s*»\s*(.+)$""")

    // Regex pour parser les messages de chat en mode solo/local
    // Format: < Pseudo> Message ou <Pseudo> Message
    private val SOLO_CHAT_MESSAGE_REGEX = Regex("""^<\s*(\S+)\s*>\s*(.+)$""")

    // Codes couleur Minecraft (§a, §l, §r...)
    private val COLOR_CODE_REGEX = Regex("§[0-9a-fk-orxA-FK-ORX]")

    // Pseudos connus comme etant des messages systeme/serveur (pas des joueurs reels)
    // Evite de repondre aux messages de bienvenue, login, etc.
    private val SYSTEM_SENDERS = setOf(
        "survivalworld", "sw", "server", "serveur", "system", "admin",
        // Faux positifs courants des messages de bienvenue (regex match sur "venu »", "mail »", etc.)
        "venu", "mail", "email"
    )

    // Commandes dont les arguments contiennent un mot de passe
    private val SECRET_COMMANDS = setOf("login", "l", "register", "reg", "changepassword", "changepw")

    private val QUOTES = charArrayOf('"', '\'', '«', '»', ' ')
    private val RESPONSE_LABEL_REGEX = Regex("^(Reponse|Réponse|Message)\\s*:\\s*", RegexOption.IGNORE_CASE)

    /**
     * Extrait l'auteur et le contenu d'un message de chat du serveur ou en mode solo.
     * @param rawMessage Message brut (peut contenir prefixes de log)
     * @return ChatContent ou null si ce n'est pas un message ecrit par un joueur
     */
    fun parse(rawMessage: String): ChatContent? {
        var message = rawMessage

        // Supprimer le prefixe de log Minecraft si present
        // Format: [HH:MM:SS] [Thread/LEVEL]: [System] [CHAT] message
        if (message.contains("[CHAT]")) {
            message = message.substringAfter("[CHAT]").trim()
        }

        message = COLOR_CODE_REGEX.replace(message, "")

        // 1. Format du serveur multijoueur
        val serverMatch = CHAT_MESSAGE_REGEX.find(message)
        if (serverMatch != null) {
            val sender = serverMatch.groupValues[1].trim()
            val content = serverMatch.groupValues[2].trim()

            // Filtrer les faux positifs: messages systeme/serveur et pseudos invalides
            // (un pseudo Minecraft valide fait entre 3 et 16 caracteres)
            if (sender.lowercase() in SYSTEM_SENDERS || sender.length !in 3..16) return null

            return ChatContent(sender, content)
        }

        // 2. Format solo/local
        val soloMatch = SOLO_CHAT_MESSAGE_REGEX.find(message) ?: return null
        return ChatContent(soloMatch.groupValues[1].trim(), soloMatch.groupValues[2].trim())
    }

    /**
     * Verifie si un message vient du mod lui-meme (ChatManager.showLocalMessage).
     */
    fun isLocalMessage(message: String): Boolean {
        return COLOR_CODE_REGEX.replace(message, "").startsWith(LOCAL_PREFIX)
    }

    /**
     * Masque le mot de passe d'une commande avant de l'ecrire dans les logs.
     * Ex: "login secret" -> "login ****"
     */
    fun maskCommand(command: String): String {
        val name = command.substringBefore(' ')
        if (name.lowercase() !in SECRET_COMMANDS || !command.contains(' ')) return command
        return "$name ****"
    }

    /**
     * Nettoie une reponse generee avant de l'envoyer dans le chat:
     * une seule ligne, sans guillemets, sans caractere refuse par le serveur (§, controles)
     * et sans / au debut pour ne jamais ressembler a une commande.
     */
    fun cleanResponse(text: String, maxLength: Int = MAX_RESPONSE_LENGTH): String {
        val line = COLOR_CODE_REGEX.replace(text, "").lineSequence().firstOrNull { it.isNotBlank() } ?: return ""

        return line
            .filter { it != '§' && !it.isISOControl() }
            .trim(*QUOTES)
            .replace(RESPONSE_LABEL_REGEX, "")
            .trim(*QUOTES)
            .trimStart('/', ' ')
            .take(maxLength)
            .trimEnd { it.isWhitespace() || it.isHighSurrogate() }
    }
}
