package fr.nix.agribot.core.journal

import fr.nix.agribot.core.Msg
import fr.nix.agribot.core.msg
import java.time.Clock
import java.time.Instant

enum class Level { INFO, WARN, ERROR }

data class JournalEntry(val time: Instant, val level: Level, val text: Msg)

/**
 * Ce que le mod a fait et pourquoi, dans l'ordre. Les dernières lignes sont lisibles dans le jeu,
 * et chaque ligne part aussi vers les fichiers de journal.
 *
 * Utilisable depuis n'importe quel thread.
 */
class Journal(private val clock: Clock, private val capacity: Int = 400) {
    private val lines = ArrayDeque<JournalEntry>()

    /** Appelé pour chaque nouvelle ligne : écriture dans les fichiers de journal */
    @Volatile
    var sink: (JournalEntry) -> Unit = {}

    /** Augmente à chaque nouvelle ligne : permet à un écran de savoir s'il doit se mettre à jour */
    @Volatile
    var revision: Int = 0
        private set

    /** Copie des dernières lignes, de la plus ancienne à la plus récente */
    val entries: List<JournalEntry>
        get() = synchronized(lines) { lines.toList() }

    fun info(key: String, vararg args: Any) = add(Level.INFO, msg(key, *args))
    fun warn(key: String, vararg args: Any) = add(Level.WARN, msg(key, *args))
    fun error(key: String, vararg args: Any) = add(Level.ERROR, msg(key, *args))

    fun add(level: Level, text: Msg) {
        val entry = JournalEntry(clock.instant(), level, text)
        synchronized(lines) {
            if (lines.size == capacity) lines.removeFirst()
            lines.addLast(entry)
            revision++
        }
        sink(entry)
    }

    fun clear() = synchronized(lines) {
        lines.clear()
        revision++
    }
}
