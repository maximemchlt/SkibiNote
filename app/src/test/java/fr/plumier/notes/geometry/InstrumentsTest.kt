package fr.plumier.notes.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class InstrumentsTest {
    private val page = Box(0f, 0f, 800f, 1131f)

    @Test fun `la latte tournée projette le trait sur son bord`() {
        val p = InstrumentPose(Instrument.RULER, 400f, 500f, 90f, 38f)
        // bord local y = -1,5 cm : à 90°, la droite verticale x = 400 + 57
        val hit = p.nearestEdge(462f, 500f)
        assertEquals(5f, hit.dist, 0.1f)
        val t = p.trace(hit.edge, 462f, 400f, 440f, 600f, page, 0.5f, 0f)
        assertEquals(2, t.size)
        t.forEach { assertEquals(457f, it.x, 0.1f) }
        assertEquals(400f, t[0].y, 0.1f); assertEquals(600f, t[1].y, 0.1f)
    }

    @Test fun `le trait ne sort ni du bord ni de la page`() {
        val p = InstrumentPose(Instrument.RULER, 100f, 500f, 0f, 38f)
        val t = p.trace(p.edges()[0], 100f, 443f, 900f, 443f, page, 0.5f, 0f)
        assertEquals(404f, t[1].x, 0.1f) // bout de la latte
        assertEquals(0f, p.trace(p.edges()[0], 100f, 443f, -300f, 443f, page, 0.5f, 0f)[1].x, 0.1f)
    }

    @Test fun `le rapporteur trace un arc`() {
        val p = InstrumentPose(Instrument.PROTRACTOR, 400f, 500f, 0f, 38f)
        val r = 6f * 38f
        val hit = p.nearestEdge(400f, 500f - r - 4f)
        assertTrue(hit.edge is Edge.Arc)
        val t = p.trace(hit.edge, 400f + r, 500f, 400f, 500f - r, page, 0.5f, 0f)
        assertTrue(t.size > 20)
        t.forEach { assertEquals(r, hypot(it.x - 400f, it.y - 500f), 0.1f) }
        assertFalse(p.contains(400f, 510f))
    }

    @Test fun `équerre, angle aimanté et centimètre`() {
        val p = InstrumentPose(Instrument.SQUARE, 0f, 0f, 0f, 10f)
        assertTrue(p.contains(0f, 0f))
        assertFalse(p.contains(30f, -30f)) // au-delà de l'hypoténuse
        assertEquals(45f, magnetAngle(46.5f), 0f)
        assertEquals(48f, magnetAngle(48f), 0f)
        assertEquals(38.1f, cmUnits(595f), 0.1f)
    }
}
