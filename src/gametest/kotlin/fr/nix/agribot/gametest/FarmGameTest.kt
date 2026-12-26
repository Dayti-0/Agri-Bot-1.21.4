package fr.nix.agribot.gametest

import fr.nix.agribot.core.bot.Phase
import fr.nix.agribot.core.config.BucketSettings
import fr.nix.agribot.core.config.Homes
import fr.nix.agribot.core.config.ScheduleSettings
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.config.ServerSettings
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.ui.kit.tr
import fr.nix.agribot.ui.panel.AgriScreen
import fr.nix.agribot.ui.panel.Tab
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.screen.TitleScreen
import net.minecraft.item.ItemStack
import net.minecraft.item.Items
import net.minecraft.server.MinecraftServer
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

/** Le bot travaille pour de vrai sur un serveur Minecraft local, voir [FarmServer]. */
class FarmGameTest {
    private val farm = FarmServer()
    private val names = listOf("station1", "station2", "station3")

    fun play(context: ClientGameTestContext) {
        context.resize(1280, 720, 2)
        context.worldBuilder().createServer().use { server ->
            server.act {
                farm.open(it)
                names.forEach(farm::addStation)
                farm.addChest("coffre", ItemStack(Items.BUCKET, 10))
                farm.addChest("graines", ItemStack(Items.WHEAT_SEEDS, 64), ItemStack(Items.WHEAT_SEEDS, 64))
                farm.give(ItemStack(Items.BUCKET, 3))
            }
            context.onClient {
                resetMod { it.farmSettings() }
                bindKey(it, "toggle", TOGGLE_KEY)
                bindKey(it, "pause", PAUSE_KEY)
            }
            context.scenario("cycle-complet") { context.wholeCycle(server) }
            context.scenario("captcha") { context.captchaIsForThePlayer(server) }
            context.scenario("coupure") { context.kickedInTheMiddle(server) }
            context.scenario("renvoi-au-hub") { context.sentToTheHub(server) }
            context.scenario("arriere-plan") { context.worksBehindThePauseMenu(server) }
            context.scenario("touches") { context.keysAreEnough(server) }
            context.scenario("exclusion") { context.stopsWhenBanned(server) }
            context.scenario("travail-a-la-main") { context.playerDoesOneStation(server) }
        }
    }

    /** Les délais d'origine du mod, sauf la reconnexion : l'horloge n'avance pas aussi vite que les ticks du test */
    private fun Settings.farmSettings() = copy(
        server = ServerSettings(address = "localhost"),
        stations = names.map { Station(it) } + Station("ignoree", enabled = false),
        homes = Homes(buckets = "coffre", seeds = "graines"),
        buckets = BucketSettings(target = 8, singleInMorning = false),
        schedule = ScheduleSettings(avoidRestart = false, reconnectPauseSeconds = 5),
    )

    private fun TestDedicatedServerContext.act(action: (MinecraftServer) -> Unit) = runOnServer<RuntimeException> { action(it) }

    private fun ClientGameTestContext.waitForEndOfSession() = waitFor({ isWaitingForGrowth() && it.world == null }, SESSION_TICKS)

    private fun isWaitingForGrowth() = core.bot.session == null && core.bot.plan?.reason == WaitReason.GROWTH

    private fun ClientGameTestContext.startBot() = onClient { check(core.bot.start()) { "le bot ne démarre pas : ${core.bot.obstacle}" } }

    /** Le serveur n'apprend le départ du joueur qu'un instant après le client */
    private fun ClientGameTestContext.waitForDeparture(server: TestDedicatedServerContext) {
        repeat(100) {
            if (server.computeOnServer<Boolean, RuntimeException> { farm.player == null }) return
            waitTick()
        }
        throw AssertionError("le joueur est resté connecté")
    }

    /** Sans les bulles du jeu, qui annoncent surtout de nouvelles recettes */
    private fun ClientGameTestContext.photograph(name: String) {
        onClient { it.toastManager.clear() }
        waitTicks(2)
        takeScreenshot(name)
    }

