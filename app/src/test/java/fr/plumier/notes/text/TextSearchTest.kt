package fr.plumier.notes.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSearchTest {
    @Test fun foldRemovesAccentsAndCaseKeepingLength() {
        val s = "Éléphant à la Plage, ÇA va ? Œuf ß"
        val f = TextSearch.fold(s)
        assertEquals(s.length, f.length)
        assertEquals("elephant a la plage, ca va ? œuf ß", f)
    }

    @Test fun foldKeepsDecomposedAccentsAlignedToo() {
        // « é » écrit en e + accent combinant : deux caractères, donc deux caractères repliés
        val f = TextSearch.fold("éte")
        assertEquals(4, f.length)
        assertEquals('e', f[0]); assertEquals('t', f[2])
    }

    @Test fun wordsAreFoldedWithoutEmptyOrDuplicates() {
        assertEquals(listOf("ete", "maths"), TextSearch.words("  Été   MATHS\tété "))
        assertTrue(TextSearch.words("   ").isEmpty())
    }

    @Test fun matchesNeedsEveryWord() {
        val page = TextSearch.fold("Le théorème de Pythagore")
        assertTrue(TextSearch.matches(page, TextSearch.words("THEOREME pythagore")))
        assertFalse(TextSearch.matches(page, TextSearch.words("theoreme thales")))
        assertTrue(TextSearch.matches(page, emptyList()))
    }

    @Test fun snippetReturnsNullWithoutMatch() {
        assertNull(TextSearch.snippet("bonjour", listOf("salut")))
        assertNull(TextSearch.snippet("bonjour", emptyList()))
    }

    @Test fun shortTextIsKeptWhole() {
        val s = TextSearch.snippet("Un Été\nau bord", TextSearch.words("ete"))!!
        assertEquals("Un Été au bord", s.text)
        assertEquals(listOf(3..5), s.ranges)
    }

    @Test fun longTextIsCutAroundTheFirstWord() {
        val text = "a".repeat(100) + " cible " + "b".repeat(100)
        val s = TextSearch.snippet(text, listOf("cible"), 40)!!
        assertTrue(s.text.startsWith("…") && s.text.endsWith("…"))
        assertTrue(s.text.length <= 40 + 2)
        val r = s.ranges.single()
        assertEquals("cible", s.text.substring(r.first, r.last + 1))
    }

    @Test fun rangesCoverEveryWordOccurrenceAndMergeOverlaps() {
        val s = TextSearch.snippet("Chat chat CHAT et chien", TextSearch.words("chat ch"))!!
        // « ch » est dans « chat » : une seule zone par mot, et « chien » compte pour « ch »
        assertEquals(listOf(0..3, 5..8, 10..13, 18..19), s.ranges)
    }

    @Test fun matchAtTheEndDoesNotAddATail() {
        val text = "x".repeat(200) + " fin"
        val s = TextSearch.snippet(text, listOf("fin"), 30)!!
        assertTrue(s.text.startsWith("…"))
        assertFalse(s.text.endsWith("…"))
        assertNotNull(s.ranges.singleOrNull())
    }
}
