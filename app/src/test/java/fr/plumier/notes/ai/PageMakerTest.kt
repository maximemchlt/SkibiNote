package fr.plumier.notes.ai

import fr.plumier.notes.geometry.TextHeight
import fr.plumier.notes.model.PAGE_H
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

class PageMakerTest {
    /** Mesure simulée : 0,5 × la taille par caractère, 1,3 × la taille par ligne. */
    private val h: TextHeight = { t ->
        val perLine = max(1, (t.w / (t.size * 0.5f)).toInt())
        val lines = t.text.split('\n').sumOf { max(1, ceil(it.length / perLine.toFloat()).toInt()) }
        lines * t.size * 1.3f
    }

    private fun inPage(pages: List<Page>, hh: TextHeight = h) {
        for (p in pages) for (t in p.texts) {
            assertTrue("x ${t.x}", t.x >= 0f)
            assertTrue("x+w ${t.x + t.w}", t.x + t.w <= PAGE_W)
            assertTrue("y ${t.y}", t.y >= 0f)
            assertTrue("y+h ${t.y + hh(t)} pour « ${t.text.take(30)} »", t.y + hh(t) <= PAGE_H + 0.01f)
        }
    }

    private fun idsAreZero(pages: List<Page>) {
        for (p in pages) {
            assertEquals(0L, p.id)
            assertTrue(p.strokes.all { it.id == 0L } && p.texts.all { it.id == 0L } && p.images.isEmpty())
        }
    }

    @Test fun veryLongTextIsPaginatedWithoutLoss() {
        val words = (1..20000).map { "mot$it" }
        val pages = PageMaker.document("Titre", words.joinToString(" "), h)
        assertTrue(pages.size > 5)
        inPage(pages); idsAreZero(pages)
        val back = pages.flatMap { it.texts }.drop(1).flatMap { it.text.split(Regex("\\s+")) }.filter { it.isNotEmpty() }
        assertEquals(words, back)
    }

    @Test fun veryLongWordIsKept() {
        val word = "a".repeat(5000)
        val pages = PageMaker.document("", "début $word fin", h)
        inPage(pages)
        assertEquals("début${word}fin".length, pages.flatMap { it.texts }.joinToString("") { it.text.replace(" ", "") }.length)
    }

    @Test fun mixedMarkdownStaysInPage() {
        val md = buildString {
            for (i in 1..40) append("## Partie $i\n\nTexte de la partie $i. ".plus("blabla ".repeat(60))).append("\n\n- point un\n- point deux voir [[p2]]\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n")
        }
        val pages = PageMaker.document("Cours", md, h)
        assertTrue(pages.size > 1)
        inPage(pages)
        assertTrue(pages.flatMap { it.texts }.any { it.text.contains("(p. 2)") })
        assertTrue(pages.flatMap { it.texts }.any { it.text.contains("---+---") || it.text.contains("-+-") })
    }

    @Test fun blankTextGivesNoPage() {
        assertTrue(PageMaker.document("", "  \n ", h).isEmpty())
        assertTrue(PageMaker.cards(Cards(emptyList()), "x", h).isEmpty())
        assertTrue(PageMaker.plot(Plot(emptyList()), "x", h).isEmpty())
        assertTrue(PageMaker.diagram(Diagram("x", emptyList(), emptyList()), h).isEmpty())
    }

    @Test fun cardsAreFramed() {
        val cards = Cards((1..30).map { Card("Question $it", "Réponse $it", if (it % 2 == 0) 3 else 0) })
        val pages = PageMaker.cards(cards, "Fiches", h)
        assertTrue(pages.size > 1)
        inPage(pages); idsAreZero(pages)
        assertEquals(30, pages.sumOf { p -> p.texts.count { it.text.startsWith("Question") } })
        assertTrue(pages.all { it.strokes.isNotEmpty() })
        assertTrue(pages.flatMap { it.texts }.any { it.text.endsWith("(p. 3)") })
    }

    @Test fun quizPutsAnswersAtTheEnd() {
        val quiz = Quiz((1..5).map { QuizItem("Q$it ?", listOf("oui", "non", "peut-être"), it % 3, "parce que $it", 2) })
        val pages = PageMaker.quiz(quiz, "QCM", h)
        inPage(pages); idsAreZero(pages)
        val last = pages.last().texts.joinToString("\n") { it.text }
        assertTrue(last.startsWith("Réponses"))
        assertTrue(last.contains("1. B. non — parce que 1 (p. 2)"))
        assertFalse(pages.dropLast(1).any { p -> p.texts.any { it.text.startsWith("Réponses") } })
        assertTrue(pages.first().texts.any { it.text.contains("A. oui") })
    }

    @Test fun openQuestionsAnswersAtTheEnd() {
        val pages = PageMaker.openQuestions(OpenQuestions(listOf(OpenItem("Pourquoi ?", "Parce que.", 0))), "Questions", h)
        assertEquals(2, pages.size)
        assertTrue(pages[1].texts.any { it.text.contains("1. Parce que.") })
    }

    private val plotBottom = 720f
    private val plotTop = 120f
    private val curveStrokes = { p: Page -> p.strokes.filter { it.widthDp == 2.5f } }

    private fun assertNoVerticalJump(page: Page) {
        for (s in curveStrokes(page)) for ((a, b) in s.points.zipWithNext()) {
            assertTrue("saut ${a.y} -> ${b.y}", abs(b.y - a.y) < 0.9f * (plotBottom - plotTop))
            assertTrue(a.y in plotTop - 0.5f..plotBottom + 0.5f)
        }
    }

