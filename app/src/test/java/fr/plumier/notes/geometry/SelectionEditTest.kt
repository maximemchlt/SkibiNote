package fr.plumier.notes.geometry

import fr.plumier.notes.model.Items
import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class SelectionEditTest {
    private val height: TextHeight = { 20f }
    private fun stroke(points: List<StrokePoint>) = Stroke(1, ToolKind.BALLPOINT, -1, 4f, points)
    private val rect = Items(listOf(stroke(shapePoints(ShapeKind.RECT, 100f, 100f, 300f, 200f))))

    @Test fun `un cote etire dans un seul sens, le cote oppose reste fixe`() {
        val box = boxOf(rect, height)!!
        val out = rect.transformed(handleXf(box, coreBox(rect, height)!!, 1, 0, 100f, 50f, 12f, 3000f), height)
        val p = out.strokes[0].points
        assertEquals(100f, p.minOf { it.x }, 1e-2f)
        assertEquals(400f, p.maxOf { it.x }, 1e-2f)
        assertEquals(100f, p.minOf { it.y }, 1e-2f)
        assertEquals(200f, p.maxOf { it.y }, 1e-2f)
        assertEquals(4f, out.strokes[0].widthDp, 1e-4f)
    }

    @Test fun `un coin garde les proportions, le coin oppose reste fixe`() {
        val box = boxOf(rect, height)!!
        val out = rect.transformed(handleXf(box, coreBox(rect, height)!!, -1, -1, -200f, -100f, 12f, 3000f), height)
        val b = boxOf(out, height)!!
        assertEquals(box.r, b.r, 1e-2f)
        assertEquals(box.b, b.b, 1e-2f)
        // les points doublent, pas l'épaisseur
        assertEquals(box.w + 200f, b.w, 1e-2f)
        assertEquals(box.h + 100f, b.h, 1e-2f)
        assertEquals(4f, out.strokes[0].widthDp, 0f)
    }

    @Test fun `tirer un bout de ligne laisse l'autre fixe et cale l'angle`() {
        val line = stroke(shapePoints(ShapeKind.LINE, 100f, 100f, 200f, 100f))
        assertTrue(isStraightLine(line))
        val (a, b) = lineTips(moveLineEnd(line, 1, 300f, 108f)) // 2,3° : calé à l'horizontale
        assertEquals(100f, a.x, 1e-3f); assertEquals(100f, a.y, 1e-3f)
        assertEquals(100f, b.y, 1e-2f)
        assertTrue(b.x > 299f)
        val (c, d) = lineTips(moveLineEnd(line, 0, 200f, 300f))
        assertEquals(200f, d.x, 1e-3f); assertEquals(100f, d.y, 1e-3f)
        assertEquals(300f, c.y, 1e-2f)
    }

    @Test fun `la pointe d'une fleche garde sa taille`() {
        val arrow = stroke(shapePoints(ShapeKind.ARROW, 100f, 100f, 200f, 100f))
        val moved = moveLineEnd(arrow, 1, 100f, 400f).points
        val old = arrow.points
        assertEquals(hypot(old[2].x - old[1].x, old[2].y - old[1].y), hypot(moved[2].x - moved[1].x, moved[2].y - moved[1].y), 1e-2f)
        assertEquals(100f, moved[1].x, 1e-2f); assertEquals(400f, moved[1].y, 1e-2f)
        assertTrue(moved[2].y < 400f && moved[4].y < 400f)
    }

    @Test fun `un rectangle n'est pas une ligne`() {
        assertFalse(isStraightLine(rect.strokes[0]))
    }

    @Test fun sommetsDuTriangle() {
        val t = Stroke(1, ToolKind.PEN, 0, 2f, shapePoints(ShapeKind.TRIANGLE, 100f, 100f, 200f, 200f), shape = true)
        assertTrue(isTriangle(t))
        assertFalse(isTriangle(t.copy(shape = false)))
        val top = moveCorner(t, 0, 120f, 50f)
        assertEquals(top.points.first(), top.points.last()) // reste fermé
        assertEquals(t.points[1], top.points[1]); assertEquals(t.points[2], top.points[2])
        assertEquals(300f, moveCorner(t, 1, 300f, 210f).points[1].x, 0f)
    }
}
