package fr.nix.agribot.gui

import net.minecraft.client.font.TextRenderer
import net.minecraft.client.gui.widget.ButtonWidget
import net.minecraft.client.gui.widget.TextFieldWidget
import net.minecraft.text.OrderedText
import net.minecraft.text.Style
import net.minecraft.text.Text

/**
 * Cree les champs de texte d'un ecran et retient ce qui est tape:
 * rien n'est perdu quand la fenetre change de taille ou au retour d'un autre ecran.
 */
class ScreenFields {
    private val drafts = mutableMapOf<String, String>()
    private val shownSecrets = mutableSetOf<String>()

    /**
     * Cree un champ de texte.
     * @param name Nom du champ, unique dans l'ecran
     * @param saved Valeur enregistree, utilisee tant que rien n'a ete tape
     */
    fun create(
        textRenderer: TextRenderer, name: String,
        x: Int, y: Int, width: Int,
        saved: String, maxLength: Int
    ): TextFieldWidget {
        val field = TextFieldWidget(textRenderer, x, y, width, 20, Text.literal(name))
        // La longueur doit etre reglee avant le texte, sinon il est coupe a 32 caracteres
        field.setMaxLength(maxOf(maxLength, saved.length))
        field.text = drafts[name] ?: saved
        field.setCursorToStart(false)
        field.setChangedListener { drafts[name] = it }
        return field
    }

    /**
     * Cache le contenu d'un champ (mot de passe, cle) derriere des etoiles.
     * @return Le bouton Voir / Cacher, a droite du champ
     */
    fun hide(field: TextFieldWidget): ButtonWidget {
        val name = field.message.string
        field.setRenderTextProvider { text, _ ->
            OrderedText.styledForwardsVisitedString(if (name in shownSecrets) text else "*".repeat(text.length), Style.EMPTY)
        }

        fun label() = Text.literal(if (name in shownSecrets) "Cacher" else "Voir")
        return ButtonWidget.builder(label()) { button ->
            if (!shownSecrets.remove(name)) shownSecrets.add(name)
            button.message = label()
        }.dimensions(field.x + field.width + 5, field.y, 45, 20).build()
    }
}
