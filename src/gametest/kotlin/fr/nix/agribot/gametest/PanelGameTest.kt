package fr.nix.agribot.gametest

import fr.nix.agribot.core.config.Chest
import fr.nix.agribot.core.config.Pot
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.config.Station
import fr.nix.agribot.core.game.Spot
import fr.nix.agribot.ui.kit.tr
import fr.nix.agribot.ui.panel.AgriScreen
import fr.nix.agribot.ui.panel.Tab
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.gui.screen.DisconnectedScreen
import net.minecraft.client.gui.screen.GameMenuScreen
import net.minecraft.client.gui.screen.TitleScreen
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

/** Le panneau dans le vrai client, utilisé à la souris et au clavier. */
class PanelGameTest {
    fun play(context: ClientGameTestContext) {
        context.scenario("anglais") { context.everyPageFits("en", photos = false) }
        context.useLanguage("fr_fr")
        context.scenario("pages") { context.everyPageFits("fr", photos = true) }
        context.resize(1280, 720, 0)
        context.scenario("saisie") { context.typedTextIsSaved() }
        context.scenario("clavier") { context.keyboardIsEnough() }
        context.scenario("stations") { context.stationsAreEdited() }
        context.scenario("plan-des-stations") { context.neighboursAreOnAMap() }
        context.scenario("coffres") { context.chestsAreEdited() }
        context.scenario("defilement") { context.pageStaysInPlace() }
        context.scenario("statistiques") { context.resetNeedsConfirmation() }
        context.scenario("journal") { context.reportIsCopied() }
        context.scenario("liste-des-serveurs") { context.buttonsInServerList() }
        context.scenario("boutons-ajoutes") { context.buttonsAreAddedOnce() }
        context.scenario("monde-solo") { context.panelInAWorld() }
    }

    /** Chaque page à chaque taille : rien ne se chevauche, rien ne dépasse, tout est traduit */
    private fun ClientGameTestContext.everyPageFits(language: String, photos: Boolean) {
        val farm = onClient { demoFarm(core.game, isGrowing = false) }
        for ((width, height, scale) in SIZES) {
            resize(width, height, scale)
            for (tab in Tab.entries) {
                setScreen { AgriScreen(farm, null, null, tab) }
                waitTicks(2)
                val name = "$language-${width}x$height-$scale-${tab.name.lowercase()}"
                var page = 0
                do {
                    if (photos) takeScreenshot("$name-$page")
                    onClient { it.currentScreen!!.checkLayout(name) }
                } while (scrollOnePage() && ++page < MAX_PAGES)
            }
        }
        if (photos) {
            // Le bot attend la prochaine récolte
            val waiting = onClient { demoFarm(core.game, isGrowing = true).apply { bot.start(); repeat(2) { tick() } } }
            setScreen { AgriScreen(waiting, null, null, Tab.HOME) }
            waitTicks(2)
            takeScreenshot("$language-attente")
        }
        setScreen { null }
    }

    /** @return false si la page est déjà en bas */
    private fun ClientGameTestContext.scrollOnePage(): Boolean {
        val before = position()
        onClient { client -> client.currentScreen!!.scrollArea()!!.let { it.position += it.getNavigationFocus().height() - 20 } }
        waitTicks(2)
        return position() > before
    }

    private fun ClientGameTestContext.openPanel(tab: Tab) {
        setScreen { AgriScreen(core, TitleScreen(), null, tab) }
        waitTicks(2)
    }

    private fun settings(): Settings = core.settings

