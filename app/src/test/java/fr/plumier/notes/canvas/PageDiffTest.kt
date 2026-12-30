package fr.plumier.notes.canvas

import fr.plumier.notes.model.Page
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageDiffTest {
    private val none = emptySet<Long>()
    private fun st(id: Long, x: Float = id * 100f) =
        Stroke(id, ToolKind.PEN, -1, 2f, listOf(StrokePoint(x, 10f, 1f, 0f), StrokePoint(x + 20f, 30f, 1f, 0f)))
    private fun text(id: Long) = TextItem(id, "a", 0f, 0f, 100f, 12f, -1)
    private fun diff(a: Page, b: Page, ha: Set<Long> = none, hb: Set<Long> = none) = pageDiff(a, ha, b, hb) { 20f }
    private val page = Page(1, strokes = listOf(st(1), st(2), st(3)))

    @Test fun `rien de change`() {
        assertNull(diff(page, page))
        assertNull(diff(page, page.copy(strokes = page.strokes.toList())))
    }

    @Test fun `trait ajoute par-dessus`() {
        val d = diff(page, page.copy(strokes = page.strokes + st(4)))!!
        assertTrue(d.onTop)
        assertEquals(listOf(4L), d.added.strokes.map { it.id })
    }

    @Test fun `trait ajoute sous un texte, ou au milieu`() {
        val t = page.copy(texts = listOf(text(9)))
        assertFalse(diff(t, t.copy(strokes = t.strokes + st(4)))!!.onTop)
        assertFalse(diff(page, page.copy(strokes = listOf(st(1), st(4), st(2), st(3))))!!.onTop)
    }

    @Test fun `gomme puis enregistrement ne redessine qu'une fois`() {
        val d = diff(page, page, none, setOf(2L))!!
        assertFalse(d.onTop)
        assertEquals(1, d.damage.size)
        assertTrue(d.damage[0].l <= 200f && d.damage[0].r >= 220f && d.damage[0].r < 240f)
        assertTrue(d.added.isEmpty)
        // le trait masqué est ensuite vraiment retiré : l'image est déjà bonne
        assertNull(diff(page, page.copy(strokes = listOf(st(1), st(3))), setOf(2L), none))
    }

    @Test fun `deplacement marque l'ancien et le nouvel emplacement`() {
        val d = diff(page, page.copy(strokes = listOf(st(1), st(2, 500f), st(3))))!!
        assertEquals(2, d.damage.size)
        assertEquals(500f, d.added.strokes.single().points[0].x)
        assertFalse(d.onTop)
    }

    @Test fun `cout limite aux traits touches`() {
        val zone = diff(page, page, none, setOf(2L))!!.damage
        assertEquals(0, redrawCost(page, setOf(2L), zone))
        assertEquals(2, redrawCost(page, none, zone))
    }
}