    /** De la connexion à la déconnexion, en passant par le hub, les coffres et chaque station */
    private fun ClientGameTestContext.wholeCycle(server: TestDedicatedServerContext) {
        startBot()
        waitFor({ core.game.link == Link.ONLINE }, 600)
        waitTicks(20)
        photograph("bot-hub")
        waitFor({ core.bot.session?.done == 1 && core.bot.task?.key == "agribot.task.water" && core.bot.task?.args?.first() == "station2" }, SESSION_TICKS)
        photograph("bot-travail")
        waitForEndOfSession()
        waitForDeparture(server)
        photograph("bot-attente")

        server.act {
            for ((name, station) in farm.stations) {
                checkEquals(1, station.harvests, "récoltes de $name")
                checkEquals(1, station.plantings, "semis de $name")
                checkEquals(FarmServer.BUCKETS_TO_FILL, station.water, "eau de $name")
            }
            checkEquals(listOf("login $PASSWORD"), farm.commands.filter { it.startsWith("login") }, "identifications")
            checkEquals(8, farm.countCarried(Items.BUCKET, Items.WATER_BUCKET), "seaux sur le joueur")
            checkEquals(5, farm.countInChest("coffre", Items.BUCKET, Items.WATER_BUCKET), "seaux dans le coffre")
            checkEquals(128 - 3, farm.countCarried(Items.WHEAT_SEEDS) + farm.countInChest("graines", Items.WHEAT_SEEDS), "graines restantes")
        }
        onClient {
            val total = core.stats.stats.total
            checkEquals(3 to 3, total.harvested to total.planted, "statistiques")
            for (name in names) {
                val record = core.ledger.station(name)
                check(record.isPlanted && record.wateredAt > 0) { "$name mal suivie : $record" }
            }
            checkNothingHeld(it)
        }
    }

    /**
     * Un passage sur des stations prêtes, avec un imprévu : chacune doit être récoltée, semée et arrosée, une seule fois.
     * @param byHand Ce que le joueur fait lui-même avant de démarrer le bot
     */
    private fun ClientGameTestContext.sessionWith(server: TestDedicatedServerContext, byHand: () -> Unit = {}, trouble: () -> Unit = {}) {
        var before = emptyList<Pair<Int, Int>>()
        fun work() = farm.stations.values.map { it.harvests to it.plantings }
        server.act {
            farm.stations.values.forEach { it.grow() }
            farm.commands.clear()
            before = work()
        }
        onClient { core.ledger.forgetStations() }
        byHand()
        startBot()
        trouble()
        waitForEndOfSession()
        server.act {
            checkEquals(before.map { (harvests, plantings) -> harvests + 1 to plantings + 1 }, work(), "récoltes et semis")
            checkEquals(List(3) { FarmServer.BUCKETS_TO_FILL }, farm.stations.values.map { it.water }, "eau")
        }
        onClient { checkNothingHeld(it) }
    }

    /** Un captcha est pour le joueur : le bot l'appelle et ne touche à rien, puis se met au travail */
    private fun ClientGameTestContext.captchaIsForThePlayer(server: TestDedicatedServerContext) = sessionWith(server) {
        server.act { farm.asksCaptcha = true }
        try {
            waitFor({ core.bot.attention?.key == "agribot.attention.captcha" }, 600)
            waitTicks(100)
            photograph("bot-captcha")
            server.act {
                check(farm.player != null) { "le bot est parti au lieu d'attendre" }
                checkEquals(listOf("login $PASSWORD"), farm.commands, "commandes reçues")
            }
        } finally {
            server.act { farm.asksCaptcha = false }
        }
    }

