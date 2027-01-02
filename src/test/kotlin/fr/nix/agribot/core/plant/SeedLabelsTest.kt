package fr.nix.agribot.core.plant

import fr.nix.agribot.core.game.Item
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/** Plante reconnue au nom que le serveur a écrit sur une graine. */
class SeedLabelsTest {
    private fun seed(vararg label: String, id: String = "wheat_seeds") = Item(id, 1, label = label.toList())
    private fun plant(id: String) = Plants.all.single { it.id == id }

    @ParameterizedTest
    @CsvSource(
        "Graine de Brocoli, Brocoli",
        "GRAINES DE BROCOLIS, Brocoli",
        "Graine d'oignon, Oignons",
        "Graine d’Ail [x1], Ail",
        "« Cœur du Vide », Coeur du vide",
        "Graines de pomme des tenebres, Pommes des tenebres",
        "Vénus Attrape-Mouche, Venus attrape-mouche",
        "Graine de l'Enfer, Graine de l'enfer",
        "Choux, Chou",
        "Petits pois, Pois",
    )
    fun `reconnait la plante malgre les accents, le pluriel et la ponctuation`(text: String, id: String) {
        assertEquals(id, SeedLabels.plantOf(seed(text))?.id)
    }

    @Test
    fun `chaque plante se reconnait a son propre nom`() {
        for (plant in Plants.all) assertEquals(plant.id, SeedLabels.plantOf(seed("Graine : ${plant.name}"))?.id)
    }

    @Test
    fun `cherche dans la description si le nom ne dit rien`() {
        assertEquals("Chou", SeedLabels.plantOf(seed("Graine rare", "", "Plante : Chou", "Un cousin du Brocoli"))?.id)
    }

    @Test
    fun `dans le doute, ne dit rien`() {
        assertEquals(null, SeedLabels.plantOf(seed()))
        assertEquals(null, SeedLabels.plantOf(seed("Graines de blé")))
        assertEquals(null, SeedLabels.plantOf(seed("Chouette")))
        assertEquals(null, SeedLabels.plantOf(seed("Chou, Brocoli, Laitue...")))
    }

    @Test
    fun `sans nom connu, la nature de la graine suffit comme avant`() {
        val broccoli = plant("Brocoli")
        assertTrue(broccoli.isSeed(seed()))
        assertTrue(broccoli.isSeed(seed("Graine de Station de Croissance")))
        assertTrue(broccoli.isSeed(seed("Graine de Brocoli")))
        assertFalse(broccoli.isSeed(seed("Graine de Chou")))
        assertTrue(plant("Chou").isSeed(seed("Graine de Chou")))
        // Le nom ne suffit pas : un livre sur le brocoli n'est pas une graine
        assertFalse(broccoli.isSeed(seed("Brocoli", id = "book")))
        assertEquals(5, listOf(seed().copy(count = 2), null, seed("Graine de Chou"), seed("Brocoli").copy(count = 3)).countSeeds(broccoli))
    }
}
