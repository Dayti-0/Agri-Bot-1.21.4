package fr.nix.agribot.core

enum class NoticeKind { SUCCESS, INFO, WARNING, ERROR }

/** Montre au joueur un événement important, même quand il ne regarde pas le panneau du mod. */
fun interface Notifier {
    /** @param callPlayer Le joueur est attendu : ajouter un son et faire clignoter la fenêtre */
    fun notify(kind: NoticeKind, title: Msg, text: Msg, callPlayer: Boolean)
}
