package fr.nix.agribot.core.config

import fr.nix.agribot.core.plant.Plant
import fr.nix.agribot.core.plant.PlantBook
import fr.nix.agribot.core.plant.PlantPrice
import fr.nix.agribot.core.plant.Plants
import fr.nix.agribot.core.time.DailyWindow

/**
 * Réglages du mod. Ils sont immuables : une modification crée une copie.
 * Le mot de passe et la clé API n'en font pas partie, voir [Secrets].
 *
 * Chaque propriété a une valeur par défaut, utilisée quand le fichier ne la contient pas.
 */
data class Settings(
    val version: Int = VERSION,
    val server: ServerSettings = ServerSettings(),
    val crop: CropSettings = CropSettings(),
    val stations: List<Station> = emptyList(),
    val chests: List<Chest> = emptyList(),
    val homes: Homes = Homes(),
    val buckets: BucketSettings = BucketSettings(),
    val schedule: ScheduleSettings = ScheduleSettings(),
    val timings: Timings = Timings(),
    val limits: Limits = Limits(),
    val autoReply: AutoReplySettings = AutoReplySettings(),
    val alerts: AlertSettings = AlertSettings(),
    val hud: HudSettings = HudSettings(),
    val serverTexts: ServerTexts = ServerTexts(),
    val prices: Map<String, PlantPrice> = emptyMap(),
) {
    /** Stations à visiter, dans l'ordre */
    val stops: List<Stop> get() = stations.filter { it.enabled && it.name.isNotBlank() }.flatMap { it.stops }.filter { it.enabled }

    /** Leurs noms */
    val activeStations: List<String> get() = stops.map { it.name }

    /** Station qui porte ce nom, même désactivée */
    fun stop(name: String): Stop = stations.firstNotNullOfOrNull { station -> station.stops.find { it.name == name } } ?: Stop(name, name)

    /** Coffres où prendre des seaux : ceux des stations d'abord, puis ceux qui ont leur propre home */
    val bucketDepots: List<Depot> get() = near(ChestRole.BUCKETS) + far(homes.buckets, homes.backup)

    /** Coffres où prendre des graines, dans le même ordre */
    val seedDepots: List<Depot> get() = near(ChestRole.SEEDS) + far(homes.seeds)

    /**
     * Coffres où laisser des seaux.
     * @param untilLater Ils resserviront bientôt. Sinon, ils sont vraiment en trop : le coffre de secours passe avant l'autre.
     */
    fun depotsForExtraBuckets(untilLater: Boolean): List<Depot> =
        near(ChestRole.BUCKETS) + far(homes.buckets, homes.backup).let { if (untilLater) it else it.reversed() }

    private fun near(role: ChestRole) = chests.filter { it.has(role) }.map { Depot(it.home, it.spot) }
    private fun far(vararg homes: String) = homes.filter { it.isNotBlank() }.map { Depot(it) }

    // Calculé à la demande, jamais écrit dans le fichier
    @delegate:Transient
    val plantBook: PlantBook by lazy(LazyThreadSafetyMode.NONE) { PlantBook(prices) }

    val plant: Plant get() = plantBook.find(crop.plant) ?: Plants.default

    /** Redémarrage quotidien du serveur, ou une plage vide s'il est ignoré */
    val restartWindow: DailyWindow
        get() = if (schedule.avoidRestart) DailyWindow(schedule.restartStart, schedule.restartEnd) else DailyWindow.NEVER

    /** Plage où un seul seau est gardé, ou une plage vide si elle est désactivée */
    val singleBucketWindow: DailyWindow
        get() = if (buckets.singleInMorning) DailyWindow(buckets.singleStart, buckets.singleEnd) else DailyWindow.NEVER

    companion object {
        const val VERSION = 2
        const val MAX_STATIONS = 60

        /** Stations autour d'un même home */
        const val MAX_POTS = 60
        const val MAX_CHESTS = 40
        const val MAX_BOOST = 1000f

        /** Durées d'eau proposées, en minutes : de 5h à 12h */
        val WATER_DURATIONS = listOf(300, 340, 380, 420, 460, 500, 540, 580, 620, 660, 720)
    }
}

/** @param useLogin Envoyer /login après la connexion */
data class ServerSettings(
    val address: String = "play.survivalworld.fr",
    val useLogin: Boolean = true,
)

/**
 * @param boost Boost de croissance en pourcentage
 * @param waterMinutes Temps que tient l'eau d'une station pleine
 */
data class CropSettings(
    val plant: String = Plants.DEFAULT_ID,
    val boost: Float = 29f,
    val waterMinutes: Int = 720,
)

/** Homes qui mènent juste devant un coffre, loin des stations. Un nom vide désactive la fonction correspondante. */
data class Homes(
    val buckets: String = "coffre",
    val backup: String = "",
    val seeds: String = "",
    /** Le serveur demande parfois de bouger avant d'accepter un message : le bot fait quelques pas à ce home */
    val movement: String = "",
)

/**
 * @param target Nombre de seaux à garder sur soi
 * @param singleInMorning N'en garder qu'un entre [singleStart] et [singleEnd] (minutes depuis minuit)
 */
