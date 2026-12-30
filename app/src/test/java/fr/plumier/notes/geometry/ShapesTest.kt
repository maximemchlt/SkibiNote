package fr.plumier.notes.geometry

import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapesTest {
    @Test fun lineSnapsToHorizontalWithinFourDegrees() {
        val p = shapePoints(ShapeKind.LINE, 10f, 10f, 110f, 15f) // ~2,9°
        assertEquals(2, p.size)
        assertEquals(10f, p[1].y, 1e-3f)
        assertEquals(hypot(100f, 5f), p[1].x - 10f, 1e-2f)
    }

    @Test fun lineKeepsItsAngleBeyondFourDegrees() {
        val p = shapePoints(ShapeKind.LINE, 0f, 0f, 100f, 20f) // ~11,3°
        assertEquals(100f, p[1].x, 1e-3f); assertEquals(20f, p[1].y, 1e-3f)
    }

    @Test fun arcVaDuDepartALArriveeSansSeFermer() {
        val p = shapePoints(ShapeKind.ARC, 10f, 20f, 110f, 80f)
        assertEquals(10f, p.first().x, 1e-3f); assertEquals(20f, p.first().y, 1e-3f)
        assertEquals(110f, p.last().x, 1e-3f); assertEquals(80f, p.last().y, 1e-3f)
        assertTrue(!isClosed(p))
    }

    @Test fun pentagoneFermeDansSonCadre() {
        val p = shapePoints(ShapeKind.PENTAGON, 0f, 0f, 200f, 100f)
        assertTrue(isClosed(p))
        assertEquals(0f, p.minOf { it.x }, 1e-3f); assertEquals(200f, p.maxOf { it.x }, 1e-3f)
        assertEquals(100f, p.maxOf { it.y }, 1e-3f)
    }

    @Test fun droiteCaleeAMoinsDeTroisDegres() {
        val from = shapePoints(ShapeKind.LINE, 0f, 0f, 100f, 0f)[0]
        assertEquals(0f, straightPoints(from, 100f, 4f, 0.5f)[1].y, 1e-3f)
        assertEquals(7f, straightPoints(from, 100f, 7f, 0.5f)[1].y, 1e-3f) // 4° : libre
    }

    @Test fun lineSnapsToDiagonal() {
        val p = shapePoints(ShapeKind.LINE, 0f, 0f, 100f, 95f)
        assertEquals(p[1].x, p[1].y, 1e-3f)
    }

    @Test fun arrowEndsOnTheLineTipWithTwoWings() {
        val p = shapePoints(ShapeKind.ARROW, 0f, 0f, 200f, 0f)
        assertEquals(5, p.size)
        assertEquals(200f, p[1].x, 1e-3f); assertEquals(p[1].x, p[3].x, 1e-3f)
        assertTrue(p[2].x < 200f && p[4].x < 200f && p[2].y * p[4].y < 0f)
    }

    @Test fun rectIsClosedAndNormalisedWhateverTheDragDirection() {
        val p = shapePoints(ShapeKind.RECT, 100f, 80f, 20f, 10f)
        assertEquals(5, p.size)
        assertEquals(p.first(), p.last())
        assertEquals(20f, p.minOf { it.x }, 1e-3f); assertEquals(100f, p.maxOf { it.x }, 1e-3f)
        assertEquals(10f, p.minOf { it.y }, 1e-3f); assertEquals(80f, p.maxOf { it.y }, 1e-3f)
    }

    @Test fun nearlySquareBoxBecomesSquareAnchoredAtStart() {
        val p = shapePoints(ShapeKind.RECT, 0f, 0f, 100f, 95f)
        assertEquals(97.5f, p.maxOf { it.x }, 1e-3f); assertEquals(97.5f, p.maxOf { it.y }, 1e-3f)
        val q = shapePoints(ShapeKind.RECT, 100f, 100f, 0f, 5f) // vers le haut à gauche
        assertEquals(2.5f, q.minOf { it.x }, 1e-3f); assertEquals(100f, q.maxOf { it.x }, 1e-3f)
        val r = shapePoints(ShapeKind.RECT, 0f, 0f, 100f, 80f) // 20 % : reste un rectangle
        assertEquals(80f, r.maxOf { it.y }, 1e-3f)
    }

    @Test fun ellipseHas64PointsClosedAndCircleWhenNearSquare() {
        val e = shapePoints(ShapeKind.ELLIPSE, 0f, 0f, 200f, 100f)
        assertEquals(64, e.size)
        assertEquals(e.first().x, e.last().x, 1e-3f); assertEquals(e.first().y, e.last().y, 1e-3f)
        assertEquals(200f, e.maxOf { it.x } - e.minOf { it.x }, 0.5f)
        val c = shapePoints(ShapeKind.ELLIPSE, 0f, 0f, 100f, 97f)
        assertEquals(c.maxOf { it.x } - c.minOf { it.x }, c.maxOf { it.y } - c.minOf { it.y }, 1f)
    }

    @Test fun triangleAndDiamondAreClosedInTheBox() {
        val t = shapePoints(ShapeKind.TRIANGLE, 0f, 0f, 100f, 60f)
        assertEquals(4, t.size); assertEquals(t.first(), t.last())
        assertEquals(50f, t[0].x, 1e-3f); assertEquals(0f, t[0].y, 1e-3f); assertEquals(60f, t[1].y, 1e-3f)
        val d = shapePoints(ShapeKind.DIAMOND, 0f, 0f, 100f, 60f)
        assertEquals(5, d.size); assertEquals(d.first(), d.last())
        assertEquals(30f, d[1].y, 1e-3f); assertEquals(100f, d[1].x, 1e-3f)
    }

    @Test fun pressureIsConstantAndTiltZero() {
        for (k in ShapeKind.values()) shapePoints(k, 0f, 0f, 50f, 70f).forEach {
            assertEquals(0.6f, it.pressure, 1e-6f); assertEquals(0f, it.tilt, 1e-6f)
        }
    }

    @Test fun movingALineOrArrowMovesOnlyItsEnd() {
        val line = shapePoints(ShapeKind.LINE, 100f, 100f, 200f, 100f)
        val l = moveAnchor(line, 200f, 100f, 0f, 50f)
        assertEquals(line[0], l[0]); assertEquals(200f, l[1].x, 1e-3f); assertEquals(150f, l[1].y, 1e-3f)
        val arrow = shapePoints(ShapeKind.ARROW, 100f, 100f, 300f, 100f)
        val a = moveAnchor(arrow, 300f, 100f, 0f, 100f)
        assertEquals(5, a.size); assertEquals(arrow[0], a[0]); assertEquals(a[1], a[3])
        assertEquals(300f, a[1].x, 1e-3f); assertEquals(200f, a[1].y, 1e-3f)
    }

    @Test fun movingARectCornerKeepsTheOthers() {
        val r = shapePoints(ShapeKind.RECT, 100f, 100f, 300f, 200f)
        val p = moveAnchor(r, 298f, 202f, 10f, 15f)
        assertEquals(310f, p[2].x, 1e-3f); assertEquals(215f, p[2].y, 1e-3f)
        for (i in listOf(0, 1, 3, 4)) assertEquals(r[i], p[i])
        val q = moveAnchor(r, 101f, 99f, -10f, 0f) // premier sommet : la fermeture suit
        assertEquals(90f, q[0].x, 1e-3f); assertEquals(q[0], q[4]); assertEquals(r[2], q[2])
    }

    @Test fun movingAnEllipseKeepsTheOppositePoint() {
        val e = List(65) { i ->
            val a = 2.0 * Math.PI * (i % 64) / 64
            fr.plumier.notes.model.StrokePoint(400f + 100f * kotlin.math.cos(a).toFloat(), 400f + 100f * kotlin.math.sin(a).toFloat(), 0.6f, 0f)
        }
        val p = moveAnchor(e, 500f, 400f, 100f, 0f)
        assertEquals(600f, p[0].x, 1e-2f); assertEquals(300f, p[32].x, 1e-2f); assertEquals(400f, p[32].y, 1e-2f)
        assertEquals(450f, p[16].x, 1e-2f); assertEquals(550f, p[16].y, 1e-2f)
        val tiny = moveAnchor(e, 500f, 400f, -200f, 0f)
        assertEquals(10f, hypot(tiny[0].x - tiny[32].x, tiny[0].y - tiny[32].y), 1e-2f)
    }

    @Test fun axesPointTheSameWayWhateverTheDragDirection() {
        for (k in listOf(ShapeKind.AXES_XY, ShapeKind.AXES_XYZ)) {
            val ref = shapePoints(k, 100f, 100f, 300f, 300f)
            for (p in listOf(shapePoints(k, 300f, 300f, 100f, 100f), shapePoints(k, 100f, 300f, 300f, 100f), shapePoints(k, 300f, 100f, 100f, 300f))) {
                assertEquals(ref, p)
            }
        }
        val xy = shapePoints(ShapeKind.AXES_XY, 100f, 100f, 300f, 300f)
        assertEquals(300f, xy[1].x, 1e-3f); assertEquals(276f, xy[1].y, 1e-3f) // x vers la droite
        assertEquals(124f, xy[7].x, 1e-3f); assertEquals(100f, xy[7].y, 1e-3f) // y vers le haut
        val xyz = shapePoints(ShapeKind.AXES_XYZ, 100f, 100f, 300f, 300f)
        assertEquals(300f, xyz[1].x, 1e-3f); assertEquals(224f, xyz[1].y, 1e-3f) // y vers la droite
        assertEquals(176f, xyz[7].x, 1e-3f); assertEquals(100f, xyz[7].y, 1e-3f) // z vers le haut
        assertEquals(100f, xyz[13].x, 1e-3f); assertEquals(300f, xyz[13].y, 1e-3f) // x vers l'avant, à 45°
    }

    @Test fun axesStayInTheirBoxEvenElongatedOrTiny() {
        for (k in listOf(ShapeKind.AXES_XY, ShapeKind.AXES_XYZ)) for ((w, h) in listOf(200f to 196f, 400f to 30f, 30f to 400f, 2f to 1f)) {
            val p = shapePoints(k, 100f, 100f, 100f + w, 100f + h)
            val bw = maxOf(w, 24f); val bh = maxOf(h, 24f) // aucune mise au carré
            assertEquals(100f, p.minOf { it.x }, 1e-3f); assertEquals(100f + bw, p.maxOf { it.x }, 1e-3f)
            assertEquals(100f, p.minOf { it.y }, 1e-3f); assertEquals(100f + bh, p.maxOf { it.y }, 1e-3f)
        }
    }

    @Test fun axisLettersSitNextToTheirTips() {
        for ((k, tips) in listOf(ShapeKind.AXES_XY to mapOf("x" to 1, "y" to 7), ShapeKind.AXES_XYZ to mapOf("x" to 13, "y" to 1, "z" to 7))) {
            val p = shapePoints(k, 100f, 100f, 300f, 300f)
            val labels = axisLabels(k, p)
            assertEquals(tips.keys, labels.map { it.text }.toSet())
            for (a in labels) {
                val tip = p[tips.getValue(a.text)]
                assertTrue(hypot(a.x - tip.x, a.y - tip.y) in 10f..30f)
            }
        }
        assertTrue(axisLabels(ShapeKind.RECT, shapePoints(ShapeKind.RECT, 0f, 0f, 50f, 50f)).isEmpty())
    }

    @Test fun arrowWingsAreUnchanged() {
        val p = shapePoints(ShapeKind.ARROW, 0f, 0f, 200f, 0f)
        val dx = ARROW_HEAD * kotlin.math.cos(0.5f); val dy = ARROW_HEAD * kotlin.math.sin(0.5f)
        assertEquals(200f - dx, p[2].x, 1e-3f); assertEquals(-dy, p[2].y, 1e-3f)
        assertEquals(200f - dx, p[4].x, 1e-3f); assertEquals(dy, p[4].y, 1e-3f)
    }

    private fun hypot(a: Float, b: Float) = kotlin.math.hypot(a, b)

    @Test fun ligneTenueAccrocheeAuPremierPoint() {
        fun p(x: Float, y: Float) = StrokePoint(x, y, 0.5f, 0f)
        val drawn = listOf(p(100f, 100f), p(180f, 152f), p(300f, 190f))
        val line = anchoredToStart(listOf(p(98f, 104f), p(303f, 187f)), drawn)
        assertEquals(listOf(100f, 100f, 300f, 190f), line.flatMap { listOf(it.x, it.y) })
        val arrow = anchoredToStart(shapePoints(ShapeKind.ARROW, 95f, 103f, 300f, 200f), drawn)
        assertEquals(100f, arrow[0].x, 1e-3f); assertEquals(100f, arrow[0].y, 1e-3f)
        assertEquals(300f, arrow[1].x, 1e-3f); assertEquals(200f, arrow[1].y, 1e-3f)
        val rect = shapePoints(ShapeKind.RECT, 0f, 0f, 50f, 40f)
        assertEquals(rect, anchoredToStart(rect, drawn))
    }
}
