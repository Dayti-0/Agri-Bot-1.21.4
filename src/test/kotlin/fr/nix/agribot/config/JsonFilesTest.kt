package fr.nix.agribot.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class JsonFilesTest {
    @TempDir
    lateinit var folder: File

    @Test
    fun `ecrit puis remplace un fichier sans laisser de fichier temporaire`() {
        val file = File(folder, "config/agribot.json")
        JsonFiles.write(file, "un")
        JsonFiles.write(file, "deux")
        assertEquals("deux", file.readText())
        assertEquals(listOf("agribot.json"), file.parentFile.list()!!.toList())
    }

    @Test
    fun `garde une copie d'un fichier illisible`() {
        val file = File(folder, "agribot.json")
        JsonFiles.keepUnreadable(file)
        assertFalse(File(folder, "agribot.json.corrompu").exists())
        file.writeText("{ casse")
        JsonFiles.keepUnreadable(file)
        assertEquals("{ casse", File(folder, "agribot.json.corrompu").readText())
    }
}
