package fr.plumier.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class UiScaleTest {
    @Test
    fun cleanScaleBornesEtPas() {
        assertEquals(80, cleanScale(0))
        assertEquals(80, cleanScale(82))
        assertEquals(85, cleanScale(83))
        assertEquals(95, cleanScale(97))
        assertEquals(100, cleanScale(98))
        assertEquals(140, cleanScale(999))
    }
}