    private fun ClientGameTestContext.typedTextIsSaved() {
        openPanel(Tab.CONNECTION)
        type("agribot.connection.address", "localhost:2")
        onClient { checkEquals(NO_SERVER, settings().server.address, "adresse pendant la frappe") }
        // Cliquer ailleurs termine la frappe
        click("agribot.tab.crop")
        onClient { checkEquals("localhost:2", settings().server.address, "adresse") }

        type("agribot.crop.boost", "31,5")
        input.pressKey(GLFW.GLFW_KEY_ENTER)
        onClient { checkEquals(31.5f, settings().crop.boost, "boost") }
        // Passer d'un champ à l'autre, puis revenir au premier
        type("agribot.crop.cost", "1 000,5")
        type("agribot.crop.boost", "trop")
        onClient { checkEquals(1000.5, settings().plant.cost, "prix des graines") }
        input.pressKey(GLFW.GLFW_KEY_ENTER)
        waitTick()
        takeScreenshot("valeur-impossible")
        onClient {
            checkEquals("trop", it.currentScreen!!.field(tr("agribot.crop.boost"))!!.text, "texte du champ")
            checkEquals(31.5f, settings().crop.boost, "boost après une valeur impossible")
        }

        click("agribot.tab.connection")
        type("agribot.connection.password", "nouveau-mot")
        takeScreenshot("mot-de-passe")
        click("agribot.button.reveal")
        takeScreenshot("mot-de-passe-visible")
        click("agribot.button.reveal")
        // Fermer le panneau garde aussi ce qui est tapé
        input.pressKey(GLFW.GLFW_KEY_ESCAPE)
        waitTicks(2)
        onClient {
            checkEquals("nouveau-mot", core.secrets.password, "mot de passe")
            check(it.currentScreen is TitleScreen) { "Échap doit fermer le panneau" }
        }
    }

    /** Tab passe d'un élément à l'autre, Espace actionne, Échap referme une question puis le panneau */
    private fun ClientGameTestContext.keyboardIsEnough() {
        openPanel(Tab.CONNECTION)
        type("agribot.connection.address", "localhost:3")
        input.pressKey(GLFW.GLFW_KEY_TAB)
        waitTick()
        onClient { checkEquals("localhost:3", settings().server.address, "adresse après Tab") }
        input.pressKey(GLFW.GLFW_KEY_SPACE)
        waitTick()
        onClient { checkEquals(false, settings().server.useLogin, "identification après Espace") }

        onClient { core.stats.harvested(settings().plant) }
        openPanel(Tab.STATS)
        click("agribot.stats.reset")
        input.pressKey(GLFW.GLFW_KEY_ESCAPE)
        waitTick()
        onClient { check(it.currentScreen!!.button(tr("agribot.button.cancel")) == null) { "Échap doit refermer la question" } }
        input.pressKey(GLFW.GLFW_KEY_ESCAPE)
        waitTicks(2)
        onClient { check(it.currentScreen is TitleScreen) { "Échap doit ensuite fermer le panneau" } }
    }

    private fun ClientGameTestContext.stationsAreEdited() {
        fun names() = onClient { settings().stations.map { it.name } }
        openPanel(Tab.STATIONS)
        click("agribot.stations.add")
        input.typeChars("serre")
        input.pressKey(GLFW.GLFW_KEY_ENTER)
        checkEquals(listOf("serre"), names(), "station ajoutée au clavier")

        type("agribot.stations.last", "3")
        input.pressKey(GLFW.GLFW_KEY_ENTER)
        clickOn("ajouter la série") { it.button(tr("agribot.stations.add_series", 3)) }
        checkEquals(listOf("serre", "station1", "station2", "station3"), names(), "série ajoutée")
        takeScreenshot("stations-ajoutees")

        clickOn("descendre la première") { it.button(tr("agribot.stations.down")) }
        clickOn("supprimer la première") { it.button(tr("agribot.stations.remove")) }
        checkEquals(listOf("serre", "station2", "station3"), names(), "stations après déplacement et suppression")
    }

