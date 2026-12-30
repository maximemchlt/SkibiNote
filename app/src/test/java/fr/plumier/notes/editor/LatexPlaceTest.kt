package fr.plumier.notes.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LatexPlaceTest {
    @Test fun centrée() = assertEquals(LatexPlace(350f, 480f, 1f), placeLatex(400f, 500f, 100f, 40f, 1131f))

    @Test fun ramenéeDansLaPage() = assertEquals(LatexPlace(700f, 0f, 1f), placeLatex(799f, 2f, 100f, 40f, 1131f))

    @Test fun poséeDansLaPlaceLibreLaPlusProche() {
        assertEquals(500f, freeLatexY(500f, 40f, listOf(100f to 200f), 0f, 1000f))
        assertEquals(548f, freeLatexY(500f, 40f, listOf(400f to 520f), 0f, 1000f)) // juste dessous
        assertEquals(372f, freeLatexY(500f, 40f, listOf(400f to 520f, 530f to 900f), 0f, 1000f)) // dessous pris : dessus
        assertEquals(500f, freeLatexY(500f, 40f, listOf(0f to 1000f), 0f, 1000f)) // tout est pris
    }

    @Test fun réduiteSiPlusLargeQueLaPage() {
        val p = placeLatex(400f, 500f, 1600f, 40f, 1131f)
        assertEquals(0.49f, p.scale, 1e-4f)
        assertTrue(p.x >= 0f && p.x + 1600f * p.scale <= 800f)
    }
}
