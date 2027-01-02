package fr.nix.agribot.gametest

import fr.nix.agribot.AgriBotClient
import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.config.ServerSettings
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.journal.diagnostic
import fr.nix.agribot.ui.kit.ScrollArea
import fr.nix.agribot.ui.kit.tr
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.screen.TitleScreen
import net.minecraft.client.gui.widget.ClickableWidget
import net.minecraft.client.gui.widget.TextFieldWidget
import net.minecraft.client.option.KeyBinding
import net.minecraft.client.util.InputUtil
import org.lwjgl.glfw.GLFW

/** Adresse où rien ne répond : les tests ne doivent jamais joindre le vrai serveur */
const val NO_SERVER = "localhost:1"

const val PASSWORD = "mot-de-passe-de-test"

/** Le mod tel qu'il tourne dans le client testé */
val core: AgriCore get() = AgriBotClient.core

fun check(condition: Boolean, message: () -> String) {
    if (!condition) throw AssertionError(message())
}

fun <T> checkEquals(expected: T, actual: T, what: String) = check(expected == actual) { "$what : attendu <$expected>, obtenu <$actual>" }

/** Agit sur le thread du jeu et attend le résultat */
fun <T> ClientGameTestContext.onClient(action: (MinecraftClient) -> T): T = computeOnClient<T, RuntimeException> { action(it) }

private val failures = mutableListOf<String>()

/**
 * Déroule un test. S'il échoue, l'état du mod et une capture disent ce qui se passait, et les suivants sont joués quand même :
 * lancer le jeu est long, autant tout apprendre en une fois.
 */
fun ClientGameTestContext.scenario(name: String, test: () -> Unit) {
    println("=== $name")
    try {
        test()
    } catch (e: Throwable) {
        println("ECHEC $name")
        e.printStackTrace()
        failures.add("$name : ${e.message}")
        println(onClient { core.diagnostic(emptyList(), Msg::tr) })
        takeScreenshot("echec-$name")
        onClient {
            core.bot.stop()
            core.game.releaseKeys()
            core.game.disconnect()
        }
        waitTicks(2)
    }
    onClient { core.bot.stop() }
}

/** Termine au menu principal, comme l'exige Fabric, et dit quels tests ont échoué */
fun ClientGameTestContext.endOfScenarios() {
    setScreen { TitleScreen() }
    waitTicks(2)
    check(failures.isEmpty()) { "Tests en échec :\n${failures.joinToString("\n")}" }
}

/** Donne une touche à une commande du mod, comme le joueur le ferait dans les options du jeu */
fun bindKey(client: MinecraftClient, command: String, code: Int) {
    client.options.allKeys.first { it.translationKey == "agribot.key.$command" }.setBoundKey(InputUtil.Type.KEYSYM.createFromCode(code))
    KeyBinding.updateKeysByCode()
}

/** Repart de réglages neufs, qui ne mènent à aucun serveur */
fun resetMod(change: (Settings) -> Settings = { it }) {
    core.bot.stop()
    core.save(change(Settings(server = ServerSettings(address = NO_SERVER))), Secrets(password = PASSWORD))
    core.ledger.forgetStations()
    core.stats.reset()
}

fun ClientGameTestContext.useLanguage(code: String) {
    onClient {
        it.languageManager.language = code
        it.options.language = code
        it.reloadResources()
    }
    waitFor({ it.overlay == null }, 2400)
}

/** @param scale Taille d'interface, 0 pour la plus grande possible */
fun ClientGameTestContext.resize(width: Int, height: Int, scale: Int) {
    input.resizeWindow(width, height)
    onClient {
        it.options.guiScale.value = scale
        it.onResolutionChanged()
    }
    waitTicks(2)
}

// ------------------------------------------------------------ éléments des écrans

fun Screen.scrollArea(): ScrollArea? = children().filterIsInstance<ScrollArea>().firstOrNull()

/** Tout ce qui est cliquable, y compris dans la zone qui défile */
fun Screen.widgets(): List<ClickableWidget> =
    children().flatMap { if (it is ScrollArea) it.children() else listOf(it) }.filterIsInstance<ClickableWidget>().filter { it.visible }

fun Screen.button(label: String): ClickableWidget? = widgets().find { it !is TextFieldWidget && it.message.string == label }

