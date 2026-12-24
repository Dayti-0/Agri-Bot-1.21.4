package fr.nix.agribot.config

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Ecriture sure des fichiers de configuration.
 */
object JsonFiles {
    /**
     * Ecrit le fichier en entier dans un fichier temporaire, puis prend sa place.
     * Si le jeu est coupe pendant l'ecriture, l'ancien fichier reste intact.
     */
    fun write(file: File, json: String) {
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(json)
        try {
            Files.move(
                temporary.toPath(), file.toPath(),
                StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE
            )
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /**
     * Garde une copie d'un fichier illisible (nom.json.corrompu) avant qu'il soit remplace.
     */
    fun keepUnreadable(file: File) {
        if (file.exists()) {
            file.copyTo(File(file.parentFile, "${file.name}.corrompu"), overwrite = true)
        }
    }
}
