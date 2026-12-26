package fr.nix.agribot.core.storage

import fr.nix.agribot.core.config.Secrets
import fr.nix.agribot.core.journal.Journal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Clock

class JsonStoreTest {
    data class Box(val name: String = "vide", val size: Int = 1, val note: String? = null, val tags: Map<String, Int> = emptyMap())

    @TempDir
    lateinit var folder: Path
    private val journal = Journal(Clock.systemUTC())
    private val file get() = folder.resolve("box.json")
    private fun store() = JsonStore(file, Box::class.java, journal, defaults = ::Box)
    private fun secrets() = JsonStore(folder.resolve("secrets.json"), Secrets::class.java, journal, secret = true, defaults = ::Secrets)
    private fun files() = Files.list(folder).use { list -> list.map { it.fileName.toString() }.sorted().toList() }

    @Test
    fun `sans fichier, renvoie les valeurs par defaut sans rien ecrire`() {
        assertEquals(Box(), store().load())
        assertEquals(emptyList<String>(), files())
    }

    @Test
    fun `un fichier illisible est garde de cote et remplace par la derniere sauvegarde`() {
        store().save(Box("première", 3, "note", mapOf("a" to 1)))
        store().load()
        Files.writeString(file, "{ \"name\": ")
        assertEquals(Box("première", 3, "note", mapOf("a" to 1)), store().load())
        assertEquals("{ \"name\": ", Files.readString(folder.resolve("box.json.corrompu")))
        assertTrue(journal.entries.any { it.text.key == "agribot.log.file_restored" })
        // Le fichier est réparé : le prochain lancement se passe bien
        assertEquals("première", store().load().name)
    }

    @Test
    fun `un fichier illisible sans sauvegarde repart de zero`() {
        Files.writeString(file, "[1, 2]")
        assertEquals(Box(), store().load())
        assertTrue(journal.entries.any { it.text.key == "agribot.log.file_reset" })
    }

    @Test
    fun `une valeur du mauvais type ne fait pas perdre les autres`() {
        Files.writeString(file, """{"name": 12, "size": "grand", "note": "gardée", "inconnu": true}""")
        assertEquals(Box("12", 1, "gardée"), store().load())
    }

    @Test
    fun `un fichier secret est reserve a son proprietaire et jamais copie`() {
        secrets().save(Secrets("azerty12", "cle"))
        assertEquals(Secrets("azerty12", "cle"), secrets().load())
        assertEquals(listOf("secrets.json"), files())
        val permissions = PosixFilePermissions.toString(Files.getPosixFilePermissions(folder.resolve("secrets.json")))
        assertEquals("rw-------", permissions)

        Files.writeString(folder.resolve("secrets.json"), "{\"password\": \"azerty12\"")
        assertEquals(Secrets(), secrets().load())
        assertEquals(listOf("secrets.json"), files())
        assertFalse(journal.entries.any { "azerty12" in it.text.toString() }) { journal.entries.toString() }
    }

    @Test
    fun `une valeur secrete refusee n'apparait pas dans le journal`() {
        Files.writeString(folder.resolve("secrets.json"), """{"password": ["azerty12"]}""")
        assertEquals("", secrets().load().password)
        assertTrue(journal.entries.isNotEmpty())
        assertFalse(journal.entries.any { "azerty12" in it.text.toString() }) { journal.entries.toString() }
    }

    @Test
    fun `une ecriture impossible est signalee sans planter`() {
        Files.writeString(folder.resolve("fichier"), "")
        JsonStore(folder.resolve("fichier/box.json"), Box::class.java, journal, defaults = ::Box).save(Box())
        assertEquals("agribot.log.file_error", journal.entries.single().text.key)
    }
}