    /** Un clic sur le plan saute une station, un autre la remet. Le groupe garde ses pots quand la liste change. */
    private fun ClientGameTestContext.neighboursAreOnAMap() {
        val pots = listOf(Spot(0, 64, 0), Spot(0, 64, 2), Spot(2, 64, 4), Spot(4, 64, 2), Spot(4, 64, 0)).map { Pot(it) }
        onClient { resetMod { it.copy(stations = listOf(Station("serre"), Station("ferme", pots = pots))) } }
        fun stops() = onClient { settings().activeStations }
        fun clickThird() = clickOn("troisième station du plan") { it.button(tr("agribot.stations.enabled", "ferme 3")) }

        openPanel(Tab.STATIONS)
        onClient { check(!it.currentScreen!!.button(tr("agribot.stations.find"))!!.active) { "le bot ne peut rien repérer hors du serveur" } }
        clickThird()
        checkEquals(listOf("serre", "ferme 1", "ferme 2", "ferme 4", "ferme 5"), stops(), "stations après un clic sur le plan")
        takeScreenshot("station-sautee")
        clickThird()
        checkEquals(listOf("serre") + (1..5).map { "ferme $it" }, stops(), "stations après un autre clic")

        type("agribot.stations.name", "verger", 2)
        input.pressKey(GLFW.GLFW_KEY_ENTER)
        waitTicks(2)
        onClient { check(it.currentScreen!!.button(tr("agribot.stations.enabled", "verger 5")) != null) { "le plan doit suivre le nouveau nom" } }
        clickOn("descendre la première") { it.button(tr("agribot.stations.down")) }
        checkEquals(listOf(Station("verger", pots = pots), Station("serre")), onClient { settings().stations }, "stations renommées et déplacées")
    }

    /** Le rôle de chaque coffre voisin se change dans la page Coffres, et un coffre peut être oublié */
    private fun ClientGameTestContext.chestsAreEdited() {
        val (first, second) = listOf(Chest("ferme", Spot(0, 64, 0), buckets = true), Chest("serre", Spot(9, 64, 0), seeds = true))
        onClient { resetMod { it.copy(stations = listOf(Station("serre")), chests = listOf(first, second)) } }
        fun chests() = onClient { settings().chests }
        openPanel(Tab.CHESTS)
        onClient {
            check(!it.currentScreen!!.button(tr("agribot.chests.find"))!!.active) { "le bot ne peut rien repérer hors du serveur" }
            checkEquals("serre", it.currentScreen!!.field(tr("agribot.chests.near.home"))!!.text, "home proposé")
        }
        // Les boutons du premier coffre, en haut de la page
        click("agribot.seeds")
        checkEquals(listOf(first.copy(seeds = true), second), chests(), "premier coffre avec un deuxième rôle")
        click("agribot.seeds")
        click("agribot.buckets")
        checkEquals(listOf(first.copy(buckets = false), second), chests(), "premier coffre sans rôle")
        takeScreenshot("coffre-sans-role")
        click("agribot.chests.forget")
        checkEquals(listOf(second), chests(), "premier coffre oublié")
        waitTicks(2)
        click("agribot.chests.forget")
        checkEquals(emptyList(), chests(), "tous les coffres oubliés")
    }

    /** Un clic ne déplace pas la page sous la souris, même s'il la refait ou tombe sur un élément à moitié caché */
    private fun ClientGameTestContext.pageStaysInPlace() {
        onClient { resetMod { it.copy(stations = (1..20).map { number -> Station("station$number") }) } }
        val plants = onClient { settings().plantBook.plants.map { it.name } }

        openPanel(Tab.CROP)
        scrollWithWheel(-30.0)
        val shown = onClient { client -> client.currentScreen!!.shownWidgets().map { it.message.string }.filter { it in plants } }
        check(shown.size > 6) { "la liste des plantes doit être à l'écran : $shown" }
        for (name in shown) {
            val place = placeOf(name)
            clickInPlace(name) { it.button(name) }
            waitTicks(4)
            checkEquals(name, onClient { settings().plant.name }, "plante choisie")
            checkEquals(place, placeOf(name), "place de « $name » après le clic")
        }
        takeScreenshot("plante-choisie-en-bas")

        openPanel(Tab.STATIONS)
        scrollWithWheel(-6.0)
        val before = position()
        clickInPlace("descendre") { screen -> screen.shownWidgets().find { it.message.string == tr("agribot.stations.down") } }
        waitTicks(4)
        checkEquals(before, position(), "défilement après avoir descendu une station")

        // Le bouton dépasse en bas de la page : la ligne ajoutée doit apparaître en entier, prête à être nommée
        onClient { client ->
            val screen = client.currentScreen!!
            screen.scrollArea()!!.let { it.position += screen.button(tr("agribot.stations.add"))!!.bottom - it.getNavigationFocus().bottom - 8 }
        }
        waitTicks(2)
        clickInPlace("ajouter") { it.button(tr("agribot.stations.add")) }
        waitTicks(4)
        checkFocusIsShown("après « Ajouter une station »")
        input.typeChars("serre")
        input.pressKey(GLFW.GLFW_KEY_ENTER)
        checkEquals("serre", onClient { settings().stations.last().name }, "station ajoutée au bas de la page")

        // Au clavier, la page suit l'élément choisi
        openPanel(Tab.CROP)
        clickInPlace("boost") { it.field(tr("agribot.crop.boost")) }
        repeat(20) {
            input.pressKey(GLFW.GLFW_KEY_TAB)
            waitTicks(4)
            checkFocusIsShown("après Tab, ${it + 1} fois")
        }
        waitTicks(10)
        val chosen = onClient { it.currentScreen!!.focusedWidget()!!.message.string }
        val place = placeOf(chosen)
        input.pressKey(GLFW.GLFW_KEY_ENTER)
        waitTicks(4)
        checkEquals(chosen, onClient { settings().plant.name }, "plante choisie avec Entrée")
        checkEquals(chosen, onClient { it.currentScreen!!.focusedWidget()?.message?.string }, "élément actif après Entrée")
        checkEquals(place, placeOf(chosen), "place de « $chosen » après Entrée")
    }

