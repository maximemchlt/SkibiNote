package fr.plumier.notes.ui

import androidx.compose.ui.unit.IntOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionBarTest {
    private fun at(left: Float, top: Float, right: Float, bottom: Float) =
        selectionBarPosition(left, top, right, bottom, 200, 50, 1000, 800, gap = 10, minTop = 60, margin = 8)

    @Test fun `au-dessus, sinon dessous, toujours dans la zone`() {
        assertEquals(IntOffset(200, 240), at(200f, 300f, 400f, 400f))
        assertEquals(IntOffset(200, 210), at(200f, 80f, 400f, 200f))
        assertEquals(IntOffset(8, 60), at(-500f, 20f, -400f, 30f))
        assertEquals(IntOffset(792, 742), at(2000f, 10f, 2100f, 900f))
    }

    @Test fun `le panneau ne monte que faute de place dessous`() {
        assertFalse(panelOpensAbove(spaceBelow = 700, spaceAbove = 40, wanted = 320))
        assertFalse(panelOpensAbove(spaceBelow = 400, spaceAbove = 700, wanted = 320))
        assertFalse(panelOpensAbove(spaceBelow = 200, spaceAbove = 100, wanted = 320))
        assertTrue(panelOpensAbove(spaceBelow = 60, spaceAbove = 700, wanted = 320))
        assertTrue(panelOpensAbove(spaceBelow = 700, spaceAbove = 330, wanted = 320, preferAbove = true))
        assertFalse(panelOpensAbove(spaceBelow = 700, spaceAbove = 40, wanted = 320, preferAbove = true))
    }
}
