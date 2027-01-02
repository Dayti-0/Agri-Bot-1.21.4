package fr.nix.agribot.gametest

import fr.nix.agribot.core.bot.Phase
import fr.nix.agribot.core.config.BucketSettings
import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.Homes
import fr.nix.agribot.core.config.ScheduleSettings
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.config.ServerSettings
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.farm.WaitReason
import fr.nix.agribot.core.game.Click
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.walk.chestCenter
import fr.nix.agribot.core.walk.potCenter
import fr.nix.agribot.game.toSpot
import fr.nix.agribot.ui.kit.tr
import fr.nix.agribot.ui.panel.AgriScreen
import fr.nix.agribot.ui.panel.Tab
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext
import net.minecraft.block.Blocks
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.screen.TitleScreen
import net.minecraft.item.ItemStack
import net.minecraft.item.Items
import net.minecraft.server.MinecraftServer
import net.minecraft.stat.Stats
import net.minecraft.text.Text
import net.minecraft.util.math.BlockPos
import org.lwjgl.glfw.GLFW

/** Le bot travaille pour de vrai sur un serveur Minecraft local, voir [FarmServer]. */
class FarmGameTest {
    private val farm = FarmServer()
    private val names = listOf("station1", "station2", "station3")
    private val horseshoe = Horseshoe(farm)

