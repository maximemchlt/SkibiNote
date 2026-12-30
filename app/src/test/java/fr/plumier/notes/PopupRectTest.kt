package fr.plumier.notes

import fr.plumier.notes.ui.PopupRect
import fr.plumier.notes.ui.popupRect
import org.junit.Assert.assertEquals
import org.junit.Test

class PopupRectTest {
    private val n = Float.NaN

    @Test fun `au départ en bas à droite`() {
        assertEquals(PopupRect(450f, 360f, 550f, 440f), popupRect(n, n, n, n, 1000f, 800f, false))
    }

    @Test fun `sur téléphone toute la largeur et la moitié basse`() {
        assertEquals(PopupRect(0f, 350f, 360f, 350f), popupRect(n, n, n, n, 360f, 700f, true))
    }

    @Test fun `reste dans l'écran`() {
        assertEquals(PopupRect(600f, 0f, 400f, 300f), popupRect(5000f, -20f, 400f, 300f, 1000f, 800f, false))
        assertEquals(PopupRect(0f, 0f, 200f, 100f), popupRect(10f, 10f, 50f, 50f, 200f, 100f, false))
    }
}
