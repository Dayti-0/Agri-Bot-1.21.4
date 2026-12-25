package fr.nix.agribot.core.bot

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TickScriptTest {
    private val steps = mutableListOf<String>()

    @Test
    fun `avance d'un pas par tick`() {
        val script = TickScript()
        script.start {
            repeat(3) {
                steps += "pas $it"
                script.nextTick()
            }
            steps += "fin"
        }
        assertEquals(emptyList<String>(), steps)
        script.tick()
        assertEquals(listOf("pas 0"), steps)
        repeat(3) { script.tick() }
        assertEquals("fin", steps.last())
        assertFalse(script.isRunning)
        script.tick()
        assertEquals(4, steps.size)
    }

    @Test
    fun `l'arret execute les blocs finally, meme s'ils essaient d'attendre`() {
        val script = TickScript()
        script.start {
            try {
                while (true) script.nextTick()
            } finally {
                steps += "touches relâchées"
                script.nextTick()
                steps += "jamais"
            }
        }
        script.tick()
        script.stop()
        script.tick()
        assertEquals(listOf("touches relâchées"), steps)
        assertFalse(script.isRunning)
    }

    @Test
    fun `l'arret ne peut pas etre attrape par un catch d'exception`() {
        val script = TickScript()
        script.start {
            while (true) {
                try {
                    script.nextTick()
                } catch (_: Exception) {
                    steps += "attrapé"
                }
            }
        }
        script.tick()
        script.stop()
        assertEquals(emptyList<String>(), steps)
        assertFalse(script.isRunning)
    }

    @Test
    fun `une erreur du programme ressort une seule fois`() {
        val script = TickScript()
        script.start {
            script.nextTick()
            error("panne")
        }
        script.tick()
        assertThrows(IllegalStateException::class.java) { script.tick() }
        assertFalse(script.isRunning)
        script.tick()
    }

    @Test
    fun `un nouveau programme remplace l'ancien`() {
        val script = TickScript()
        script.start { try { script.nextTick() } finally { steps += "ancien fini" } }
        script.tick()
        script.start { steps += "nouveau" }
        assertTrue(script.isRunning)
        script.tick()
        assertEquals(listOf("ancien fini", "nouveau"), steps)
    }
}