    /** Le serveur coupe la connexion en plein travail : le bot revient et finit, sans rien refaire */
    private fun ClientGameTestContext.kickedInTheMiddle(server: TestDedicatedServerContext) = sessionWith(server) {
        waitFor({ core.bot.session?.done == 1 }, SESSION_TICKS)
        waitTicks(5)
        // En couleurs et sur plusieurs lignes, comme sur un vrai réseau de serveurs
        server.act { farm.player!!.networkHandler.disconnect(Text.literal("§6§lSurvivalWorld\n\n§cLe serveur redémarre")) }
        waitFor({ core.bot.plan?.reason == WaitReason.DISCONNECTED }, 200)
        onClient { checkEquals("Déconnexion : SurvivalWorld Le serveur redémarre", core.bot.plan?.detail?.tr(), "raison affichée") }
        photograph("bot-coupure")
    }

    /** Le client garde sa connexion, mais se retrouve au hub avec un autre inventaire : le bot le voit et retourne à la ferme */
    private fun ClientGameTestContext.sentToTheHub(server: TestDedicatedServerContext) {
        sessionWith(server) {
            waitFor({ core.bot.session?.done == 1 }, SESSION_TICKS)
            waitTicks(30)
            server.act { farm.sendToHub() }
        }
        onClient { check(core.journal.entries.any { it.text.key == "agribot.log.sent_away" }) { "le retour au hub n'a pas été vu" } }
        server.act { checkEquals(2, farm.commands.count { it.startsWith("login") }, "identifications") }
    }

    /** Fenêtre en arrière-plan : le jeu ouvre son menu de pause dès qu'il le peut, et le bot travaille quand même */
    private fun ClientGameTestContext.worksBehindThePauseMenu(server: TestDedicatedServerContext) = sessionWith(server) {
        waitFor({
            if (it.player != null && it.currentScreen == null) it.openGameMenu(false)
            isWaitingForGrowth() && it.world == null
        }, SESSION_TICKS)
    }

    /** Sans ouvrir le panneau : pause et reprise, puis arrêt et redémarrage au milieu d'un passage */
    private fun ClientGameTestContext.keysAreEnough(server: TestDedicatedServerContext) = sessionWith(server) {
        waitFor({ core.bot.session?.done == 1 }, SESSION_TICKS)
        input.pressKey(PAUSE_KEY)
        waitFor({ core.bot.phase == Phase.PAUSED }, 40)
        onClient { checkNothingHeld(it) }
        photograph("bot-pause")
        input.pressKey(PAUSE_KEY)

        waitFor({ core.bot.session?.done == 2 }, SESSION_TICKS)
        input.pressKey(TOGGLE_KEY)
        waitFor({ !core.bot.isRunning }, 40)
        waitTicks(40)
        onClient {
            checkNothingHeld(it)
            check(it.world != null) { "arrêter le bot ne doit pas quitter le serveur" }
            core.save(core.settings, Secrets())
        }
        // Il manque un réglage : la touche ne démarre rien et dit pourquoi, au-dessus de la barre d'objets
        input.pressKey(TOGGLE_KEY)
        photograph("touche-sans-mot-de-passe")
        onClient {
            core.save(core.settings, Secrets(password = PASSWORD))
            check(!core.bot.isRunning) { "le bot a démarré sans mot de passe" }
        }
        input.pressKey(TOGGLE_KEY)
        waitFor({ core.bot.session?.queue?.size == 1 }, 40)
    }

    /** Compte banni : insister ne servirait à rien. L'accueil dit pourquoi, et n'en parle plus une fois lu. */
    private fun ClientGameTestContext.stopsWhenBanned(server: TestDedicatedServerContext) {
        val name = onClient { core.game.playerName }
        fun command(command: String) = server.act { it.commandManager.executeWithPrefix(it.commandSource, command) }
        waitForDeparture(server)
        onClient { core.ledger.forgetStations() }
        command("ban $name Essai du mod")
        try {
            startBot()
            waitFor({ !core.bot.isRunning }, 600)
        } finally {
            command("pardon $name")
        }
        onClient {
            val reason = core.bot.stopReason
            checkEquals("agribot.error.refused", reason?.key, "raison de l'arrêt")
            check("Essai du mod" in reason?.tr().orEmpty()) { "la raison du serveur n'est pas affichée : $reason" }
        }
        setScreen { AgriScreen(core, TitleScreen(), null, Tab.HOME) }
        photograph("bot-arrete")
        setScreen { TitleScreen() }
        waitTicks(2)
        onClient { checkEquals(null, core.bot.stopReason, "raison après lecture") }
    }

