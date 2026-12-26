package fr.nix.agribot.core.text

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

class TextTest {
    private val flow = TextFlow { it.length }

    @Test
    fun `coupe entre les mots`() {
        assertEquals(listOf("un deux", "trois"), flow.wrap("un deux trois", 8))
        assertEquals(listOf("un", "deux"), flow.wrap("un\ndeux", 20))
        assertEquals(listOf("anti", "cons", "titu", "tion"), flow.wrap("anticonstitution", 4))
        assertEquals(listOf(""), flow.wrap("", 10))
    }

    @Test
    fun `aucune ligne ne depasse et aucun mot n'est perdu`() {
        val text = "Le bot attend que toutes les stations soient prêtes, puis il se reconnecte automatiquement."
        for (width in 1..100) {
            val lines = flow.wrap(text, width)
            assertTrue(lines.all { it.length <= width }) { "$width : $lines" }
            assertEquals(text.filterNot { it == ' ' }, lines.joinToString("").filterNot { it == ' ' })
        }
    }

    @Test
    fun `une ligne ne commence jamais par un signe de ponctuation`() {
        assertEquals(listOf("tout est", "prêt ? Oui"), flow.wrap("tout est prêt ? Oui", 13))
        assertEquals(listOf("il dit", "« salut »,", "puis part"), flow.wrap("il dit « salut », puis part", 10))
        assertEquals(listOf("profit de", "12 $ par", "jour"), flow.wrap("profit de 12 $ par jour", 9))
    }

    @Test
    fun `raccourcit avec des points de suspension`() {
        assertEquals("station", flow.clip("station", 7))
        assertEquals("stati…", flow.clip("station", 6))
        assertEquals("ma…", flow.clip("ma station", 4))
        assertEquals("", flow.clip("station", 1))
    }

    @Test
    fun `nombres lisibles, dans toutes les langues`() {
        val language = Locale.getDefault()
        try {
            for (locale in listOf(Locale.FRANCE, Locale.US, Locale.of("ar"))) {
                Locale.setDefault(locale)
                assertEquals("1 234 567", Numbers.format(1_234_567))
                assertEquals("1 234,5", Numbers.format(1234.5))
                assertEquals("-12 000", Numbers.format(-12000.0))
                assertEquals("0", Numbers.format(-0.01))
                assertEquals("112,5", Numbers.format(112.5))
            }
        } finally {
            Locale.setDefault(language)
        }
    }

    @Test
    fun `montants courts`() {
        assertEquals("9 999", Numbers.short(9999.0))
        assertEquals("12,4 k", Numbers.short(12_400.0))
        assertEquals("-12,4 k", Numbers.short(-12_400.0))
        assertEquals("3,25 M", Numbers.short(3_250_000.0))
        assertEquals("1 M", Numbers.short(999_960.0))
    }

    @Test
    fun `montants tapes au clavier`() {
        assertEquals(1234.5, Numbers.parse("1 234,5"))
        assertEquals(1234.5, Numbers.parse("1234.5"))
        for (text in listOf("", "abc", "-5", "NaN", "Infinity")) assertNull(Numbers.parse(text), text)
    }
}
