package fr.plumier.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FloatingBarTest {
    @Test
    fun laBarreResteDansLaZone() {
        assertEquals(0, floatPosition(-0.5f, 1000, 200))
        assertEquals(800, floatPosition(1.7f, 1000, 200))
        assertEquals(400, floatPosition(0.5f, 1000, 200))
        assertEquals(0, floatPosition(0.5f, 100, 200)) // plus large que l'écran
        assertEquals(1f, floatFraction(5000f, 1000, 200, 0.2f), 0f)
        assertEquals(0f, floatFraction(-30f, 1000, 200, 0.2f), 0f)
        assertEquals(0.2f, floatFraction(30f, 100, 200, 0.2f), 0f) // sans marge : la position voulue est gardée
    }
}
