package fr.plumier.notes.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class PagePickTest {
    @Test fun aroundOrdersByDistanceThenIndex() {
        assertEquals(listOf(5, 4, 6, 3, 7), PagePick.around(5, 10, 5))
        assertEquals(listOf(0, 1, 2), PagePick.around(0, 10, 3))
        assertEquals(listOf(9, 8), PagePick.around(9, 10, 2))
    }

    @Test fun aroundNeverExceedsSize() {
        assertEquals(listOf(0, 1), PagePick.around(7, 2, 20).sorted())
        assertEquals(emptyList<Int>(), PagePick.around(0, 0, 5))
    }

    @Test fun rankByWordsFoundThenAppearance() {
        val r = PagePick.rank(listOf(listOf(10L, 11L, 12L), listOf(12L, 11L), listOf(12L)), 10)
        assertEquals(listOf(12L, 11L, 10L), r)
        assertEquals(listOf(12L), PagePick.rank(listOf(listOf(12L, 11L), listOf(12L)), 1))
    }

    @Test fun rankIgnoresDuplicateWithinAWord() {
        assertEquals(listOf(1L, 2L), PagePick.rank(listOf(listOf(1L, 1L, 1L), listOf(2L, 1L)), 5))
    }

    @Test fun wordsFoldedLongEnoughAtMostEight() {
        assertEquals(listOf("equation", "derivee"), PagePick.words("Équation dérivée"))
        assertEquals(8, PagePick.words("aaaa bbbb cccc dddd eeee ffff gggg hhhh iiii jjjj").size)
        assertEquals(emptyList<String>(), PagePick.words("à la de"))
        // ponctuation, apostrophe et pluriel ne cachent pas le mot ; un sigle court suffit s'il est seul
        assertEquals(listOf("photosynthese", "derivee"), PagePick.words("La photosynthèse ? Les dérivées !"))
        assertEquals(listOf("adn"), PagePick.words("L'ADN ?"))
    }

    @Test fun cutKeepsWithinBudget() {
        assertEquals("abc", PagePick.cut("abcdef", 3))
        assertEquals("", PagePick.cut("abc", -5))
        assertEquals("abc", PagePick.cut("abc", 10))
    }
}
