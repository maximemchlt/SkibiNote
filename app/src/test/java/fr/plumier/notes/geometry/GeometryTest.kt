package fr.plumier.notes.geometry

import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.COMMENT_SIZE
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    private val height: TextHeight = { it.size * 2f }
    private fun sp(x: Float, y: Float, p: Float = 0.5f) = StrokePoint(x, y, p, 0f)
    private fun stroke(id: Long, w: Float, vararg xy: Float) =
        Stroke(id, ToolKind.PEN, 0, w, xy.toList().chunked(2).map { sp(it[0], it[1]) })
    private fun text(id: Long, x: Float, y: Float, w: Float = 100f, size: Float = 10f, rot: Float = 0f) =
        TextItem(id, "t", x, y, w, size, 0, rotation = rot)

    @Test fun boxOfStrokeAddsHalfWidth() {
        assertEquals(Box(8f, 18f, 32f, 42f), boxOf(stroke(1, 4f, 10f, 20f, 30f, 40f)))
    }

    @Test fun boxOfRotatedImageIsAxisAligned() {
        val b = boxOf(ImageItem(1, "f", 0f, 0f, 100f, 40f, 90f))
        assertEquals(30f, b.l, 1e-3f); assertEquals(-30f, b.t, 1e-3f)
        assertEquals(40f, b.w, 1e-3f); assertEquals(100f, b.h, 1e-3f)
    }

    @Test fun boxOfItemsIsNullWhenEmptyAndUnionOtherwise() {
        assertNull(boxOf(Items(), height))
        val b = boxOf(Items(listOf(stroke(1, 0f, 0f, 0f, 10f, 10f)), texts = listOf(text(2, 50f, 50f))), height)!!
        assertEquals(0f, b.l, 1e-3f); assertEquals(150f, b.r, 1e-3f); assertEquals(70f, b.b, 1e-3f)
    }

    private fun assertBoxEquals(a: Box, b: Box) {
        assertEquals(a.l, b.l, 1e-3f); assertEquals(a.t, b.t, 1e-3f); assertEquals(a.r, b.r, 1e-3f); assertEquals(a.b, b.b, 1e-3f)
    }

    @Test fun quarterTurnKeepsImageAndStrokeAligned() {
        val img = ImageItem(1, "f", 10f, 20f, 100f, 40f)
        val s = stroke(2, 0f, 10f, 20f, 110f, 20f, 110f, 60f, 10f, 60f, 10f, 20f)
        val out = Items(listOf(s), listOf(img)).transformed(Xf(60f, 40f, degrees = 90f), height)
        assertEquals(90f, out.images[0].rotation, 1e-3f)
        assertBoxEquals(boxOf(out.strokes[0]), boxOf(out.images[0]))
        assertEquals(40f, boxOf(out.images[0]).w, 1e-3f)
    }

    @Test fun textScalesAndMovesByItsCentre() {
        val t = text(1, 0f, 0f, 100f, 10f) // hauteur 20, centre (50,10)
        val o = Items(texts = listOf(t)).transformed(Xf(50f, 10f, scale = 2f, dx = 7f), height).texts[0]
        assertEquals(200f, o.w, 1e-3f); assertEquals(20f, o.size, 1e-3f)
        assertEquals(50f + 7f, o.x + o.w / 2f, 1e-3f); assertEquals(10f, o.y + height(o) / 2f, 1e-3f)
        assertEquals(1L, o.id)
    }

    @Test fun resizingKeepsStrokeWidth() {
        val out = Items(listOf(stroke(1, 3f, 0f, 0f, 100f, 100f))).transformed(Xf(50f, 50f, scale = 0.2f), height).strokes[0]
        assertEquals(3f, out.widthDp, 0f)
        assertEquals(20f, out.points[1].x - out.points[0].x, 1e-3f)
    }

    @Test fun transformThenInverseIsIdentity() {
        val items = Items(
            listOf(stroke(1, 3f, 5f, 5f, 80f, 40f, 20f, 90f)),
            listOf(ImageItem(2, "f", 10f, 20f, 100f, 40f, 350f)),
            listOf(text(3, 30f, 60f, 120f, 12f, 15f)),
        )
        val x = Xf(40f, 50f, 1.7f, 30f, 5f, -7f)
        val inv = Xf(x.cx + x.dx, x.cy + x.dy, 1 / x.scale, -x.degrees, -x.dx, -x.dy)
        val back = items.transformed(x, height).transformed(inv, height)
        for ((a, b) in items.strokes[0].points.zip(back.strokes[0].points)) {
            assertEquals(a.x, b.x, 1e-3f); assertEquals(a.y, b.y, 1e-3f)
        }
        assertEquals(3f, back.strokes[0].widthDp, 1e-4f)
        val i = items.images[0]; val j = back.images[0]
        assertEquals(i.x, j.x, 1e-3f); assertEquals(i.y, j.y, 1e-3f); assertEquals(i.w, j.w, 1e-3f); assertEquals(i.rotation, j.rotation, 1e-3f)
        val t = items.texts[0]; val u = back.texts[0]
        assertEquals(t.x, u.x, 1e-3f); assertEquals(t.y, u.y, 1e-3f); assertEquals(t.w, u.w, 1e-3f)
        assertEquals(t.size, u.size, 1e-4f); assertEquals(t.rotation, u.rotation, 1e-3f)
    }

    private fun page(strokes: List<Stroke> = emptyList(), images: List<ImageItem> = emptyList(), texts: List<TextItem> = emptyList()) =
        Page(1, PageStyle(Paper.BLANK), strokes = strokes, images = images, texts = texts)

    @Test fun lassoTakesStrokesAtSixtyPercentAndItemsByCentre() {
        val loop = listOf(sp(0f, 0f), sp(100f, 0f), sp(100f, 100f), sp(0f, 100f))
        val inside = stroke(1, 2f, 10f, 10f, 50f, 50f)
        val half = stroke(2, 2f, 50f, 50f, 90f, 50f, 150f, 50f, 190f, 50f)       // 2 points sur 4 dedans
        val most = stroke(3, 2f, 50f, 60f, 60f, 60f, 70f, 60f, 150f, 60f, 80f, 60f) // 4 sur 5
        val far = stroke(4, 2f, 300f, 300f, 400f, 400f)
        val imgIn = ImageItem(5, "f", 40f, 40f, 20f, 20f)
        val imgOut = ImageItem(6, "f", 95f, 40f, 100f, 20f)   // centre (145,50)
        val txt = text(7, 10f, 10f, 40f, 5f)
        val got = lassoPick(page(listOf(inside, half, most, far), listOf(imgIn, imgOut), listOf(txt)), loop, height)
        assertEquals(setOf(1L, 3L, 5L, 7L), got)
    }

    @Test fun itemAtPicksTopmostAndRespectsRotationAndSlop() {
        val s = stroke(1, 4f, 0f, 0f, 100f, 0f)
        assertEquals(1L, itemAt(page(listOf(s)), 50f, 5f, 4f, height)) // 5 <= 4/2 + 4
        assertNull(itemAt(page(listOf(s)), 50f, 7f, 4f, height))
        val below = stroke(2, 4f, 0f, 0f, 100f, 0f)
        assertEquals(2L, itemAt(page(listOf(s, below)), 50f, 0f, 1f, height))
        val img = ImageItem(3, "f", 0f, 0f, 100f, 10f)
        assertEquals(3L, itemAt(page(images = listOf(img)), 50f, 5f, 0f, height))
        assertEquals(1L, itemAt(page(listOf(s), listOf(img)), 50f, 1f, 1f, height))
        val txt = text(4, 0f, 0f, 100f, 5f)
        assertEquals(4L, itemAt(page(listOf(s), texts = listOf(txt)), 50f, 1f, 1f, height))
        // image 100x10 tournée de 90° : devient verticale autour de (50,5)
        val turned = img.copy(rotation = 90f)
        assertEquals(3L, itemAt(page(images = listOf(turned)), 50f, 40f, 0f, height))
        assertNull(itemAt(page(images = listOf(turned)), 90f, 5f, 0f, height))
    }

    @Test fun textAtRespectsRotationAndOrder() {
        val a = text(1, 0f, 0f, 100f, 5f, 90f) // hauteur 10, centre (50,5), verticale
        assertEquals(1L, textAt(page(texts = listOf(a)), 50f, 40f, height)?.id)
        assertNull(textAt(page(texts = listOf(a)), 5f, 5f, height))
        val b = text(2, 0f, 0f, 100f, 5f)
        assertEquals(2L, textAt(page(texts = listOf(a, b)), 50f, 5f, height)?.id)
    }

    @Test fun distToStrokeWorksWithOnePointAndSegments() {
        assertEquals(5f, distToStroke(listOf(sp(0f, 0f)), 3f, 4f), 1e-4f)
        assertEquals(3f, distToStroke(listOf(sp(0f, 0f), sp(10f, 0f)), 5f, 3f), 1e-4f)
        assertEquals(5f, distToStroke(listOf(sp(0f, 0f), sp(10f, 0f)), 13f, 4f), 1e-4f)
    }

    private fun line2(p0: Float = 0.2f, p1: Float = 0.8f) = listOf(StrokePoint(0f, 0f, p0, 0.1f), StrokePoint(100f, 0f, p1, 0.3f))

    @Test fun eraseCutsTheMiddleOfATwoPointLine() {
        val out = eraseSegment(line2(), 50f, -10f, 50f, 10f, 5f)!!
        assertEquals(2, out.size)
        assertEquals(45f, out[0].last().x, 1e-3f); assertEquals(55f, out[1].first().x, 1e-3f)
        assertEquals(0f, out[0].first().x, 1e-3f); assertEquals(100f, out[1].last().x, 1e-3f)
        assertEquals(0.2f + 0.6f * 0.45f, out[0].last().pressure, 1e-4f)
        assertEquals(0.1f + 0.2f * 0.55f, out[1].first().tilt, 1e-4f)
    }

    @Test fun eraseAnEndKeepsTheRest() {
        val out = eraseSegment(line2(), 0f, 0f, 0f, 0f, 10f)!!
        assertEquals(1, out.size)
        assertEquals(10f, out[0].first().x, 1e-3f); assertEquals(100f, out[0].last().x, 1e-3f)
        val right = eraseSegment(line2(), 100f, 3f, 100f, 3f, 10f)!!
        assertEquals(1, right.size); assertEquals(100f - 9.539392f, right[0].last().x, 1e-3f)
    }

    @Test fun eraseEverythingGivesEmptyAndMissGivesNull() {
        assertEquals(emptyList<List<StrokePoint>>(), eraseSegment(line2(), 40f, 0f, 60f, 0f, 200f))
        assertNull(eraseSegment(line2(), 50f, 100f, 60f, 100f, 5f))
        assertNull(eraseSegment(line2(), 150f, 0f, 150f, 0f, 5f)) // au-delà du bout
        assertEquals(emptyList<List<StrokePoint>>(), eraseSegment(listOf(sp(1f, 1f)), 0f, 0f, 3f, 0f, 2f))
        assertNull(eraseSegment(listOf(sp(1f, 1f)), 50f, 0f, 53f, 0f, 2f))
    }

    @Test fun eraseDoesNotDensifyAndDropsTinyFragments() {
        val pts = listOf(sp(0f, 0f), sp(10f, 0f), sp(20f, 0f), sp(30f, 0f), sp(100f, 0f))
        val out = eraseSegment(pts, 90f, 0f, 90f, 0f, 5f)!!
        assertEquals(2, out.size)
        assertEquals(5, out[0].size) // 4 points d'origine + la coupe, rien d'ajouté ailleurs
        assertEquals(1, eraseSegment(line2(), 5.3f, 0f, 5.3f, 0f, 5f)!!.size) // reste de 0,3 : écarté
    }

    @Test fun eraseAcrossASegmentWithoutPointInsideTheEraser() {
        // le trait passe sous la gomme entre deux points, sans qu'aucun ne soit touché
        val out = eraseSegment(listOf(sp(0f, 0f), sp(100f, 100f)), 40f, 60f, 60f, 40f, 3f)!!
        assertEquals(2, out.size)
        assertTrue(out[0].last().x < 50f && out[1].first().x > 50f)
    }

    private fun note(id: Long, x: Float, y: Float) = TextItem(id, "n", x, y, 300f, 40f, 0, rotation = 33f, comment = true)

    @Test fun commentIsASquareIconWhateverItsWidthSizeAndRotation() {
        val n = note(1, 100f, 200f)
        assertBoxEquals(Box(100f, 200f, 100f + COMMENT_SIZE, 200f + COMMENT_SIZE), boxOf(n, height))
        assertEquals(1L, textAt(page(texts = listOf(n)), 110f, 210f, height)?.id)
        assertNull(textAt(page(texts = listOf(n)), 100f + COMMENT_SIZE + 5f, 210f, height))
        assertEquals(1L, itemAt(page(texts = listOf(n)), 110f, 210f, 0f, height))
        val loop = listOf(sp(90f, 190f), sp(150f, 190f), sp(150f, 250f), sp(90f, 250f))
        assertEquals(setOf(1L), lassoPick(page(texts = listOf(n)), loop, height))
    }

    @Test fun transformMovesACommentWithoutScalingOrRotatingIt() {
        val n = note(1, 100f, 200f)
        val o = Items(texts = listOf(n)).transformed(Xf(0f, 0f, scale = 2f, degrees = 90f, dx = 5f), height).texts[0]
        // centre (116,216) -> tourné de 90° et doublé autour de l'origine : (-432, 232), plus dx
        assertEquals(-432f + 5f, o.x + COMMENT_SIZE / 2f, 1e-2f); assertEquals(232f, o.y + COMMENT_SIZE / 2f, 1e-2f)
        assertEquals(n.w, o.w, 1e-4f); assertEquals(n.size, o.size, 1e-4f); assertEquals(n.rotation, o.rotation, 1e-4f)
    }
}
