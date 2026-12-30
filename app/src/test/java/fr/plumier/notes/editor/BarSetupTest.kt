package fr.plumier.notes.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class BarSetupTest {
    @Test fun orderAlwaysHoldsEveryToolOnce() {
        assertEquals(centreTools, decodeToolOrder(null))
        val o = decodeToolOrder("TEXT,INCONNU,SIDE,LASSO,TEXT")
        assertEquals(listOf(BarButton.TEXT, BarButton.LASSO), o.take(2))
        assertEquals(centreTools.toSet(), o.toSet())
        assertEquals(centreTools.size, o.size)
    }

    @Test fun hiddenButtonsIgnoreUnknownNames() {
        assertEquals(setOf(BarButton.SIDE), decodeHidden("SIDE,RIEN"))
        assertEquals(emptySet<BarButton>(), decodeHidden(""))
    }

    @Test fun movingOutsideTheListChangesNothing() {
        assertEquals(listOf(2, 1, 3), listOf(1, 2, 3).moved(0, 1))
        assertEquals(listOf(1, 2, 3), listOf(1, 2, 3).moved(0, -1))
    }
}
