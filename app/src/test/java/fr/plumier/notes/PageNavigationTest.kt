package fr.plumier.notes

import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.ui.AnnotationSummary
import fr.plumier.notes.ui.annotationSummary
import fr.plumier.notes.ui.draggedPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageNavigationTest {
    private fun text(id: Long, text: String, comment: Boolean = false, latex: Boolean = false) =
        TextItem(id, text, 0f, 0f, 100f, 20f, 0, comment = comment, latex = latex)

    @Test fun `le résumé sépare textes, commentaires, surlignages et traits`() {
        val page = Page(
            1,
            strokes = listOf(
                Stroke(1, ToolKind.PEN, 0, 2f, emptyList()),
                Stroke(2, ToolKind.HIGHLIGHTER, 0, 8f, emptyList()),
                Stroke(3, ToolKind.PEN, 0, 2f, emptyList(), shape = true),
            ),
            texts = listOf(text(4, " Titre\n  du cours "), text(5, "À revoir", comment = true), text(6, "x^2", latex = true)),
        )
        assertEquals(AnnotationSummary(2, 1, 1, 2, listOf("Titre du cours", "À revoir")), annotationSummary(page))
    }

    @Test fun `une page vide ou avec seulement une photo n'est pas listée`() {
        assertNull(annotationSummary(Page(1)))
        assertNull(annotationSummary(Page(1, images = listOf(ImageItem(1, "a.jpg", 0f, 0f, 1f, 1f)))))
    }

    @Test fun `le glissement reste dans le carnet`() {
        assertEquals(5, draggedPage(3, 40f, 20f, 12))
        assertEquals(0, draggedPage(3, -500f, 20f, 12))
        assertEquals(11, draggedPage(3, 500f, 20f, 12))
    }
}
