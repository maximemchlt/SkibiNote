package fr.plumier.notes.text

import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class InkLinesTest {
    private var nextId = 1L

    /** Trait dont la boîte englobante est exactement (x0, y0)-(x1, y1). */
    private fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, tool: ToolKind = ToolKind.PEN, id: Long = nextId++) =
        Stroke(id, tool, 0, 2f, listOf(StrokePoint(x0, y0, 1f, 0f), StrokePoint(x1, y1, 1f, 0f)))

    /** [n] lettres de 10 × 14 unités, centrées sur [cy], la première en [x]. */
    private fun letters(n: Int, x: Float, cy: Float) = List(n) { stroke(x + it * 14, cy - 7, x + it * 14 + 10, cy + 7) }

    private fun ids(g: List<List<Stroke>>) = g.map { l -> l.map { it.id } }

    @Test fun emptyAndHighlighterOnlyGiveNoLine() {
        assertTrue(InkLines.group(emptyList()).isEmpty())
        assertTrue(InkLines.group(listOf(stroke(0f, 0f, 100f, 20f, ToolKind.HIGHLIGHTER))).isEmpty())
    }

    @Test fun twoLinesComeTopFirstAndLeftToRightWhateverTheInputOrder() {
        val a = letters(6, 50f, 100f); val b = letters(6, 50f, 130f)
        val shuffled = (a + b).shuffled(Random(3))
        assertEquals(listOf(a.map { it.id }, b.map { it.id }), ids(InkLines.group(shuffled)))
    }

    @Test fun closeLinesStaySeparate() {
        val a = letters(8, 50f, 100f); val b = letters(8, 50f, 122f) // 22 unités d'écart pour 14 de hauteur
        assertEquals(listOf(a.map { it.id }, b.map { it.id }), ids(InkLines.group(b + a)))
    }

    @Test fun dotsAndAccentsJoinTheirOwnLineNotTheNeighbour() {
        val a = letters(6, 50f, 100f); val b = letters(6, 50f, 130f)
        val dotA = stroke(80f, 83f, 83f, 86f)    // au-dessus de la ligne A
        val dotB = stroke(80f, 117f, 83f, 120f)  // entre les deux lignes, mais plus près de B
        val accentB = stroke(106f, 115f, 112f, 119f)
        val g = InkLines.group(a + b + dotA + dotB + accentB)
        assertEquals(2, g.size)
        assertTrue(dotA in g[0])
        assertTrue(dotB in g[1] && accentB in g[1])
        assertEquals(7, g[0].size); assertEquals(8, g[1].size)
    }

    @Test fun aDotIsReadAtItsPlaceInTheLine() {
        val l = letters(4, 50f, 100f)               // x : 50, 64, 78, 92
        val dot = stroke(70f, 83f, 73f, 86f)        // au-dessus de la lettre 2 (64..74)
        assertEquals(listOf(l[0], l[1], dot, l[2], l[3]), InkLines.group(l + dot).single())
    }

    @Test fun aDescenderTouchingTheNextLineKeepsItsOwnLine() {
        val a = letters(6, 50f, 100f); val b = letters(6, 50f, 130f)
        val g = stroke(100f, 95f, 108f, 122f)       // jambage de la ligne A jusque dans la ligne B
        val groups = InkLines.group(a + b + g)
        assertEquals(2, groups.size)
        assertTrue(g in groups[0])
        assertEquals(6, groups[1].size)
    }

    @Test fun aTallFirstLetterStaysWithItsWord() {
        // « lune » et « lle » : mesures relevées sur l'émulateur
        val lune = listOf(stroke(200f, 200f, 225f, 335f), stroke(260f, 280f, 308f, 335f), stroke(340f, 280f, 384f, 335f), stroke(415f, 280f, 462f, 337f))
        assertEquals(4, InkLines.group(lune).single().size)
        val lle = listOf(stroke(50f, 76f, 55f, 107f), stroke(64f, 76f, 69f, 107f)) + letters(3, 78f, 100f)
        assertEquals(5, InkLines.group(lle).single().size)
        // et la ligne du dessous reste à part
        val below = letters(5, 50f, 130f)
        assertEquals(2, InkLines.group(lle + below).size)
    }

    @Test fun twoFarColumnsAreTwoGroupsPerRow() {
        val l1 = letters(5, 20f, 100f); val r1 = letters(5, 450f, 100f)
        val l2 = letters(5, 20f, 130f); val r2 = letters(5, 450f, 130f)
        assertEquals(listOf(l1, r1, l2, r2).map { l -> l.map { it.id } }, ids(InkLines.group(r2 + l1 + r1 + l2)))
    }

    @Test fun hugeDrawingsAreIgnoredButNotBigWriting() {
        val text = letters(8, 50f, 100f)
        val drawing = stroke(100f, 200f, 600f, 700f)
        assertEquals(listOf(text.map { it.id }), ids(InkLines.group(text + drawing)))
        // une page d'écriture de grande taille garde tous ses traits
        val big = List(6) { stroke(50f + it * 60, 100f, 100f + it * 60, 300f) }
        assertEquals(6, InkLines.group(big).single().size)
    }

    @Test fun onlyTinyStrokesStillMakeALine() {
        val dots = List(3) { stroke(10f + it * 8, 10f, 12f + it * 8, 12f) }
        assertEquals(3, InkLines.group(dots).single().size)
    }

    @Test fun slopingLineStaysOneLine() {
        val l = List(20) { stroke(30f + it * 14, 100f + it * 1.2f - 7, 40f + it * 14, 100f + it * 1.2f + 7) } // 23 unités de dérive
        assertEquals(1, InkLines.group(l).size)
    }
}
