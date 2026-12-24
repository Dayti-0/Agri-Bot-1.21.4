package fr.nix.agribot.gametest

import fr.nix.agribot.AgriBotClient
import fr.nix.agribot.config.AgriConfig
import fr.nix.agribot.config.AutoResponseConfig
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.gui.screen.TitleScreen
import net.minecraft.client.gui.widget.ClickableWidget
import net.minecraft.client.gui.widget.TextFieldWidget

/** Adresse ou rien ne repond: les tests ne doivent jamais joindre le vrai serveur */
const val NO_SERVER = "localhost:1"

fun check(condition: Boolean, message: String) {
    if (!condition) throw AssertionError(message)
}

fun <T> checkEquals(expected: T, actual: T, what: String) =
    check(expected == actual, "$what: attendu <$expected>, obtenu <$actual>")

/** Change l'adresse du serveur, en lecture seule dans la configuration */
fun setServerAddress(address: String) {
    val field = AgriConfig::class.java.getDeclaredField("serverAddress")
    field.isAccessible = true
    field.set(AgriBotClient.config, address)
}

/** Remplace la configuration utilisee par le mod */
fun useConfig(config: AgriConfig) {
    val field = AgriBotClient::class.java.getDeclaredField("config")
    field.isAccessible = true
    field.set(null, config)
}

/** Configuration complete avec des valeurs inventees */
fun prepareConfig() {
    setServerAddress(NO_SERVER)
    AgriBotClient.config.apply {
        loginPassword = "mot-de-passe-de-test"
        homeCoffre = "coffre"
        startupDelayMinutes = 0
        setStation(0, "station1")
        save()
    }
    // Sans cle API, l'auto-reponse empeche le bot de demarrer
    AutoResponseConfig.get().enabled = false
}

/** Execute un test puis revient toujours au menu principal (exige par Fabric) */
fun ClientGameTestContext.thenTitleScreen(test: () -> Unit) {
    test()
    setScreen { TitleScreen() }
    waitTicks(2)
}

fun Screen.widgets(): List<ClickableWidget> = children().filterIsInstance<ClickableWidget>().filter { it.visible }

fun Screen.button(label: String): ClickableWidget? = widgets().find { it !is TextFieldWidget && it.message.string == label }

fun Screen.field(name: String): TextFieldWidget =
    children().filterIsInstance<TextFieldWidget>().first { it.message.string == name }

/** Verifie que rien ne se chevauche et que rien ne sort de la fenetre */
fun Screen.checkLayout(where: String) {
    val widgets = widgets()
    fun name(widget: ClickableWidget) = "'${widget.message.string}' (${widget.x},${widget.y} ${widget.width}x${widget.height})"

    for ((index, a) in widgets.withIndex()) {
        check(a.x >= 0 && a.y >= 0 && a.x + a.width <= width && a.y + a.height <= height, "$where ${width}x$height: ${name(a)} sort de l'ecran")
        for (b in widgets.drop(index + 1)) {
            val overlap = a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height
            check(!overlap, "$where ${width}x$height: ${name(a)} chevauche ${name(b)}")
        }
    }
}
