package fr.plumier.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LatexSnippetsTest {
    @Test fun curseurDansLeTrou() = assertEquals("a+\\sqrt{}" to 8, insertSnippet("a+", 2, 2, "\\sqrt{§}"))

    @Test fun sélectionEnveloppée() = assertEquals("\\frac{x}{}+1" to 7, insertSnippet("x+1", 1, 0, "\\frac{§}{}"))

    @Test fun symboleSimple() = assertEquals("a\\pi b" to 5, insertSnippet("ab", 1, 1, "\\pi "))
}