    @Test fun plotCutsAtDiscontinuities() {
        for (expr in listOf("1/x", "tan(x)", "1/(x^2)", "1/(x-1)+x")) {
            val pages = PageMaker.plot(Plot(listOf(Curve("f", expr)), -5.0, 5.0), "Courbe", h)
            assertEquals(1, pages.size)
            inPage(pages); idsAreZero(pages)
            assertTrue(expr, curveStrokes(pages[0]).size >= 2) // coupée en plusieurs morceaux
            assertNoVerticalJump(pages[0])
        }
    }

    @Test fun plotWithInfiniteValuesDoesNotCrash() {
        val pages = PageMaker.plot(Plot(listOf(Curve("", "1/0"), Curve("", "ln(x)"), Curve("", "sqrt(1-x^2)")), -3.0, 3.0), "", h)
        assertEquals(1, pages.size)
        inPage(pages)
        assertNoVerticalJump(pages[0])
        assertTrue(curveStrokes(pages[0]).isNotEmpty()) // ln(x) et le demi-cercle existent
    }

    @Test fun flatCurveGetsConstantScale() {
        val page = PageMaker.plot(Plot(listOf(Curve("c", "3")), -2.0, 2.0), "", h)[0]
        val s = curveStrokes(page).single()
        assertTrue(s.points.all { abs(it.y - s.points[0].y) < 0.01f })
        assertEquals((plotTop + plotBottom) / 2, s.points[0].y, 1f)
        val flatZero = PageMaker.plot(Plot(listOf(Curve("", "0")), 0.0, 1.0), "", h)[0]
        assertEquals(1, curveStrokes(flatZero).size)
    }

    @Test fun plotToleratesBadInput() {
        val pages = PageMaker.plot(Plot(listOf(Curve("", "x^2"), Curve("mauvaise", "2 +")), Double.NaN, Double.POSITIVE_INFINITY), "T", h)
        assertEquals(1, pages.size)
        assertTrue(pages[0].texts.any { it.text.contains("non comprise") })
        assertEquals(1, curveStrokes(pages[0]).size)
        assertEquals(1, PageMaker.plot(Plot(listOf(Curve("", "x")), 5.0, -5.0), "", h).size) // bornes inversées
        assertEquals(1, PageMaker.plot(Plot(listOf(Curve("", "x")), 1.0, 1.0), "", h).size) // bornes égales
    }

    private fun labels(pages: List<Page>) = pages.flatMap { it.texts }.map { it.text }

    @Test fun diagramWithCycleAndIsolatedNode() {
        val d = Diagram(
            "Cycle", listOf(DiagramNode("a", "Alpha"), DiagramNode("b", "Beta"), DiagramNode("c", "Gamma"), DiagramNode("d", "Seul")),
            listOf(DiagramEdge("a", "b", "vers"), DiagramEdge("b", "c", ""), DiagramEdge("c", "a", "retour")),
        )
        val pages = PageMaker.diagram(d, h)
        assertEquals(1, pages.size)
        inPage(pages); idsAreZero(pages)
        for (l in listOf("Alpha", "Beta", "Gamma", "Seul", "vers", "retour")) assertTrue(l, l in labels(pages))
        // 4 cadres + 3 flèches
        assertEquals(7, pages[0].strokes.size)
        // Alpha au-dessus de Beta au-dessus de Gamma ; le nœud isolé tout en bas
        fun y(l: String) = pages[0].texts.first { it.text == l }.y
        assertTrue(y("Alpha") < y("Beta") && y("Beta") < y("Gamma") && y("Gamma") < y("Seul"))
    }

    @Test fun diagramBoxesNeverOverlap() {
        val nodes = (1..12).map { DiagramNode("n$it", "Nœud $it") }
        val edges = (2..12).map { DiagramEdge("n1", "n$it", "") }
        val pages = PageMaker.diagram(Diagram("Étoile", nodes, edges), h)
        inPage(pages)
        for (p in pages) {
            val boxes = p.strokes.filter { it.points.size == 5 && it.points[0] == it.points[4] }
                .map { s -> floatArrayOf(s.points.minOf { it.x }, s.points.minOf { it.y }, s.points.maxOf { it.x }, s.points.maxOf { it.y }) }
            for (i in boxes.indices) for (j in i + 1 until boxes.size) {
                val a = boxes[i]; val b = boxes[j]
                assertTrue("recouvrement", a[2] <= b[0] + 0.01f || b[2] <= a[0] + 0.01f || a[3] <= b[1] + 0.01f || b[3] <= a[1] + 0.01f)
            }
        }
    }

    @Test fun hugeDiagramIsSpreadOverPagesWithoutLoss() {
        val nodes = (1..120).map { DiagramNode("n$it", "Étape numéro $it du schéma") }
        val edges = (1 until 120).map { DiagramEdge("n$it", "n${it + 1}", "") }
        val pages = PageMaker.diagram(Diagram("Long", nodes, edges), h)
        assertTrue(pages.size > 1)
        inPage(pages); idsAreZero(pages)
        val all = labels(pages)
        for (i in 1..120) assertTrue("Étape numéro $i du schéma" in all)
        assertTrue(all.any { it.startsWith("Liens entre les pages") })
    }

    @Test fun mediumDiagramIsShrunkToOnePage() {
        val nodes = (1..14).map { DiagramNode("n$it", "Étape $it") }
        val edges = (1 until 14).map { DiagramEdge("n$it", "n${it + 1}", "") }
        val pages = PageMaker.diagram(Diagram("", nodes, edges), h)
        inPage(pages)
        assertEquals(1, pages.size)
        assertTrue(pages[0].texts.all { it.size < 18f }) // réduit
    }

    @Test fun diagramWithOnlyIsolatedNodes() {
        val pages = PageMaker.diagram(Diagram("", (1..7).map { DiagramNode("$it", "N$it") }, emptyList()), h)
        assertEquals(1, pages.size)
        assertEquals(7, pages[0].strokes.size)
    }
}
