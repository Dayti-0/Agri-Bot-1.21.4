package fr.nix.agribot.ui.panel

import net.fabricmc.loader.api.FabricLoader

/** Versions du mod et de ce qui l'entoure. */
object Versions {
    val mod: String get() = of("agribot")

    /** Une ligne par composant, pour le rapport de diagnostic */
    fun describe(): List<String> = listOf(
        "Mod: $mod",
        "Minecraft: ${of("minecraft")}",
        "Fabric Loader: ${of("fabricloader")}, Fabric API: ${of("fabric-api")}, Kotlin: ${of("fabric-language-kotlin")}",
        "Java: ${System.getProperty("java.version")}",
        "Systeme: ${System.getProperty("os.name")} ${System.getProperty("os.arch")}",
    )

    private fun of(modId: String): String =
        FabricLoader.getInstance().getModContainer(modId).map { it.metadata.version.friendlyString }.orElse("absent")
}
