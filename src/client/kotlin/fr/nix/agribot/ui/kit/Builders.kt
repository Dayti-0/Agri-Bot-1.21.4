package fr.nix.agribot.ui.kit

import net.minecraft.client.gui.widget.ClickableWidget

/** Assemble les blocs d'une page, de haut en bas. */
class BlockList {
    private val blocks = mutableListOf<Block>()

    fun add(block: Block) {
        blocks.add(block)
    }

    fun card(title: String = "", icon: Icon? = null, action: Control? = null, gap: Int = 7, content: BlockList.() -> Unit) =
        add(Card(title, icon, action, column(gap, content)))

    fun paragraph(color: Int = Theme.TEXT_DIM, icon: Icon? = null, iconColor: Int = color, text: () -> String) =
        add(Paragraph(color, icon, iconColor, text))

    /**
     * Un réglage nommé par [key]. L'explication est la traduction de « key.hint », si elle existe.
     * @param width Largeur totale des éléments de droite
     */
    fun setting(key: String, vararg controls: ClickableWidget, width: Int? = null) =
        add(Setting(tr(key), "$key.hint".takeIf(::hasTranslation)?.let { tr(it) }, controls.toList(), width))

    fun buttons(vararg controls: Control) = add(Buttons(controls.toList()))

    internal fun build(gap: Int) = Column(gap, blocks.toList())
}

fun column(gap: Int = 7, content: BlockList.() -> Unit): Column = BlockList().apply(content).build(gap)