data class BucketSettings(
    val target: Int = 16,
    val singleInMorning: Boolean = true,
    val singleStart: Int = 6 * 60 + 30,
    val singleEnd: Int = 11 * 60 + 30,
)

data class ScheduleSettings(
    val avoidRestart: Boolean = true,
    val restartStart: Int = 5 * 60 + 40,
    val restartEnd: Int = 6 * 60 + 40,
    /** Attente ajoutée après la fin de pousse prévue */
    val harvestMarginMinutes: Int = 5,
    /** Pause après une téléportation forcée par un event */
    val eventPauseMinutes: Int = 120,
    /** Pause quand les plantes ne sont pas prêtes alors qu'elles devraient l'être */
    val notReadyPauseMinutes: Int = 30,
    /** Pause après une déconnexion inattendue */
    val reconnectPauseSeconds: Int = 120,
)

/** Délais en millisecondes, réglés sur les réactions du serveur. */
data class Timings(
    val afterTeleportMs: Int = 2000,
    val menuSettleMs: Int = 2000,
    val firstStationExtraMs: Int = 3000,
    val farTeleportExtraMs: Int = 2000,
    val betweenStationsMs: Int = 800,
    val betweenBucketsMs: Int = 500,
    val teleportTimeoutSeconds: Int = 10,
    val bucketRefillTimeoutSeconds: Int = 10,
)

data class Limits(
    val menuAttempts: Int = 3,
    val chestAttempts: Int = 3,
    val harvestAttempts: Int = 5,
    /** Échecs de suite sur une station avant de la sauter */
    val stationFailures: Int = 3,
    val bucketsPerStation: Int = 50,
    /** Attente avant de se reconnecter après une erreur, doublée à chaque erreur de suite */
    val errorRetrySeconds: Int = 30,
    /** Se reconnecter tout seul après une erreur. Sinon le bot s'arrête. */
    val autoRecovery: Boolean = true,
)

/**
 * Réponses automatiques dans le chat, écrites par l'API Mistral.
 *
 * @param windowSeconds Durée d'écoute après chaque arrivée sur le serveur de jeu
 * @param username Pseudo surveillé, vide pour celui du compte connecté
 * @param mark Commencer chaque réponse par « [auto] »
 */
data class AutoReplySettings(
    val enabled: Boolean = false,
    val windowSeconds: Int = 120,
    val username: String = "",
    val damnFriends: List<String> = listOf("neige"),
    val mark: Boolean = true,
)

/** @param attention Faire clignoter la fenêtre du jeu quand elle n'est pas au premier plan */
data class AlertSettings(
    val toasts: Boolean = true,
    val sounds: Boolean = true,
    val attention: Boolean = true,
)

enum class HudCorner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

/** @param idle Montrer aussi le panneau quand le bot est arrêté */
data class HudSettings(
    val visible: Boolean = true,
    val corner: HudCorner = HudCorner.TOP_LEFT,
    val idle: Boolean = false,
)

/**
 * Messages du serveur reconnus par le mod. Ils sont modifiables dans le fichier de configuration
 * pour pouvoir suivre un changement de texte sans attendre une nouvelle version.
 * Accents et majuscules ne comptent pas.
 */
data class ServerTexts(
    val stationFull: String = "Votre Station de Croissance est déjà pleine d'eau",
    val teleported: String = "Téléporté",
    /** Réponse du serveur à /home : ce n'est jamais un event */
    val ownTeleport: String = "Téléporté au home:",
    /** Ces textes annoncent une téléportation forcée, donc un event */
    val forcedTeleport: List<String> = listOf(
        "vers le dernier emplacement",
        "téléporté en",
        "téléporté à ",
        "téléporté vers",
        "vous avez été téléporté",
        "a été téléporté",
    ),
    /** Ces textes n'annoncent un event que si le joueur est vraiment déplacé */
    val maybeForcedTeleport: List<String> = listOf("téléportation"),
    /** Un message qui contient un de ces textes est une demande d'un autre joueur, pas un event */
    val teleportRequest: List<String> = listOf("demande", "souhaite", "aimerait", "/tpa", "/tpaccept", "/tpyes"),
)

/** Informations confidentielles, gardées dans leur propre fichier. */
data class Secrets(val password: String = "", val mistralApiKey: String = "") {
    /** Clé du fichier, sinon celle de la variable d'environnement MISTRAL_API_KEY */
    val apiKey: String get() = mistralApiKey.ifBlank { System.getenv("MISTRAL_API_KEY").orEmpty() }

    /** Retire les secrets d'un texte avant de l'écrire dans un journal ou un rapport */
    fun redact(text: String): String = listOf(password, apiKey)
        .filter { it.length >= MIN_REDACTED_LENGTH }
        .fold(text) { result, secret -> result.replace(secret, "****") }

    // Ne jamais laisser un secret partir dans un journal par accident
    override fun toString(): String = "Secrets(password=${mask(password)}, mistralApiKey=${mask(mistralApiKey)})"

    private fun mask(secret: String) = if (secret.isEmpty()) "absent" else "****"

    companion object {
        // En dessous, remplacer le secret abîmerait des mots ordinaires
        private const val MIN_REDACTED_LENGTH = 4
    }
}