    /** Le joueur s'occupe d'une station, bot arrêté : le mod le voit, et le bot ne visite ensuite que les autres */
    private fun ClientGameTestContext.playerDoesOneStation(server: TestDedicatedServerContext) {
        onClient { core.stats.reset() }
        sessionWith(server, byHand = { workByHand(server, "station2") })
        server.act { checkEquals(listOf("home station1", "home station3"), farm.commands.filter { "station" in it }, "stations visitées par le bot") }
        onClient {
            val total = core.stats.stats.total
            checkEquals(3 to 3, total.harvested to total.planted, "récoltes et semis comptés")
        }
    }

    /** Récolte, semis et arrosage, avec les gestes du joueur et sans aucune aide du mod */
    private fun ClientGameTestContext.workByHand(server: TestDedicatedServerContext, station: String) {
        val game = core.game
        server.act { farm.give(ItemStack(Items.WHEAT_SEEDS, 8), ItemStack(Items.BUCKET, 8)) }
        server.connect().use { connection ->
            connection.clientWorld.waitForChunksDownload()
            waitTicks(20)
            onClient { game.command("login $PASSWORD") }
            waitTicks(20)
            onClient { game.select(4) }
            waitTicks(5)
            onClient { game.useItem() }
            waitFor({ game.menu != null }, 100)
            onClient { game.click(13, Click.LEFT) }
            waitFor({ game.link == Link.LOADING }, 100)
            waitFor({ game.link == Link.ONLINE && game.inventory[SEEDS]?.id == "wheat_seeds" }, 400)

            onClient {
                game.select(SEEDS)
                game.command("home $station")
            }
            waitTicks(60)
            onClient { game.useItem() }
            waitFor({ game.menu != null }, 100)
            waitTicks(10)
            onClient { game.click(13, Click.LEFT) }
            waitTicks(20)
            onClient { game.closeMenu() }
            waitTicks(5)

            onClient { it.options.sneakKey.isPressed = true }
            waitTicks(5)
            onClient { game.useItem() }
            waitTicks(20)
            onClient { it.options.sneakKey.isPressed = false }

            onClient { game.select(BUCKETS) }
            waitTicks(5)
            onClient { game.command("eau") }
            waitFor({ game.inventory[BUCKETS]?.id == "water_bucket" }, 100)
            // Un seau de trop : c'est là que le serveur dit que la station est pleine
            repeat(FarmServer.BUCKETS_TO_FILL + 1) {
                onClient { game.useItem() }
                waitTicks(10)
            }
            photograph("travail-a-la-main")

            onClient {
                val record = core.ledger.station(station)
                check(record.harvestedAt > 0 && record.isPlanted && record.wateredAt > 0) { "$station mal suivie : $record" }
            }
            server.act {
                checkEquals(listOf("login $PASSWORD", "home $station", "eau"), farm.commands, "commandes reçues")
                farm.commands.clear()
            }
        }
        waitForDeparture(server)
    }

    private fun checkNothingHeld(client: MinecraftClient) = with(client.options) {
        check(listOf(sneakKey, forwardKey, backKey, useKey).none { it.isPressed }) { "le bot tient encore une touche" }
    }

    private companion object {
        /** Un passage dure environ deux minutes de jeu */
        const val SESSION_TICKS = 20 * 60 * 6

        // Des touches que le jeu n'utilise pas
        const val TOGGLE_KEY = GLFW.GLFW_KEY_H
        const val PAUSE_KEY = GLFW.GLFW_KEY_K

        // Cases de la barre d'objets du joueur qui travaille à la main
        const val SEEDS = 0
        const val BUCKETS = 1
    }
}