    private fun ClientGameTestContext.position() = onClient { it.currentScreen!!.scrollArea()!!.position }

    private fun ClientGameTestContext.placeOf(label: String) = onClient { it.currentScreen!!.button(label)!!.y }

    private fun ClientGameTestContext.scrollWithWheel(amount: Double) {
        val (x, y) = onClient { client ->
            val view = client.currentScreen!!.scrollArea()!!.getNavigationFocus()
            val scale = client.window.scaleFactor
            (view.left + view.width() / 2) * scale to (view.top + view.height() / 2) * scale
        }
        input.setCursorPos(x, y)
        input.scroll(amount)
        // Le défilement est progressif
        waitTicks(10)
        check(position() > 0) { "la molette doit faire défiler la page" }
    }

    private fun ClientGameTestContext.checkFocusIsShown(moment: String) = onClient { client ->
        val screen = client.currentScreen!!
        val widget = screen.focusedWidget() ?: throw AssertionError("rien n'est actif dans la page $moment")
        val view = screen.scrollArea()!!.getNavigationFocus()
        check(widget.y >= view.top && widget.bottom <= view.bottom) { "« ${widget.message.string} » n'est pas montré en entier $moment" }
    }

    private fun ClientGameTestContext.resetNeedsConfirmation() {
        onClient {
            core.stats.reset()
            core.stats.harvested(settings().plant)
        }
        fun harvested() = onClient { core.stats.stats.total.harvested }
        openPanel(Tab.STATS)
        click("agribot.stats.reset")
        takeScreenshot("confirmation")
        click("agribot.button.cancel")
        checkEquals(1, harvested(), "récoltes après avoir annulé")
        click("agribot.stats.reset")
        click("agribot.stats.reset.confirm")
        checkEquals(0, harvested(), "récoltes après avoir confirmé")

        // La question fermée ne réagit plus au clavier
        onClient { core.stats.harvested(settings().plant) }
        input.pressKey(GLFW.GLFW_KEY_ENTER)
        waitTicks(2)
        checkEquals(1, harvested(), "récoltes après Entrée")
    }

    /** Le rapport à coller dans un signalement arrive dans le presse-papiers, sans le mot de passe */
    private fun ClientGameTestContext.reportIsCopied() {
        onClient {
            resetMod { it.copy(stations = listOf(Station("serre"))) }
            core.journal.warn("Mot de passe refusé : $PASSWORD")
        }
        openPanel(Tab.JOURNAL)
        click("agribot.journal.copy")
        onClient { client ->
            check(client.currentScreen!!.button(tr("agribot.journal.copied")) != null) { "le bouton doit confirmer la copie" }
            val report = client.keyboard.clipboard
            for (expected in listOf("Minecraft: ", "serre", NO_SERVER, "Mot de passe refusé"))
                check(expected in report) { "$expected absent de :\n$report" }
            check(PASSWORD !in report) { "le mot de passe est dans le rapport" }
        }
        takeScreenshot("rapport-copie")
    }

