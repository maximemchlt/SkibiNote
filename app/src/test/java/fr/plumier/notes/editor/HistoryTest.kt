package fr.plumier.notes.editor

import fr.plumier.notes.model.Change
import fr.plumier.notes.model.DEFAULT_PAPER_COLOR
import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private fun stroke(id: Long, z: Long = id, color: Int = 0) = Stroke(id, ToolKind.PEN, color, 3f, emptyList(), z)
    private fun image(id: Long, x: Float = 0f) = ImageItem(id, "f$id", x, 0f, 10f, 10f)
    private fun strokes(vararg s: Stroke) = Items(strokes = s.toList())
    private fun add(page: Long, vararg s: Stroke) = Action.Edit(listOf(PageEdit(page, added = strokes(*s))))
    private fun ids(p: Page) = p.strokes.map { it.id }

    /** Base factice : rejoue uniquement les changements, comme le dépôt. */
    private class FakeDb(pages: List<Page>) {
        val styles = pages.associate { it.id to it.style }.toMutableMap()
        val strokes = pages.flatMap { p -> p.strokes.map { it.id to (p.id to it) } }.toMap().toMutableMap()
        val images = pages.flatMap { p -> p.images.map { it.id to (p.id to it) } }.toMap().toMutableMap()
        fun apply(changes: List<Change>) {
            for (c in changes) when (c) {
                is Change.Put -> {
                    c.items.strokes.forEach { strokes[it.id] = c.pageId to it }
                    c.items.images.forEach { images[it.id] = c.pageId to it }
                }
                is Change.Delete -> c.ids.forEach { strokes.remove(it); images.remove(it) }
                is Change.Style -> styles[c.pageId] = c.style
            }
        }
        fun matches(pages: List<Page>) =
            styles == pages.associate { it.id to it.style } &&
                strokes == pages.flatMap { p -> p.strokes.map { it.id to (p.id to it) } }.toMap() &&
                images == pages.flatMap { p -> p.images.map { it.id to (p.id to it) } }.toMap()
    }

    private val start = listOf(Page(1, PageStyle(Paper.BLANK)), Page(2, PageStyle(Paper.GRID)))

    @Test fun addUndoRedo() {
        val h = History()
        val a = h.push(add(1, stroke(10)), start)
        assertEquals(listOf(10L), ids(a.pages[0]))
        val u = h.undo(a.pages)!!
        assertEquals(start, u.pages)
        assertTrue(h.canRedo)
        assertEquals(a.pages, h.redo(u.pages)!!.pages)
        assertNull(h.redo(a.pages))
    }

    @Test fun sameIdIsAModification() {
        val h = History()
        val p0 = h.push(add(1, stroke(1, color = 1)), start).pages
        val edit = Action.Edit(listOf(PageEdit(1, strokes(stroke(1, color = 1)), strokes(stroke(1, color = 2)))))
        val r = h.push(edit, p0)
        assertEquals(2, r.pages[0].strokes.single().color)
        assertTrue(r.changes.none { it is Change.Delete }) // pas de suppression suivie d'une réécriture
        assertEquals(p0, h.undo(r.pages)!!.pages)
        assertEquals(r.pages, h.redo(p0)!!.pages)
    }

    @Test fun partialEraseKeepsZOrder() {
        val pages = listOf(Page(1, PageStyle(Paper.BLANK), strokes = listOf(stroke(1), stroke(2), stroke(3))))
        val h = History()
        // le trait 2 est coupé en deux fragments qui gardent son z, même avec des ids plus grands
        val cut = Action.Edit(listOf(PageEdit(1, strokes(stroke(2)), strokes(stroke(8, z = 2), stroke(9, z = 2)))))
        val r = h.push(cut, pages)
        assertEquals(listOf(1L, 8L, 9L, 3L), ids(r.pages[0]))
        assertEquals(pages, h.undo(r.pages)!!.pages)
        assertEquals(r.pages, h.redo(pages)!!.pages)
    }

    @Test fun twoPageEdit() {
        val pages = listOf(
            Page(1, PageStyle(Paper.BLANK), strokes = listOf(stroke(1), stroke(3))),
            Page(2, PageStyle(Paper.BLANK), strokes = listOf(stroke(2))),
        )
        val h = History()
        val e = h.push(Action.Edit(listOf(PageEdit(1, removed = strokes(stroke(3))), PageEdit(2, removed = strokes(stroke(2))))), pages)
        assertEquals(listOf(1L), ids(e.pages[0]))
        assertTrue(e.pages[1].strokes.isEmpty())
        assertEquals(pages, h.undo(e.pages)!!.pages)
    }

    @Test fun styleUndoRedo() {
        val h = History()
        val s = h.push(Action.Style(2, PageStyle(Paper.GRID, 5), PageStyle(Paper.MUSIC, 7)), start).pages
        assertEquals(Paper.MUSIC, s[1].style.paper)
        assertEquals(7, s[1].style.color)
        val u = h.undo(s)!!.pages
        assertEquals(Paper.GRID, u[1].style.paper)
        assertEquals(5, u[1].style.color)
        assertEquals(s, h.redo(u)!!.pages)
    }

    @Test fun unchangedPagesKeepTheirInstance() {
        val h = History()
        val a = h.push(add(1, stroke(1)), start)
        assertSame(start[1], a.pages[1])
        val b = h.undo(a.pages)!!
        assertSame(start[1], b.pages[1])
        val s = h.push(Action.Style(1, PageStyle(Paper.BLANK, 0), PageStyle(Paper.DOTS, 0)), b.pages)
        assertSame(start[1], s.pages[1])
    }

    @Test fun purgeDropsOnlyThatPage() {
        val h = History()
        var p = h.push(add(1, stroke(1)), start).pages
        p = h.push(add(2, stroke(2)), p).pages
        p = h.push(Action.Edit(listOf(PageEdit(1, removed = strokes(stroke(1))), PageEdit(2, removed = strokes(stroke(2))))), p).pages
        h.undo(p) // l'effacement passe côté redo
        h.purgePage(1)
        assertTrue(h.canRedo) // l'effacement garde sa part sur la page 2
        val remaining = listOf(start[0], start[1].copy(strokes = listOf(stroke(2))))
        assertEquals(1, h.redo(remaining)!!.changes.size)
        assertTrue(h.canUndo)
        h.undo(remaining) // l'effacement
        h.undo(remaining) // l'ajout de la page 2
        assertFalse(h.canUndo) // l'ajout de la page 1 a disparu
    }

    @Test fun limitIs200() {
        val h = History()
        var p = start
        repeat(250) { p = h.push(add(1, stroke(it + 1L)), p).pages }
        var n = 0
        while (h.undo(p)?.also { p = it.pages } != null) n++
        assertEquals(200, n)
        assertEquals(50, p[0].strokes.size)
    }

    @Test fun pointBudgetDropsOldestButKeepsLast() {
        val pts = List(1000) { StrokePoint(it.toFloat(), 0f, 1f, 0f) }
        val h = History(maxPoints = 3500)
        var p = start
        for (i in 1L..6L) p = h.push(add(1, Stroke(i, ToolKind.PEN, 0, 3f, pts)), p).pages
        var n = 0
        while (h.canUndo) { p = h.undo(p)!!.pages; n++ }
        assertEquals(3, n) // 3 x 1000 <= 3500 < 4 x 1000
        // une seule action plus grosse que le budget : elle est gardée
        val big = History(maxPoints = 10)
        val q = big.push(add(1, Stroke(1, ToolKind.PEN, 0, 3f, pts)), start).pages
        assertTrue(big.canUndo)
        assertEquals(start, big.undo(q)!!.pages)
    }

    @Test fun newActionClearsRedo() {
        val h = History()
        val p = h.push(add(1, stroke(1)), start).pages
        val u = h.undo(p)!!.pages
        assertTrue(h.canRedo)
        h.push(add(1, stroke(2)), u)
        assertFalse(h.canRedo)
    }

    @Test fun persistedChangesMatchMemory() {
        val h = History()
        val db = FakeDb(start)
        var p = start
        fun step(r: Applied?) { p = r!!.pages; db.apply(r.changes); assertTrue(db.matches(p)) }
        step(h.push(add(1, stroke(1)), p))
        step(h.push(add(2, stroke(2)), p))
        step(h.push(Action.Edit(listOf(PageEdit(2, added = Items(images = listOf(image(3)))))), p))
        step(h.push(Action.Edit(listOf(PageEdit(1, strokes(stroke(1)), strokes(stroke(1, color = 4), stroke(5, z = 1))))), p))
        step(h.push(Action.Edit(listOf(PageEdit(1, removed = strokes(stroke(1, color = 4))), PageEdit(2, removed = strokes(stroke(2))))), p))
        step(h.push(Action.Style(1, PageStyle(Paper.BLANK, DEFAULT_PAPER_COLOR), PageStyle(Paper.DOTS, 9)), p))
        step(h.push(Action.Edit(listOf(PageEdit(2, Items(images = listOf(image(3))), Items(images = listOf(image(3, x = 9f)))))), p))
        while (h.canUndo) step(h.undo(p))
        assertEquals(start, p)
        while (h.canRedo) step(h.redo(p))
    }
}
