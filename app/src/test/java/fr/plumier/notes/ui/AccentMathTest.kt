package fr.plumier.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AccentMathTest {
    private val bases = listOf(0xFF0F766E.toInt(), 0xFFF6F8F7.toInt(), 0xFF1B1D1C.toInt(), 0xFF12645C.toInt())
    private val accents = listOf(0xFFFFD400.toInt(), 0xFF808080.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), DEFAULT_CUSTOM_ACCENT, 0xFFFF00FF.toInt())
    private val white = 0xFFFFFFFF.toInt()

    @Test
    fun couleurGriseDonneUnThemeGris() {
        val t = tintArgb(0xFF0F766E.toInt(), 0xFF808080.toInt())
        val r = (t shr 16) and 0xFF
        val g = (t shr 8) and 0xFF
        val b = t and 0xFF
        assertTrue(abs(r - g) <= 2 && abs(g - b) <= 2)
    }

    @Test
    fun clarteGardeeQuelleQueSoitLaTeinte() {
        for (base in bases) for (accent in accents) {
            assertEquals(lightness(base), lightness(tintArgb(base, accent)), 1.0)
        }
    }

    @Test
    fun contrasteNeBougePasAvecLaTeinte() {
        for (accent in accents) {
            val before = contrast(white, 0xFF0F766E.toInt())
            val after = contrast(white, tintArgb(0xFF0F766E.toInt(), accent))
            assertEquals(before, after, 0.2)
        }
    }

    @Test
    fun barreOutilsLisibleAvecTexteBlanc() {
        for (accent in accents) {
            assertTrue(contrast(white, tintArgb(0xFF12645C.toInt(), accent)) >= 4.5)
            assertTrue(contrast(white, tintArgb(0xFF12645C.toInt(), accent, vivid = true)) >= 4.5)
        }
    }

    @Test
    fun iconeVertOuMauveSelonLaTeinte() {
        assertFalse(nearerToViolet(0xFF00FF00.toInt()))
        assertTrue(nearerToViolet(0xFF0000FF.toInt()))
        assertFalse(nearerToViolet(0xFF808080.toInt()))
    }
}