    fun play(context: ClientGameTestContext) {
        context.resize(1280, 720, 2)
        context.worldBuilder().createServer().use { server ->
            server.act {
                farm.open(it)
                names.forEach(farm::addStation)
                horseshoe.build()
                farm.addChest("coffre", ItemStack(Items.BUCKET, 10))
                farm.addChest("graines", ItemStack(Items.WHEAT_SEEDS, 64), ItemStack(Items.WHEAT_SEEDS, 64))
                farm.give(ItemStack(Items.BUCKET, 3))
            }
            context.onClient {
                resetMod { it.farmSettings() }
                bindKey(it, "toggle", TOGGLE_KEY)
                bindKey(it, "pause", PAUSE_KEY)
            }
            context.scenario("cycle-complet") { withLoginServer(server) { context.wholeCycle(server) } }
            context.scenario("demarrage-en-jeu") { withLoginServer(server) { context.startsWhilePlaying(server) } }
            context.scenario("captcha") { context.captchaIsForThePlayer(server) }
            context.scenario("coupure") { context.kickedInTheMiddle(server) }
            context.scenario("renvoi-au-hub") { context.sentToTheHub(server) }
            context.scenario("arriere-plan") { context.worksBehindThePauseMenu(server) }
            context.scenario("touches") { context.keysAreEnough(server) }
            context.scenario("exclusion") { context.stopsWhenBanned(server) }
            context.scenario("travail-a-la-main") { context.playerDoesOneStation(server) }
            context.scenario("stations-voisines") { context.neighboursOnFoot(server) }
            context.scenario("coffres-voisins") { context.chestsOnFoot(server) }
            context.scenario("coffre-choisi") { context.playerPicksAChest(server) }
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

    /** Comme sur SurvivalWorld, le joueur s'identifie sur un serveur à part, qui l'envoie ensuite au hub */
    private fun withLoginServer(server: TestDedicatedServerContext, actions: () -> Unit) {
        server.act { farm.hasLoginServer = true }
        try {
            actions()
        } finally {
            server.act { farm.hasLoginServer = false }
        }
    }

    private fun ClientGameTestContext.waitForEndOfSession() {
        waitFor({ !core.bot.isRunning || isWaitingForGrowth() && it.world == null }, SESSION_TICKS)
        onClient { check(core.bot.isRunning) { "le bot s'est arrêté : ${core.bot.stopReason}" } }
    }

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
        waitFor({ core.bot.task?.key == "agribot.task.leave_hub" }, 1200)
        photograph("bot-hub")
        waitForTask("agribot.task.water", "station2")
        photograph("bot-travail")
        waitForEndOfSession()
        waitForDeparture(server)
        photograph("bot-attente")

        server.act {
            for (name in names) {
                val station = farm.stations.getValue(name)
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
     * @param logins Mots de passe que le serveur doit recevoir : un par connexion
     * @param byHand Ce que le joueur fait lui-même avant de démarrer le bot
     */
    private fun ClientGameTestContext.sessionWith(
        server: TestDedicatedServerContext, names: List<String> = this@FarmGameTest.names, logins: Int = 1, byHand: () -> Unit = {}, trouble: () -> Unit = {},
    ) {
        var before = emptyList<Pair<Int, Int>>()
        fun stations() = names.map(farm.stations::getValue)
        fun work() = stations().map { it.harvests to it.plantings }
        server.act {
            stations().forEach { it.grow() }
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
            checkEquals(names.map { FarmServer.BUCKETS_TO_FILL }, stations().map { it.water }, "eau")
            checkEquals(logins, farm.commands.count { it.startsWith("login") }, "identifications")
        }
        onClient { checkNothingHeld(it) }
    }

    /** Le joueur est déjà à la ferme quand il démarre le bot, qui n'a pas à renvoyer le mot de passe */
    private fun ClientGameTestContext.startsWhilePlaying(server: TestDedicatedServerContext) = sessionWith(server, byHand = {
        onClient { core.game.connect("localhost") }
        waitFor({ core.game.link == Link.ONLINE }, 600)
        reachTheFarm()
    })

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
    private fun ClientGameTestContext.kickedInTheMiddle(server: TestDedicatedServerContext) = sessionWith(server, logins = 2) {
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
        sessionWith(server, byHand = { playing(server) { workByHand(server, "station2", home = "station2") } })
        server.act { checkEquals(listOf("home station1", "home station3"), farm.commands.filter { "station" in it }, "stations visitées par le bot") }
        onClient {
            val total = core.stats.stats.total
            checkEquals(3 to 3, total.harvested to total.planted, "récoltes et semis comptés")
        }
    }

    /** Un seul home pour des stations en U : le bot les repère, puis les fait toutes à pied. L'une l'a déjà été par le joueur. */
    private fun ClientGameTestContext.neighboursOnFoot(server: TestDedicatedServerContext) {
        onClient {
            core.save(core.settings.copy(stations = listOf("station1", Horseshoe.HOME, Horseshoe.USELESS_HOME).map { Station(it) }))
            // « Courir : basculer », laissé en marche par le joueur
            it.options.sprintToggled.value = true
            it.options.sprintKey.isPressed = true
        }
        sessionWith(server, listOf("station1") + horseshoe.names, byHand = {
            playing(server) {
                findStations(server)
                workByHand(server, horseshoe.names[1], Horseshoe.HOME)
            }
        }) {
            waitForTask("agribot.task.walk", horseshoe.names[4])
            waitTicks(15)
            photograph("bot-a-pied")
        }
        waitForDeparture(server)
        server.act {
            checkEquals(listOf("home station1", "home ${Horseshoe.HOME}"), farm.commands.filter { it.startsWith("home") && "graines" !in it && "coffre" !in it }, "homes où le bot est allé")
            checkEquals(0, farm.counted(Stats.DAMAGE_TAKEN), "blessures")
            checkEquals(0, farm.counted(Stats.SPRINT_ONE_CM), "distance en courant")
            // Pour monter deux fois sur la terrasse, au ras de la lave
            check(farm.counted(Stats.CROUCH_ONE_CM) > 200) { "le bot ne s'est pas accroupi près de la lave" }
        }
        onClient {
            check(it.options.sprintKey.isPressed) { "la touche du joueur a été relâchée" }
            it.options.sprintKey.isPressed = true
            it.options.sprintToggled.value = false
        }
    }

    /** Le joueur donne le nom du home dans la page Stations, et le bot trouve lui-même les pots */
    private fun ClientGameTestContext.findStations(server: TestDedicatedServerContext) {
        server.act { farm.letsFly = true }
        setScreen { AgriScreen(core, null, null, Tab.STATIONS) }
        waitTicks(2)
        type("agribot.stations.around.home", Horseshoe.HOME)
        photograph("page-reperage")
        click("agribot.stations.find")
        waitFor({ core.bot.task?.key == "agribot.task.survey" && core.bot.task?.args?.get(1) == 3 }, 1200)
        waitTicks(15)
        photograph("bot-reperage")
        onClient { check(!core.game.isFlying) { "le bot doit se poser avant de marcher" } }
        waitFor({ !core.bot.isActing }, SESSION_TICKS)
        server.act {
            farm.letsFly = false
            checkEquals(Blocks.POTTED_POPPY, farm.blockAt(horseshoe.poppy), "pot décoré")
        }
        onClient {
            checkEquals(listOf(Station("station1"), horseshoe.station), core.settings.stations, "homes gardés et stations trouvées")
            checkEquals(horseshoe.chests, core.settings.chests.toSet(), "coffres trouvés")
            check(core.journal.entries.any { it.text.key == "agribot.log.pots_unreachable" }) { "le pot sous verre n'a pas été signalé" }
        }
        setScreen { AgriScreen(core, null, null, Tab.STATIONS) }
        waitTicks(2)
        photograph("page-plan")
        setScreen { null }
    }

    /** Le matin, le bot range ses seaux à côté des stations. L'après-midi, il les reprend. Les graines aussi sont à deux pas. */
    private fun ClientGameTestContext.chestsOnFoot(server: TestDedicatedServerContext) {
        fun setMorning(isMorning: Boolean) = onClient {
            core.bot.stop()
            val buckets = BucketSettings(target = 8, singleInMorning = isMorning, singleStart = 0, singleEnd = 24 * 60 - 1)
            core.save(core.settings.copy(stations = listOf(horseshoe.station), chests = horseshoe.chests.toList(), homes = Homes(buckets = ""), buckets = buckets))
        }
        fun checkBuckets(carried: Int, stored: Int) {
            waitForDeparture(server)
            server.act {
                checkEquals(carried, farm.countCarried(Items.BUCKET, Items.WATER_BUCKET), "seaux sur le joueur")
                checkEquals(stored, farm.countInChest(Horseshoe.BUCKETS, Items.BUCKET, Items.WATER_BUCKET), "seaux dans le coffre")
                checkEquals(listOf("home ${Horseshoe.HOME}"), farm.commands.filter { it.startsWith("home") }, "homes où le bot est allé")
                checkEquals(0, farm.counted(Stats.DAMAGE_TAKEN), "blessures")
            }
        }
        server.act { farm.give(ItemStack(Items.WHEAT_SEEDS, 3), ItemStack(Items.BUCKET, 8)) }
        setMorning(true)
        sessionWith(server, horseshoe.names) {
            waitFor({ core.bot.task?.key == "agribot.task.deposit_buckets" && core.game.menu != null }, SESSION_TICKS)
            waitTicks(10)
            photograph("bot-coffre")
            onClient { check(it.currentScreen?.button(tr("agribot.buckets")) == null) { "les boutons du coffre ne sont pas pour le bot" } }
        }
        checkBuckets(carried = 1, stored = 7)
        setMorning(false)
        sessionWith(server, horseshoe.names)
        checkBuckets(carried = 8, stored = 0)
        val sown = 2 * horseshoe.names.size
        server.act { checkEquals(3 + 64 - sown, farm.countCarried(Items.WHEAT_SEEDS) + farm.countInChest(Horseshoe.SEEDS, Items.WHEAT_SEEDS), "graines restantes") }
    }

    /** Le joueur ouvre un coffre et clique sur « Seaux ». Une pile tenue par le curseur ne doit pas tomber par terre. */
    private fun ClientGameTestContext.playerPicksAChest(server: TestDedicatedServerContext) {
        onClient { core.save(core.settings.copy(stations = listOf(horseshoe.station), chests = emptyList())) }
        playing(server) {
            val game = core.game
            fun chests() = onClient { core.settings.chests }
            fun open(chest: BlockPos) {
                onClient { game.lookAt(chest.toSpot().chestCenter) }
                waitTicks(2)
                onClient { game.useItem() }
                waitFor({ core.chestPicker.home != null }, 100)
                waitTicks(10)
            }
            onClient { game.command("home ${Horseshoe.HOME}") }
            waitTicks(60)
            open(horseshoe.bucketChest)
            onClient { it.currentScreen!!.checkLayout("coffre") }
            photograph("coffre-ouvert")

            onClient { game.click(game.menu!!.slotOfInventory(SEEDS), Click.LEFT) }
            waitTicks(5)
            click("agribot.buckets")
            waitTicks(10)
            val chosen = Chest(Horseshoe.HOME, horseshoe.bucketChest.toSpot(), buckets = true)
            checkEquals(listOf(chosen), chests(), "coffre choisi")
            onClient { checkEquals("wheat_seeds", game.menu?.cursor?.id, "pile tenue par le curseur") }
            photograph("coffre-choisi")
            // Le bouton ne garde pas le clavier pour lui
            input.pressKey(GLFW.GLFW_KEY_SPACE)
            waitTicks(2)
            click("agribot.seeds")
            click("agribot.seeds")
            checkEquals(listOf(chosen), chests(), "coffre après deux clics de plus")
            onClient { game.click(game.menu!!.slotOfInventory(SEEDS), Click.LEFT) }
            waitTicks(5)
            input.pressKey(GLFW.GLFW_KEY_ESCAPE)
            waitTicks(5)

            open(horseshoe.drainedChest)
            photograph("coffre-entonnoir")
            onClient {
                check(core.chestPicker.opened?.isDrained == true) { "l'entonnoir sous le coffre n'a pas été vu" }
                game.closeMenu()
                checkEquals(8, game.inventory[SEEDS]?.count, "graines du joueur")
            }
            waitTicks(5)
        }
    }

    private fun ClientGameTestContext.waitForTask(key: String, station: String) =
        waitFor({ core.bot.task?.key == key && core.bot.task?.args?.first() == station }, SESSION_TICKS)

    /** Le joueur se connecte et rejoint la ferme, agit sans le bot, puis s'en va */
    private fun ClientGameTestContext.playing(server: TestDedicatedServerContext, actions: () -> Unit) {
        server.act { farm.give(ItemStack(Items.WHEAT_SEEDS, 8), ItemStack(Items.BUCKET, 8)) }
        server.connect().use { connection ->
            connection.clientWorld.waitForChunksDownload()
            reachTheFarm()
            actions()
        }
        waitForDeparture(server)
        server.act { farm.commands.clear() }
    }

    /** Le joueur, qui vient de se connecter, s'identifie puis passe du hub à la ferme */
    private fun ClientGameTestContext.reachTheFarm() {
        val game = core.game
        waitTicks(20)
        onClient { game.command("login $PASSWORD") }
        waitFor({ game.link == Link.ONLINE && game.inventory[COMPASS]?.id == "compass" }, 400)
        waitTicks(20)
        onClient { game.select(COMPASS) }
        waitTicks(5)
        onClient { game.useItem() }
        waitFor({ game.menu != null }, 100)
        onClient { game.click(13, Click.LEFT) }
        waitFor({ game.link == Link.LOADING }, 100)
        waitFor({ game.link == Link.ONLINE && game.inventory.any { it?.id == "wheat_seeds" } }, 400)
    }

    /** Récolte, semis et arrosage, avec les gestes du joueur */
    private fun ClientGameTestContext.workByHand(server: TestDedicatedServerContext, station: String, home: String) {
        val game = core.game
        val pot = server.computeOnServer<BlockPos, RuntimeException> { farm.stations.getValue(station).pot }
        fun use() {
            onClient { game.lookAt(pot.toSpot().potCenter) }
            waitTicks(2)
            onClient { game.useItem() }
        }
        server.act { farm.commands.clear() }
        onClient {
            game.select(SEEDS)
            game.command("home $home")
        }
        waitTicks(60)
        use()
        waitFor({ game.menu != null }, 100)
        waitTicks(10)
        onClient { game.click(13, Click.LEFT) }
        waitTicks(20)
        onClient { game.closeMenu() }
        waitTicks(5)

        onClient { it.options.sneakKey.isPressed = true }
        waitTicks(5)
        use()
        waitTicks(20)
        onClient { it.options.sneakKey.isPressed = false }

        onClient { game.select(BUCKETS) }
        waitTicks(5)
        onClient { game.command("eau") }
        waitFor({ game.inventory[BUCKETS]?.id == "water_bucket" }, 100)
        // Un seau de trop : c'est là que le serveur dit que la station est pleine
        repeat(FarmServer.BUCKETS_TO_FILL + 1) {
            use()
            waitTicks(10)
        }
        photograph("travail-a-la-main")

        onClient {
            val record = core.ledger.station(station)
            check(record.harvestedAt > 0 && record.isPlanted && record.wateredAt > 0) { "$station mal suivie : $record" }
        }
        server.act { checkEquals(listOf("home $home", "eau"), farm.commands, "commandes du joueur") }
    }

    private fun checkNothingHeld(client: MinecraftClient) = with(client.options) {
        check(listOf(sneakKey, forwardKey, backKey, jumpKey, useKey).none { it.isPressed }) { "le bot tient encore une touche" }
    }

    private companion object {
        /** Un passage dure environ deux minutes de jeu */
        const val SESSION_TICKS = 20 * 60 * 6

        // Des touches que le jeu n'utilise pas
        const val TOGGLE_KEY = GLFW.GLFW_KEY_H
        const val PAUSE_KEY = GLFW.GLFW_KEY_K

        // Cases de la barre d'objets du joueur qui travaille à la main, et de la boussole que donne le hub
        const val SEEDS = 0
        const val BUCKETS = 1
        const val COMPASS = 4
    }
}
