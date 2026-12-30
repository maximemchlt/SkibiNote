package fr.plumier.notes.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkupTest {
    @Test fun headingsParagraphsAndLists() {
        val b = Markup.parse("# Titre\n\nUne ligne\nsuite.\n\n- un\n  - sous\n2. deux\n\n---\nFin")
        assertEquals(Block.Heading(1, listOf(Span("Titre"))), b[0])
        assertEquals("Une ligne suite.", Markup.plain((b[1] as Block.Para).spans))
        assertEquals(Block.Item(0, "•", listOf(Span("un"))), b[2])
        assertEquals(1, (b[3] as Block.Item).depth)
        assertEquals("2.", (b[4] as Block.Item).marker)
        assertEquals("Fin", Markup.plain((b[5] as Block.Para).spans))
    }

    @Test fun inlineStylesAndRefs() {
        val s = Markup.inline("a **gras** et *italique* voir [[p3]] 2 * 3 * 4")
        assertTrue(s.any { it.bold && it.text == "gras" })
        assertTrue(s.any { it.italic && it.text == "italique" })
        assertTrue(s.any { it.ref == 3 })
        assertEquals("a gras et italique voir (p. 3) 2 * 3 * 4", Markup.plain(s))
        assertEquals("(page 3)", Markup.plain(listOf(Span("", ref = 3))) { "page $it" })
    }

    @Test fun table() {
        val t = Markup.parse("| a | b |\n|---|---|\n| 1 | 2 |")[0] as Block.Table
        assertTrue(t.header)
        assertEquals(2, t.rows.size)
        assertEquals("2", Markup.plain(t.rows[1][1]))
    }

    @Test fun codeFenceKeepsLines() {
        val b = Markup.parse("```\nx = 1\ny = 2\n```")
        assertEquals(2, b.size)
    }
}
