package fr.plumier.notes.geometry

import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.hypot

class DashesTest {
    private fun sp(x: Float, y: Float) = StrokePoint(x, y, 1f, 0f)
    private fun len(p: List<StrokePoint>) = (1 until p.size).sumOf { hypot(p[it].x - p[it - 1].x, p[it].y - p[it - 1].y).toDouble() }.toFloat()

    @Test fun dashedLengthsAddUp() {
        val d = dashes(listOf(sp(0f, 0f), sp(210f, 0f)), LineStyle.DASHED, 3f)
        assertEquals(10, d.size)
        assertEquals(120f, d.sumOf { len(it).toDouble() }.toFloat(), 1e-2f)
    }

    @Test fun axisStartsAndEndsWithALongDash() {
        for (total in listOf(244f, 250f)) {
            val d = dashes(listOf(sp(0f, 0f), sp(total, 0f)), LineStyle.AXIS, 3f)
            assertEquals(11, d.size)
            assertEquals(24f * total / 244f, len(d.first()), 1e-2f)
            assertEquals(len(d.first()), len(d.last()), 1e-2f)
            assertEquals(total, d.last().last().x, 1e-2f)
        }
    }

    @Test fun dashTurnsTheCorner() {
        val d = dashes(listOf(sp(0f, 0f), sp(10f, 0f), sp(10f, 20f)), LineStyle.DASHED, 3f)
        assertEquals(3, d[0].size)
        assertEquals(sp(10f, 0f), d[0][1])
        assertEquals(2f, d[0][2].y, 1e-3f)
    }

    @Test fun pointillesUnPointParPas() {
        val d = dashes(listOf(sp(0f, 0f), sp(90f, 0f)), LineStyle.DOTTED, 3f) // pas de 9
        assertEquals(11, d.size)
        assertEquals(1, d[5].size)
        assertEquals(45f, d[5][0].x, 1e-3f)
    }

    @Test fun lengthAndGapAreAdjustable() {
        val line = listOf(sp(0f, 0f), sp(400f, 0f))
        val d = dashes(line, LineStyle.DASHED, 3f, Dash(len = 2f, gap = 3f))
        assertEquals(24f, len(d[0]), 1e-3f)
        assertEquals(24f + 21f, d[1][0].x, 1e-3f) // vide de 6 x 3, plus l'épaisseur
        assertEquals(400f, dashes(line, LineStyle.AXIS, 3f, Dash(2f, 2f)).last().last().x, 0.1f)
        assertEquals(21, dashes(line, LineStyle.DOTTED, 3f, Dash(gap = 17f / 6f)).size) // pas de 20
    }

    @Test fun tooShortOrEmptyStaysContinuous() {
        val short = listOf(sp(0f, 0f), sp(10f, 0f))
        val dot = listOf(sp(5f, 5f))
        val still = listOf(sp(5f, 5f), sp(5f, 5f))
        for (p in listOf(short, dot, still)) for (l in LineStyle.values()) assertEquals(listOf(p), dashes(p, l, 3f))
    }
}
