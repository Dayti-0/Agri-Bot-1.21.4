package fr.nix.agribot.ui.kit

import net.minecraft.util.Identifier

/** Icônes blanches de 9 pixels, teintées à l'affichage. Un pack de ressources peut les remplacer. */
enum class Icon {
    PLAY, STOP, PAUSE, SKIP, REFRESH,
    HOME, STATIONS, CROP, CHEST, CONNECTION, CHAT, STATS, JOURNAL, SETTINGS,
    CLOCK, WATER, SEEDS, COIN, BELL, MOVE,
    CHECK, CROSS, WARNING, INFO, PLUS, MINUS, UP, DOWN, LEFT, RIGHT,
    TRASH, SHOW, HIDE, FOLDER, COPY;

    val sprite: Identifier = Identifier.of("agribot", "icon/${name.lowercase()}")

    companion object {
        const val SIZE = 9
    }
}