    private fun ClientGameTestContext.buttonsInServerList() {
        onClient { resetMod() }
        setScreen { MultiplayerScreen(TitleScreen()) }
        waitTicks(5)
        // Il manque une station : l'accueil dit quoi corriger, quelle que soit la dernière page ouverte
        click("agribot.button.start")
        onClient { checkEquals(Tab.HOME, (it.currentScreen as? AgriScreen)?.tab, "page ouverte") }
        waitTicks(2)
        takeScreenshot("reglage-manquant")
        input.pressKey(GLFW.GLFW_KEY_ESCAPE)
        waitTicks(5)

        onClient { resetMod { it.copy(stations = listOf(Station("serre"))) } }
        waitTicks(2)
        takeScreenshot("liste-des-serveurs")
        // Aucun serveur ne répond à cette adresse : le bot réessaie, puis le joueur l'arrête
        click("agribot.button.start")
        onClient { check(core.bot.isRunning) { "le bot doit démarrer : ${core.bot.obstacle}" } }
        waitFor({ core.bot.plan != null }, 1200)
        waitTicks(5)
        takeScreenshot("serveur-injoignable")
        click("agribot.button.stop")
        onClient { check(!core.bot.isRunning) { "le bot doit s'arrêter" } }
        click("agribot.name")
        onClient { check(it.currentScreen is AgriScreen) { "le bouton AgriBot doit ouvrir le panneau" } }
    }

    /** Redimensionner la fenêtre ou revenir du panneau refait l'écran, d'une façon ou d'une autre : nos boutons n'y sont qu'une fois */
    private fun ClientGameTestContext.buttonsAreAddedOnce() {
        val screens = onClient { listOf(MultiplayerScreen(TitleScreen()), DisconnectedScreen(TitleScreen(), Text.literal("Connexion perdue"), Text.literal("Serveur plein"))) }
        for (screen in screens) {
            fun checkButtons(moment: String) {
                waitTicks(2)
                onClient { client ->
                    val shown = client.currentScreen!!.widgets().count { it.message.string == tr("agribot.name") }
                    checkEquals(1, shown, "boutons AgriBot $moment, ${screen.javaClass.simpleName}")
                }
            }
            setScreen { screen }
            checkButtons("à l'ouverture")
            resize(1000, 600, 2)
            checkButtons("dans une fenêtre plus petite")
            resize(1280, 720, 0)
            click("agribot.name")
            input.pressKey(GLFW.GLFW_KEY_ESCAPE)
            checkButtons("de retour du panneau")
        }
        takeScreenshot("ecran-de-deconnexion")
    }

    private fun ClientGameTestContext.panelInAWorld() {
        worldBuilder().create().use { world ->
            world.clientWorld.waitForChunksDownload()
            input.pressKey(GLFW.GLFW_KEY_J)
            waitTicks(2)
            onClient { check(it.currentScreen is AgriScreen) { "J doit ouvrir le panneau" } }
            takeScreenshot("panneau-en-jeu")
            input.pressKey(GLFW.GLFW_KEY_J)
            waitTicks(2)
            onClient { check(it.currentScreen == null) { "J doit refermer le panneau" } }

            setScreen { GameMenuScreen(true) }
            waitTicks(3)
            takeScreenshot("menu-pause")
            onClient { it.currentScreen!!.checkLayout("menu de pause") }
            click("agribot.name")
            onClient { check(it.currentScreen is AgriScreen) { "le bouton du menu de pause doit ouvrir le panneau" } }
            setScreen { null }
        }
    }

    private companion object {
        /** Taille de la fenêtre et taille d'interface, 0 pour la plus grande possible */
        val SIZES = listOf(Triple(640, 480, 2), Triple(854, 480, 2), Triple(1920, 1080, 4), Triple(1920, 1080, 3), Triple(1920, 1080, 2))
        const val MAX_PAGES = 8
    }
}
