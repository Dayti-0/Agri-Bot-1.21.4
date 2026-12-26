package fr.nix.agribot.ui.kit

import net.minecraft.client.gui.widget.ClickableWidget

/** Question posée par-dessus le panneau, avant une action qui ne peut pas être annulée. */
class Dialog(title: String, text: String, confirmLabel: String, confirm: () -> Unit, close: () -> Unit) {
    private val content = column(10) {
        paragraph(Theme.TEXT_DIM) { text }
        buttons(
            Button({ confirmLabel }, style = ButtonStyle.DANGER) {
                close()
                confirm()
            },
            Button({ tr("agribot.button.cancel") }) { close() },
        )
    }
    private val card = Card(title, Icon.WARNING, null, content, Theme.AMBER)

    val widgets: List<ClickableWidget> get() = card.widgets

    fun draw(p: Painter, screenWidth: Int, screenHeight: Int) {
        p.rect(0, 0, screenWidth, screenHeight, Theme.SHADE)
        val width = minOf(WIDTH, screenWidth - 20)
        // La hauteur n'est connue qu'après une première mise en page
        val height = card.place(p, 0, 0, width)
        card.place(p, (screenWidth - width) / 2, (screenHeight - height) / 2, width)
        card.draw(p)
    }

    private companion object {
        const val WIDTH = 240
    }
}
