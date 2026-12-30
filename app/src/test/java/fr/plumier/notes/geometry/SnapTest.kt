package fr.plumier.notes.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SnapTest {
    private val targets = snapTargets(listOf(Box(100f, 100f, 200f, 150f)), 800f, 1000f)
    private val box = Box(0f, 600f, 40f, 620f)

    @Test fun `un bord proche s'accroche`() {
        val s = snap(box, 97f, 0f, targets, 6f)
        assertEquals(100f, s.dx, 1e-4f)
        assertEquals(100f, s.x!!, 1e-4f)
        assertNull(s.y)
    }

    @Test fun `le centre s'accroche au centre de la page`() {
        assertEquals(380f, snap(box, 377f, 0f, targets, 6f).dx, 1e-4f)
    }

    @Test fun `au-dela de la tolerance on reste libre`() {
        val s = snap(box, 50f, -13f, targets, 6f)
        assertEquals(50f, s.dx, 1e-4f)
        assertEquals(-13f, s.dy, 1e-4f)
        assertNull(s.x)
    }
}
