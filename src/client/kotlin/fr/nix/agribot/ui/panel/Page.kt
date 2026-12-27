package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.Block
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.Choice
import fr.nix.agribot.ui.kit.Field
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Toggle
import fr.nix.agribot.ui.kit.tooltip
import fr.nix.agribot.ui.kit.tr

/** Une page du panneau. Chaque réglage modifié est appliqué et enregistré aussitôt. */
abstract class Page(protected val panel: AgriScreen) {
    protected val core: AgriCore get() = panel.core
    protected val settings: Settings get() = core.settings

    /** Position de défilement, gardée quand le joueur change de page */
    var scroll = 0f

    abstract fun build(): Block

    /** La page est reconstruite quand cette valeur change */
    open fun version(): Any? = null

    protected fun edit(change: (Settings) -> Settings) = core.save(change(settings))

    protected fun toggle(key: String, value: (Settings) -> Boolean, change: Settings.(Boolean) -> Settings) =
        Toggle({ tr(key) }, { value(settings) }) { on -> edit { it.change(on) } }

    protected fun textField(key: String, value: (Settings) -> String, maxLength: Int = 64, placeholder: String = "", change: Settings.(String) -> Settings) =
        Field(tr(key), { value(settings) }, maxLength, placeholder) { text ->
            edit { it.change(text.trim()) }
            true
        }

    /** Nom de home : un seul mot, ou rien pour désactiver la fonction */
    protected fun homeField(key: String, value: (Settings) -> String, change: Settings.(String) -> Settings) =
        Field(tr(key), { value(settings) }, 32, tr("agribot.field.none")) { text ->
            val name = homeName(text)
            if (name != null) edit { it.change(name) }
            name != null
        }

    /** Nom de home tapé par le joueur, avec ou sans la commande. @return null s'il y a plusieurs mots */
    protected fun homeName(text: String): String? = text.trim().removePrefix("/home ").trim().takeIf { name -> name.none { it.isWhitespace() } }

    protected fun numberField(key: String, range: IntRange, value: (Settings) -> Int, change: Settings.(Int) -> Settings) =
        Field(tr(key), { value(settings).toString() }, 6) { text ->
            val number = text.trim().toIntOrNull()?.takeIf { it in range }
            if (number != null) edit { it.change(number) }
            number != null
        }.tooltip(tr("agribot.field.range", range.first, range.last))

    protected fun clockField(key: String, value: (Settings) -> Int, change: Settings.(Int) -> Settings) =
        Field(tr(key), { TimeText.clock(value(settings)) }, 5) { text ->
            val minute = TimeText.parseClock(text)
            if (minute != null) edit { it.change(minute) }
            minute != null
        }.tooltip(tr("agribot.field.clock"))

    protected fun <T> choice(key: String, options: List<T>, value: (Settings) -> T, nameOf: (T) -> String, change: Settings.(T) -> Settings) =
        Choice({ tr("agribot.field.value", tr(key), nameOf(value(settings))) }, options, { value(settings) }, nameOf = nameOf) { choice -> edit { it.change(choice) } }

    /** Bouton qui montre ou cache le contenu d'un champ secret */
    protected fun revealButton(field: Field) =
        Button({ tr("agribot.button.reveal") }, { if (field.isRevealed) Icon.HIDE else Icon.SHOW }, iconOnly = true) { field.isRevealed = !field.isRevealed }
}
