package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.AgriCore
import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.Status
import fr.nix.agribot.core.bot.ManualAction
import fr.nix.agribot.core.config.Mode
import fr.nix.agribot.core.config.SettingsPage
import fr.nix.agribot.core.game.Link
import fr.nix.agribot.core.status
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.ButtonStyle
import fr.nix.agribot.ui.kit.Control
import fr.nix.agribot.ui.kit.Dialog
import fr.nix.agribot.ui.kit.Field
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Painter
import fr.nix.agribot.ui.kit.ScrollArea
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.tr
import net.minecraft.client.gui.DrawContext
import net.minecraft.client.gui.Element
import net.minecraft.client.gui.screen.Screen
import net.minecraft.client.option.KeyBinding
import net.minecraft.text.Text
import org.lwjgl.glfw.GLFW

/** Pages du panneau, dans l'ordre du menu. */
enum class Tab(val icon: Icon, val create: (AgriScreen) -> Page) {
    HOME(Icon.HOME, ::HomePage),
    STATIONS(Icon.STATIONS, ::StationsPage),
    CROP(Icon.CROP, ::CropPage),
    CHESTS(Icon.CHEST, ::ChestsPage),
    CONNECTION(Icon.CONNECTION, ::ConnectionPage),
    AUTO_REPLY(Icon.CHAT, ::AutoReplyPage),
    STATS(Icon.STATS, ::StatsPage),
    JOURNAL(Icon.JOURNAL, ::JournalPage),
    OPTIONS(Icon.SETTINGS, ::OptionsPage);

    val label: String get() = tr("agribot.tab.${name.lowercase()}")

    companion object {
        fun of(page: SettingsPage): Tab = when (page) {
            SettingsPage.STATIONS -> STATIONS
            SettingsPage.CROP -> CROP
            SettingsPage.CONNECTION -> CONNECTION
            SettingsPage.AUTO_REPLY -> AUTO_REPLY
        }
    }
}

/**
 * Le panneau du mod : un menu à gauche, l'état du bot en haut, une page au centre.
 *
 * Les réglages sont enregistrés dès qu'ils changent : il n'y a rien à valider, et rien ne peut être perdu.
 *
 * @param openKey Touche qui ouvre le panneau : elle le ferme aussi
 */
