package fr.nix.agribot.config

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import net.fabricmc.loader.api.FabricLoader
import org.slf4j.LoggerFactory
import java.io.File

/**
 * Configuration du systeme de reponse automatique aux messages.
 */
data class AutoResponseConfig(
    // Cle API Mistral
    var mistralApiKey: String = "",

    // Activer/desactiver le systeme
    var enabled: Boolean = true,

    // Mode test actif (repond aux messages "msg:xxx" locaux)
    var testModeActive: Boolean = false,

    // Duree de la fenetre de detection apres connexion (en secondes)
    var detectionWindowSeconds: Int = DEFAULT_DETECTION_WINDOW_SECONDS,  // 2 minutes par defaut

    // Pseudo du joueur (utilise pour detecter si un message nous est adresse)
    var playerUsername: String = "",

    // Liste des amis avec reponse "damn neige"
    val damnFriends: MutableList<String> = mutableListOf("neige")
) {
    companion object {
        private val logger = LoggerFactory.getLogger("agribot")
        private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
        private var instance: AutoResponseConfig? = null

        const val DEFAULT_DETECTION_WINDOW_SECONDS = 120
        const val MAX_DETECTION_WINDOW_SECONDS = 3600

        private fun getConfigFile(): File {
            val configDir = FabricLoader.getInstance().configDir.toFile()
            return File(configDir, "agribot_autoresponse.json")
        }

        /**
         * Charge la configuration depuis le fichier.
         * Un fichier illisible est mis de cote (agribot_autoresponse.json.corrompu) avant d'etre remplace.
         */
        fun load(): AutoResponseConfig {
            val file = getConfigFile()

            if (file.exists()) {
                val loadedConfig = try {
                    gson.fromJson(file.readText(), AutoResponseConfig::class.java)
                } catch (e: Exception) {
                    logger.error("Erreur lors du chargement de la config auto-reponse: ${e.message}")
                    null
                }

                if (loadedConfig != null) {
                    loadedConfig.detectionWindowSeconds = loadedConfig.detectionWindowSeconds.coerceIn(0, MAX_DETECTION_WINDOW_SECONDS)
                    instance = loadedConfig
                    logger.info("Configuration auto-reponse chargee depuis ${file.absolutePath}")
                } else {
                    logger.warn("Configuration auto-reponse illisible, utilisation des valeurs par defaut")
                    try {
                        JsonFiles.keepUnreadable(file)
                    } catch (e: Exception) {
                        logger.warn("Impossible de garder une copie de la config auto-reponse illisible: ${e.message}")
                    }
                    instance = AutoResponseConfig().also { it.save() }
                }
            } else {
                logger.info("Aucune configuration auto-reponse trouvee, creation des valeurs par defaut")
                instance = AutoResponseConfig()
                instance!!.save()
            }

            return instance!!
        }

        /**
         * Recupere l'instance de configuration.
         */
        fun get(): AutoResponseConfig {
            return instance ?: load()
        }
    }

    /**
     * Sauvegarde la configuration dans le fichier.
     */
    fun save() {
        try {
            val file = getConfigFile()
            JsonFiles.write(file, gson.toJson(this))
            logger.debug("Configuration auto-reponse sauvegardee dans ${file.absolutePath}")
        } catch (e: Exception) {
            logger.error("Erreur lors de la sauvegarde de la config auto-reponse: ${e.message}")
        }
    }

    /**
     * Retourne la cle API effective (config ou variable d'environnement MISTRAL_API_KEY).
     */
    fun getEffectiveApiKey(): String {
        if (mistralApiKey.isNotBlank()) return mistralApiKey
        return System.getenv("MISTRAL_API_KEY") ?: ""
    }

    /**
     * Verifie si l'API Mistral est configuree (config ou variable d'environnement).
     */
    fun isApiConfigured(): Boolean {
        return getEffectiveApiKey().isNotBlank()
    }
}
