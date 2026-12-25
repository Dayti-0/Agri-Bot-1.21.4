package fr.nix.agribot.core.journal

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Journal du mod sur le disque. Quand il devient trop gros, il est renommé en .1 et un nouveau commence :
 * il n'occupe jamais plus de deux fois [maxBytes].
 */
class JournalFile(private val file: Path, private val zone: ZoneId, private val maxBytes: Long = 512 * 1024) {
    private val format = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private var broken = false

    @Synchronized
    fun append(time: Instant, level: Level, text: String) {
        if (broken) return
        val line = "${format.format(time.atZone(zone))} [$level] ${text.replace('\n', ' ')}\n"
        try {
            Files.createDirectories(file.parent)
            if (Files.exists(file) && Files.size(file) + line.length > maxBytes) {
                Files.move(file, file.resolveSibling("${file.fileName}.1"), REPLACE_EXISTING)
            }
            Files.writeString(file, line, CREATE, APPEND)
        } catch (_: IOException) {
            // Disque plein ou dossier protégé : le journal du jeu garde les lignes, inutile d'insister à chaque fois
            broken = true
        }
    }
}
