package fr.nix.agribot.ui.panel

import fr.nix.agribot.core.chat.AutoReply
import fr.nix.agribot.core.config.AutoReplySettings
import fr.nix.agribot.core.config.Settings
import fr.nix.agribot.core.time.TimeText
import fr.nix.agribot.ui.kit.BlockList
import fr.nix.agribot.ui.kit.Button
import fr.nix.agribot.ui.kit.Field
import fr.nix.agribot.ui.kit.Icon
import fr.nix.agribot.ui.kit.Theme
import fr.nix.agribot.ui.kit.column
import fr.nix.agribot.ui.kit.tr
import java.util.concurrent.CompletableFuture

/** Réponses automatiques dans le chat, et un banc d'essai qui n'envoie rien au serveur. */
class AutoReplyPage(panel: AgriScreen) : Page(panel) {
    private var author = "Steve"
    private var message = ""
    private var preview: CompletableFuture<AutoReply.Preview>? = null

    override fun build() = column {
        card(tr("agribot.auto_reply"), Icon.CHAT) {
            paragraph { tr("agribot.auto_reply.hint") }
            paragraph(Theme.AMBER, Icon.INFO) { tr("agribot.auto_reply.privacy") }
            setting("agribot.auto_reply.enabled", toggle("agribot.auto_reply.enabled", { it.autoReply.enabled }) { reply { copy(enabled = it) } })
            val key = keyField()
            setting("agribot.auto_reply.key", key, revealButton(key), width = 150)
            setting("agribot.auto_reply.mark", toggle("agribot.auto_reply.mark", { it.autoReply.mark }) { reply { copy(mark = it) } })
            setting("agribot.auto_reply.window", numberField("agribot.auto_reply.window", 0..3600, { it.autoReply.windowSeconds }) { reply { copy(windowSeconds = it) } }, width = 60)
            setting("agribot.auto_reply.username", textField("agribot.auto_reply.username", { it.autoReply.username }, 16, core.game.playerName) { reply { copy(username = it) } })
            setting("agribot.auto_reply.damn_friends", textField("agribot.auto_reply.damn_friends", { it.autoReply.damnFriends.joinToString(", ") }, 200) { reply { copy(damnFriends = names(it)) } }, width = 130)
            paragraph(Theme.GREEN) {
                val seconds = core.autoReply.secondsLeft
                if (seconds > 0) tr("agribot.auto_reply.listening", TimeText.countdown(seconds.toLong())) else ""
            }
        }
        tryOut()
    }

    private fun Settings.reply(change: AutoReplySettings.() -> AutoReplySettings) = copy(autoReply = autoReply.change())

    private fun names(text: String) = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun keyField() = Field(tr("agribot.auto_reply.key"), { core.secrets.mistralApiKey }, 200, tr("agribot.auto_reply.key.empty"), isSecret = true) { text ->
        core.save(settings, core.secrets.copy(mistralApiKey = text.trim()))
        true
    }

    private fun BlockList.tryOut() = card(tr("agribot.try"), Icon.SHOW) {
        paragraph { tr("agribot.try.hint") }
        setting("agribot.try.author", Field(tr("agribot.try.author"), { author }, 16) { text ->
            text.isNotBlank().also { isValid -> if (isValid) author = text.trim() }
        })
        setting("agribot.try.message", Field(tr("agribot.try.message"), { message }, 200, tr("agribot.try.message.example", core.game.playerName)) { text ->
            message = text.trim()
            true
        }, width = 190)
        buttons(Button({ tr("agribot.button.try") }, Icon.PLAY, enabled = { preview?.isDone != false }) {
            if (message.isNotEmpty()) preview = core.autoReply.preview(author, message)
        })
        paragraph(Theme.TEXT) { result() }
    }

    private fun result(): String {
        val preview = preview ?: return ""
        val result = preview.getNow(null) ?: return tr("agribot.try.waiting")
        return listOfNotNull(
            result.explanation.tr(),
            result.category?.let { tr("agribot.try.category", tr("agribot.category.${it.name.lowercase()}")) },
            result.reply?.let { tr("agribot.try.reply", if (settings.autoReply.mark) "${AutoReply.MARK} $it" else it) },
        ).joinToString("\n")
    }
}
