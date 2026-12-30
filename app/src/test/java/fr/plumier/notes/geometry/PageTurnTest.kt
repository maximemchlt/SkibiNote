package fr.plumier.notes.geometry

import fr.plumier.notes.model.COMMENT_SIZE
import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTurnTest {
    private val height: TextHeight = { it.size * 2f }
    private val page = Page(
        1, PageStyle(margin = 60f),
        strokes = listOf(Stroke(2, ToolKind.PEN, -1, 3f, listOf(StrokePoint(100f, 200f, 0.5f, 0f)))),
        images = listOf(ImageItem(3, "a.jpg", 50f, 60f, 200f, 100f, 10f)),
        texts = listOf(
            TextItem(4, "a", 300f, 400f, 200f, 20f, -1),
            TextItem(5, "note", 0f, 1131f - COMMENT_SIZE, 100f, 20f, -1, comment = true),
        ),
    )

    @Test fun `un quart de tour horaire`() {
        val p = page.turned(1, height)
        val k = PAGE_W / 1131f
        assertEquals(PAGE_W * k, p.style.h, 1e-2f)
        assertEquals(595f * 1131f / PAGE_W, p.style.wPt, 1e-2f)
        assertEquals(1, p.style.turn)
        assertEquals((1131f - 200f) * k, p.strokes[0].points[0].x, 1e-2f)
        assertEquals(100f * k, p.strokes[0].points[0].y, 1e-2f)
        val t = p.texts[0]
        assertEquals((1131f - 420f) * k, t.x + t.w / 2f, 1e-2f)
        assertEquals(400f * k, t.y + height(t) / 2f, 1e-2f)
        assertEquals(90f, t.rotation, 1e-3f)
        assertTrue(p.texts[1].x in 0f..(PAGE_W - COMMENT_SIZE))
        assertTrue(p.texts[1].y in 0f..(p.style.h - COMMENT_SIZE))
    }

    @Test fun `quatre quarts de tour redonnent la page`() {
        var p = page
        repeat(4) { p = p.turned(1, height) }
        assertEquals(0, p.style.turn)
        assertEquals(page.style.h, p.style.h, 1e-2f)
        assertEquals(page.style.wPt, p.style.wPt, 1e-2f)
        assertEquals(page.style.margin, p.style.margin, 1e-2f)
        assertEquals(100f, p.strokes[0].points[0].x, 1e-2f)
        assertEquals(200f, p.strokes[0].points[0].y, 1e-2f)
        assertEquals(3f, p.strokes[0].widthDp, 1e-3f)
        assertEquals(50f, p.images[0].x, 1e-2f)
        assertEquals(10f, p.images[0].rotation, 1e-2f)
        assertEquals(300f, p.texts[0].x, 1e-2f)
        assertEquals(400f, p.texts[0].y, 1e-2f)
        assertEquals(page.texts[1].y, p.texts[1].y, 1e-2f)
    }

    @Test fun `le fond non tourne retrouve son format`() {
        val s = page.turned(3, height).style.unturned()
        assertEquals(0, s.turn)
        assertEquals(1131f, s.h, 1e-2f)
        assertEquals(60f, s.margin, 1e-2f)
    }

    @Test fun `format hors bornes inchange`() {
        val tiny = Page(1, PageStyle(h = 80f, wPt = 20f))
        assertSame(tiny, tiny.turned(1, height))
    }
}
