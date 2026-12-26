package fr.nix.agribot.ui.kit

import fr.nix.agribot.core.Msg
import net.minecraft.client.resource.language.I18n

/** Texte d'une clé des fichiers de langue. Les valeurs peuvent être des [Msg], traduits à leur tour. */
fun tr(key: String, vararg args: Any): String =
    I18n.translate(key, *Array(args.size) { index -> args[index].let { if (it is Msg) it.tr() else it } })

fun Msg.tr(): String = tr(key, *args.toTypedArray())

fun hasTranslation(key: String): Boolean = I18n.hasTranslation(key)
