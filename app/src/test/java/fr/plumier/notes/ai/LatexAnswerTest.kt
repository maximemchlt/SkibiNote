package fr.plumier.notes.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LatexAnswerTest {
    @Test fun emballagesRetirés() {
        for (a in listOf("x^2", " x^2\n", "```latex\nx^2\n```", "\$x^2\$", "$$\n x^2 $$", "\\[x^2\\]", "\\(x^2\\)", "```\n\$\$x^2\$\$\n```", "`x^2`")) {
            assertEquals(a, "x^2", LatexAnswer.clean(a))
        }
        assertEquals("", LatexAnswer.clean("```latex\n```"))
    }

    @Test fun codeIntérieurIntact() = assertEquals("\\left[x\\right] + \\$", LatexAnswer.clean("\\left[x\\right] + \\$"))

    @Test fun consigneProprePourLeLatex() {
        val body = Gemini.body(emptyList(), emptyList(), "q", null, true, 100, LatexAnswer.SYSTEM)
        assertTrue("équation manuscrite" in body)
        assertTrue("jamais en LaTeX" !in body)
    }
}