fun Screen.field(label: String): TextFieldWidget? = widgets().filterIsInstance<TextFieldWidget>().find { it.message.string == label }

/** Ce qui est visible dans la zone qui défile, même en partie */
fun Screen.shownWidgets(): List<ClickableWidget> {
    val area = scrollArea() ?: return emptyList()
    val view = area.getNavigationFocus()
    return widgets().filter { it in area.children() && it.bottom > view.top + 2 && it.y < view.bottom - 2 }
}

/** Élément actif de la zone qui défile */
fun Screen.focusedWidget(): ClickableWidget? = scrollArea()?.focused as? ClickableWidget

/** Clique avec la souris sur le bouton qui porte ce texte */
fun ClientGameTestContext.click(key: String) = clickOn(key) { it.button(tr(key)) }

private fun MinecraftClient.find(what: String, find: (Screen) -> ClickableWidget?): Pair<Screen, ClickableWidget> {
    val screen = currentScreen ?: throw AssertionError("$what : aucun écran ouvert")
    return screen to (find(screen) ?: throw AssertionError("$what absent de ${screen.widgets().map { it.message.string }}"))
}

/** Clique avec la souris au milieu d'un élément, en le faisant défiler jusqu'à l'écran s'il le faut */
fun ClientGameTestContext.clickOn(what: String, find: (Screen) -> ClickableWidget?) {
    onClient { client ->
        val (screen, widget) = client.find(what, find)
        val area = screen.scrollArea()?.takeIf { widget in it.children() } ?: return@onClient
        area.position += widget.y - area.getNavigationFocus().top - 30
    }
    waitTicks(2)
    clickInPlace(what, find)
}

/** Clique au milieu de ce qu'on voit d'un élément, sans faire défiler la page */
fun ClientGameTestContext.clickInPlace(what: String, find: (Screen) -> ClickableWidget?) {
    val (x, y) = onClient { client ->
        val (screen, widget) = client.find(what, find)
        val view = screen.scrollArea()?.takeIf { widget in it.children() }?.getNavigationFocus()
        val top = maxOf(widget.y, view?.top ?: 0)
        val bottom = minOf(widget.bottom, view?.bottom ?: screen.height)
        check(bottom > top) { "$what est hors de vue" }
        val scale = client.window.scaleFactor
        (widget.x + widget.width / 2) * scale to (top + bottom) / 2 * scale
    }
    input.setCursorPos(x, y)
    waitTick()
    input.pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT)
    waitTicks(2)
}

/** Remplace le contenu d'un champ, au clavier. @param args Valeurs du texte qui nomme le champ */
fun ClientGameTestContext.type(key: String, text: String, vararg args: Any) {
    clickOn(key) { it.field(tr(key, *args)) }
    input.holdControl()
    input.pressKey(GLFW.GLFW_KEY_A)
    input.releaseControl()
    input.typeChars(text)
    waitTick()
}

/** Vérifie que rien ne se chevauche, que rien ne sort de l'écran et que tout est traduit */
fun Screen.checkLayout(where: String) {
    fun name(widget: ClickableWidget) = "'${widget.message.string}' (${widget.x},${widget.y} ${widget.width}x${widget.height})"
    val area = scrollArea()
    val inside = widgets().filter { area != null && it in area.children() }
    val outside = widgets() - inside.toSet()

    for (widget in inside + outside) {
        check(widget.width > 0 && widget.height > 0) { "$where : ${name(widget)} est invisible" }
        check(widget.x >= 0 && widget.right <= width) { "$where : ${name(widget)} sort de l'écran" }
        check(!widget.message.string.startsWith("agribot.")) { "$where : ${name(widget)} n'est pas traduit" }
    }
    // Ce qui défile peut dépasser en haut et en bas, pas les autres
    outside.forEach { check(it.y >= 0 && it.bottom <= height) { "$where : ${name(it)} sort de l'écran" } }
    for (group in listOf(inside, outside)) for ((index, a) in group.withIndex()) for (b in group.drop(index + 1)) {
        val overlap = a.x < b.right && b.x < a.right && a.y < b.bottom && b.y < a.bottom
        check(!overlap) { "$where : ${name(a)} chevauche ${name(b)}" }
    }
}
