package fr.plumier.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class CoversTest {
    @Test
    fun teinteToujoursOpaque() {
        val repli = 0xFF1D4ED8.toInt()
        for (cover in 1..6) assertEquals(0xFF, coverTintArgb(cover, repli) ushr 24)
        assertEquals(0xFF15803D.toInt(), coverTintArgb(0xFF15803D.toInt(), repli))
        assertEquals(repli, coverTintArgb(0, repli))
        assertEquals(repli, coverTintArgb(7, repli))
    }

    @Test
    fun imageReduiteSansPasserSousLaCible() {
        assertEquals(1, sampleSize(500, 500, 400))
        assertEquals(4, sampleSize(3000, 1600, 400))
        assertEquals(1, sampleSize(-1, -1, 400))
    }
}
