package fr.plumier.notes.text

import fr.plumier.notes.geometry.Box
import fr.plumier.notes.model.PAGE_W
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfWordsTest {
    /** Chaîne posée à partir de [x] sur la ligne de base [y] : 5 points par caractère, police de 10. */
    private fun glyphs(s: String, x: Float, y: Float) = s.mapIndexed { i, c -> Glyph(c.toString(), x + 5f * i, y, 5f, 10f) }

    // deux colonnes sur deux lignes, dans l'ordre que donne le tri par position
    private val words: List<PdfWord> = run {
        val raw = splitWords(glyphs("un deux", 0f, 20f)) + splitWords(glyphs("droite", 200f, 20f)) +
            splitWords(glyphs("trois", 0f, 35f)) + splitWords(glyphs("fin", 200f, 35f))
        val ranks = lineRanks(raw)
        raw.mapIndexed { i, w -> PdfWord(w.text, w.box, ranks[i]) }
    }

    @Test
    fun decoupeEnMotsEtLignes() {
        assertEquals(listOf("un", "deux", "droite", "trois", "fin"), words.map { it.text })
        assertEquals(listOf(0, 0, 1, 2, 3), words.map { it.line })
        assertEquals(Box(15f, 12f, 35f, 22.2f), words[1].box)
    }

    @Test
    fun motSousLePoint() {
        assertEquals(1, wordAt(words, 20f, 16f, 0f))
        assertEquals(0, wordAt(words, 11f, 16f, 3f))
        assertEquals(-1, wordAt(words, 100f, 16f, 3f))
    }

    @Test
    fun motLePlusProche() {
        assertEquals(1, nearestWord(words, 100f, 16f))
        assertEquals(2, nearestWord(words, 190f, 16f))
        assertEquals(4, nearestWord(words, 500f, 500f))
        assertEquals(-1, nearestWord(emptyList(), 0f, 0f))
    }

    @Test
    fun selectionALEnversSurPlusieursLignes() {
        assertEquals("deux\ndroite\ntrois", wordsText(words, 3, 1))
        assertEquals(wordsText(words, 1, 3), wordsText(words, 3, 1))
        assertEquals(listOf(Box(0f, 12f, 35f, 22.2f)), wordsBoxes(words, 1, 0))
        assertEquals(3, wordsBoxes(words, 3, 1).size)
        assertEquals("", wordsText(emptyList(), 0, 0))
    }

    @Test
    fun conversionSelonLaRotation() {
        // page de 500 × 1000 points affichée droite : 2 unités de haut pour 1 de large
        val h = PAGE_W * 2f
        val k = PAGE_W / 500f
        near(Box(50f * k, 100f * k, 150f * k, 120f * k), frameToPage(Box(50f, 100f, 150f, 120f), 500f, 1000f, 0, h))
        // Rotate 90 : le haut de la page passe à droite ; affichée en 1000 × 500
        val j = PAGE_W / 1000f
        near(Box(880f * j, 50f * j, 900f * j, 150f * j), frameToPage(Box(50f, 100f, 150f, 120f), 500f, 1000f, 1, PAGE_W / 2f))
    }

    private fun near(a: Box, b: Box) = assertTrue("$a != $b", listOf(a.l - b.l, a.t - b.t, a.r - b.r, a.b - b.b).all { it in -0.01f..0.01f })

    @Test fun nearestWordFollowsVerticalLines() {
        val words = listOf(
            PdfWord("une", Box(100f, 10f, 120f, 50f), 0), PdfWord("fonction", Box(100f, 55f, 120f, 140f), 0),
            PdfWord("le", Box(60f, 10f, 80f, 40f), 1), PdfWord("nombre", Box(60f, 45f, 80f, 120f), 1),
        )
        assertEquals(1, nearestWord(words, 110f, 130f))
        assertEquals(3, nearestWord(words, 70f, 110f))
    }
}
