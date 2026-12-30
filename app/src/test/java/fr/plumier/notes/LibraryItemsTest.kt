package fr.plumier.notes

import fr.plumier.notes.ui.folderColor
import fr.plumier.notes.ui.sizeValue
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryItemsTest {
    @Test
    fun `la taille passe en mégaoctets sans afficher 1000 Ko`() {
        assertEquals("1" to false, sizeValue(0))
        assertEquals("912" to false, sizeValue(912_000))
        assertEquals("1,0" to true, sizeValue(999_500))
        assertEquals("4,2" to true, sizeValue(4_200_000))
    }

    @Test
    fun `la couleur d'un dossier ne dépend que de son chemin`() {
        assertEquals(folderColor("Maths/Algèbre"), folderColor("Maths/Algèbre"))
        folderColor("polygenelubricants") // hashCode négatif : pas d'indice hors limites
    }
}
