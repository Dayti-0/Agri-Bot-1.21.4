package fr.nix.agribot.core.storage

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermissions

/** Écriture sûre des fichiers du mod. */
object SafeFiles {
    private val OWNER_ONLY = PosixFilePermissions.fromString("rw-------")

    /**
     * Écrit tout le texte dans un fichier temporaire, qui prend ensuite la place de l'ancien.
     * Si le jeu est coupé pendant l'écriture, l'ancien fichier reste intact.
     *
     * @param secret Réserver le fichier à son propriétaire, là où le système le permet
     */
    @Throws(IOException::class)
    fun write(file: Path, text: String, secret: Boolean = false) {
        Files.createDirectories(file.parent)
        val temporary = file.resolveSibling("${file.fileName}.tmp")
        Files.deleteIfExists(temporary)
        if (secret && supportsPosix(file.parent)) {
            Files.createFile(temporary, PosixFilePermissions.asFileAttribute(OWNER_ONLY))
        }
        Files.writeString(temporary, text)
        try {
            Files.move(temporary, file, REPLACE_EXISTING, ATOMIC_MOVE)
        } catch (_: IOException) {
            // Refusé par certains disques, ou par un antivirus qui tient l'ancien fichier
            Files.move(temporary, file, REPLACE_EXISTING)
        }
    }

    private fun supportsPosix(folder: Path): Boolean = Files.getFileStore(folder).supportsFileAttributeView("posix")
}