class AgriScreen(val core: AgriCore, private val parent: Screen?, private val openKey: KeyBinding?, tab: Tab = lastTab) :
    Screen(Text.translatable("agribot.name")) {

    private val pages = HashMap<Tab, Page>()
    private val area = ScrollArea()
    private var shownVersion: Any? = null
    private var dialog: Dialog? = null

    var tab: Tab = tab
        private set
    private val page: Page get() = pages.getOrPut(tab) { tab.create(this) }

    /** État du bot, recalculé à chaque tick et non à chaque image */
    var status: Status = core.status()
        private set

    // Cadre du panneau
    private var left = 0
    private var top = 0
    private var panelWidth = 0
    private var panelHeight = 0
    private var menuWidth = 0
    private val isNarrow: Boolean get() = panelWidth < NARROW

    private val startButton = Button({ tr("agribot.button.start") }, Icon.PLAY, ButtonStyle.PRIMARY, enabled = ::canStart) { core.bot.start() }
    private val stopButton = Button({ tr("agribot.button.stop") }, Icon.STOP, ButtonStyle.DANGER) { core.bot.stop() }
    private val closeButton = Button({ tr("agribot.button.close") }, Icon.CROSS, ButtonStyle.QUIET, iconOnly = true) { close() }
    private val tabButtons = Tab.entries.map { TabButton(it, isCurrent = { it == this.tab }, isCompact = { isNarrow }, showLabel = ::showTooltip) { show(it) } }

    override fun init() {
        val margin = if (width < 460 || height < 260) 5 else 14
        panelWidth = minOf(width - 2 * margin, MAX_WIDTH)
        panelHeight = minOf(height - 2 * margin, MAX_HEIGHT)
        left = (width - panelWidth) / 2
        top = (height - panelHeight) / 2
        menuWidth = if (isNarrow) COMPACT_MENU else MENU

        val tabHeight = ((panelHeight - HEADER - 6) / Tab.entries.size).coerceAtMost(TAB_HEIGHT)
        tabButtons.forEachIndexed { index, button ->
            button.setDimensionsAndPosition(menuWidth - 6, tabHeight, left + 3, top + HEADER + 3 + index * tabHeight)
            addDrawableChild(button)
        }
        area.setBounds(left + menuWidth, top + HEADER, panelWidth - menuWidth, panelHeight - HEADER - 1)
        addDrawableChild(area)
        addDrawableChild(startButton)
        addDrawableChild(stopButton)
        addDrawableChild(closeButton)
        if (shownVersion == null) buildPage() else refreshHeader()
    }

    fun show(tab: Tab) {
        if (tab == this.tab) return
        commitFields()
        page.scroll = area.position
        this.tab = tab
        lastTab = tab
        buildPage()
        area.position = page.scroll
    }

    /** Refait la page, par exemple quand une station est ajoutée */
    fun rebuild() = buildPage()

    private fun buildPage() {
        area.show(page.build())
        shownVersion = page.version() ?: Unit
        refreshHeader()
    }

    /** Place le curseur dans un champ de la page */
    fun type(field: Field) {
        focused = area
        area.focused = field
    }

    /** Touche qui ouvre le panneau, telle que le joueur l'a réglée */
    val openKeyName: String get() = openKey?.takeUnless { it.isUnbound }?.boundKeyLocalizedText?.string ?: tr("agribot.about.no_key")

    /** Texte affiché près de la souris, jusqu'à la prochaine image */
    fun showTooltip(text: String) = setTooltip(Text.literal(text))

    /**
     * Demande confirmation avant une action qui ne peut pas être annulée.
     * @param key Les textes sont les traductions de « key.title », « key.text » et « key.confirm »
     */
    fun confirm(key: String, action: () -> Unit) {
        focused = null
        dialog = Dialog(tr("$key.title"), tr("$key.text"), tr("$key.confirm"), action) {
            dialog = null
            focused = null
        }
    }

    private var wasActing = core.bot.isActing

    /** Le bot est arrêté et le joueur est sur le serveur : une action seule est possible */
    val canPerform: Boolean get() = core.settings.mode == Mode.BOT && !core.bot.isRunning && core.isOnServer

    /** Fait faire une seule action au bot, qui a besoin de l'écran */
    fun perform(action: ManualAction) {
        commitFields()
        if (core.bot.perform(action)) backToGame()
    }

    override fun tick() {
        // Le bot se met au travail : lui laisser l'écran
        val isActing = core.bot.isActing
        if (isActing && !wasActing && core.game.link == Link.ONLINE) return backToGame()
        wasActing = isActing

        status = core.status()
        if (tab == Tab.HOME) readReason = core.bot.stopReason
        if ((page.version() ?: Unit) != shownVersion) buildPage()
        refreshHeader()
    }

    val canStart: Boolean get() = core.bot.obstacle == null

    /** L'accueil montre déjà l'état et ses boutons, en plus grand */
    private fun refreshHeader() {
        startButton.visible = tab != Tab.HOME && core.settings.mode == Mode.BOT && !core.bot.isRunning
        stopButton.visible = tab != Tab.HOME && core.bot.isRunning
    }

    // ------------------------------------------------------------------ dessin

    override fun render(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        val dialog = dialog
        // Une question cache le panneau : il ne réagit plus à la souris
        super.render(context, if (dialog == null) mouseX else -1, if (dialog == null) mouseY else -1, delta)
        if (dialog != null) {
            val painter = Painter(context, textRenderer, mouseX, mouseY, delta)
            painter.inFront { dialog.draw(painter, width, height) }
        }
    }

    override fun renderBackground(context: DrawContext, mouseX: Int, mouseY: Int, delta: Float) {
        super.renderBackground(context, mouseX, mouseY, delta)
        val p = Painter(context, textRenderer, mouseX, mouseY, delta)
        p.box(left - 1, top - 1, panelWidth + 2, panelHeight + 2, Theme.PANEL, Theme.CARD_BORDER)
        p.rect(left, top, panelWidth, HEADER, Theme.SIDEBAR)
        p.rect(left, top + HEADER, menuWidth, panelHeight - HEADER, Theme.SIDEBAR)
        p.rect(left, top + HEADER - 1, panelWidth, 1, Theme.CARD_BORDER)
        p.rect(left + menuWidth - 1, top + HEADER, 1, panelHeight - HEADER, Theme.CARD_BORDER)
        drawHeader(p)
    }

    private fun drawHeader(p: Painter) {
        val middle = top + (HEADER - 8) / 2
        p.icon(Icon.CROP, left + 9, middle - 1, Theme.GREEN)
        p.text(tr("agribot.name"), left + 23, middle, Theme.TEXT)

        var right = left + panelWidth - 4
        for (button in listOf<Control>(closeButton, startButton, stopButton)) {
            button.refresh()
            if (!button.visible) continue
            val wanted = button.preferredWidth(p)
            right -= wanted
            button.setDimensionsAndPosition(wanted, Control.HEIGHT, right, top + (HEADER - Control.HEIGHT) / 2)
            right -= 4
        }

        if (tab == Tab.HOME) return
        val pillLeft = left + maxOf(menuWidth, 23 + p.width(tr("agribot.name")) + 8) + 8
        val color = Theme.of(status.tone)
        p.box(pillLeft, middle + 1, 6, 6, color)
        p.text(p.flow.clip(statusLine(status), right - pillLeft - 14), pillLeft + 11, middle, color)
    }

    private fun statusLine(status: Status): String {
        val until = status.until ?: return status.title.tr()
        return tr("agribot.status.with_time", status.title, TimeText.countdown((until - core.clock.millis()) / 1000))
    }

    // ------------------------------------------------------------ souris et clavier

    override fun children(): List<Element> = dialog?.widgets ?: super.children()

    override fun setFocused(focused: Element?) {
        // Le jeu active ce qui vient d'être cliqué, même si ce clic a ouvert ou fermé une question : ce bouton n'est plus à l'écran
        if (focused != null && focused !in children()) return
        // Réactiver la zone déjà active retirerait le curseur du champ où le joueur vient de cliquer
        if (focused !== this.focused) super.setFocused(focused)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        // Cliquer ailleurs termine la frappe, avant l'effet du clic : « Démarrer » voit le bon mot de passe
        val typing = area.focused as? Field
        if (typing != null && !typing.isMouseOver(mouseX, mouseY)) area.focused = null
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (dialog != null && keyCode == GLFW.GLFW_KEY_ESCAPE) {
            dialog = null
            focused = null
            return true
        }
        if (super.keyPressed(keyCode, scanCode, modifiers)) return true
        if (area.focused is Field && focused == area) return false
        if (dialog == null && openKey?.matchesKey(keyCode, scanCode) == true) {
            close()
            return true
        }
        return focused != area && dialog == null && area.keyPressed(keyCode, scanCode, modifiers)
    }

    private fun commitFields() = area.fields.forEach { it.commit() }

    override fun close() {
        client?.setScreen(parent)
    }

    /** Ferme aussi l'écran d'où vient le panneau, comme le menu de pause */
    private fun backToGame() {
        client?.setScreen(null)
    }

    /** Pourquoi le bot s'est arrêté, si l'accueil l'a montré */
    private var readReason: Msg? = null

    override fun removed() {
        commitFields()
        // Lue ici, cette raison n'a plus à rester affichée en jeu
        if (readReason != null && core.bot.stopReason === readReason) core.bot.forgetStopReason()
    }

    /** Le jeu continue pendant que le panneau est ouvert */
    override fun shouldPause(): Boolean = false

    companion object {
        /** Dernière page ouverte : le panneau se rouvre au même endroit */
        var lastTab = Tab.HOME
            private set

        private const val MAX_WIDTH = 600
        private const val MAX_HEIGHT = 400
        private const val NARROW = 360
        private const val HEADER = 26
        private const val MENU = 88
        private const val COMPACT_MENU = 26
        private const val TAB_HEIGHT = 21
    }
}

/** Bouton du menu de gauche. Sans la place pour son nom, il le montre au survol. */
private class TabButton(
    private val tab: Tab,
    private val isCurrent: () -> Boolean,
    private val isCompact: () -> Boolean,
    private val showLabel: (String) -> Unit,
    private val open: () -> Unit,
) : Control({ tab.label }) {

    override fun preferredWidth(painter: Painter): Int = 0

    override fun onPress() = open()

    override fun draw(p: Painter) {
        refresh()
        val isCurrent = isCurrent()
        if (isCurrent) {
            p.box(x, y + 1, width, height - 2, Theme.RAISED)
            p.rect(x, y + 4, 2, height - 8, Theme.GREEN)
        } else if (isLit) {
            p.box(x, y + 1, width, height - 2, Theme.CARD)
        }
        val color = if (isCurrent || isLit) Theme.TEXT else Theme.TEXT_DIM
        val iconColor = if (isCurrent) Theme.GREEN else color
        p.icon(tab.icon, x + 6, y + (height - Icon.SIZE) / 2, iconColor)
        if (!isCompact()) p.text(tab.label, x + 20, y + (height - 8) / 2, color) else if (isLit) showLabel(tab.label)
    }
}
