package fr.nix.agribot.core.server

/** Adresse d'un serveur Minecraft, réduite à ce qui permet de la comparer. */
data class ServerAddress(val host: String, val port: Int) {
    companion object {
        const val DEFAULT_PORT = 25565

        /** @return null si le texte est vide */
        fun parse(text: String): ServerAddress? {
            val address = text.trim().lowercase()
            if (address.isEmpty()) return null
            val separator = address.lastIndexOf(':')
            // Plusieurs « : » sans crochets : adresse IPv6 sans port
            val hasPort = separator > 0 && (address.indexOf(':') == separator || address[separator - 1] == ']')
            val port = if (hasPort) address.substring(separator + 1).toIntOrNull() else null
            val host = if (port != null) address.substring(0, separator) else address
            return ServerAddress(host.removeSurrounding("[", "]").removeSuffix("."), port ?: DEFAULT_PORT)
        }

        /**
         * Les deux adresses désignent-elles le même serveur ?
         * Le mot de passe n'est envoyé que si c'est le cas : dans le doute, la réponse est non.
         */
        fun same(first: String?, second: String?): Boolean {
            val address = parse(first ?: return false) ?: return false
            return address == parse(second ?: return false)
        }
    }
}
