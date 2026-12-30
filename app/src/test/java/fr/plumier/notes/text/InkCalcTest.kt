package fr.plumier.notes.text

import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InkCalcTest {
    private var id = 0L

    private fun trait(x0: Float, y0: Float, x1: Float, y1: Float, tool: ToolKind = ToolKind.PEN) =
        Stroke(++id, tool, 0, 2f, listOf(StrokePoint(x0, y0, 1f, 0f), StrokePoint(x1, y1, 1f, 0f)))

    /** « 1 1 » puis « = », chiffres de 30 de haut. */
    private fun calcul() = listOf(trait(100f, 100f, 102f, 130f), trait(125f, 100f, 127f, 130f), trait(150f, 110f, 170f, 110f), trait(150f, 120f, 170f, 121f))

    @Test fun `un égal après des chiffres`() {
        val s = calcul()
        val f = InkCalc.find(s, s.last())
        assertNotNull(f)
        assertEquals(listOf(1L, 2L), f!!.strokes.map { it.id })
        assertEquals(170f, f.right)
        assertEquals(30f, f.height)
    }

    @Test fun `barre du haut tracée en dernier, de droite à gauche`() {
        val s = listOf(trait(125f, 100f, 127f, 130f), trait(150f, 120f, 170f, 120f), trait(170f, 110f, 150f, 110f))
        assertNotNull(InkCalc.find(s, s.last()))
    }

    @Test fun `un moins isolé ne déclenche pas`() {
        val s = listOf(trait(100f, 100f, 102f, 130f), trait(120f, 115f, 140f, 115f))
        assertNull(InkCalc.find(s, s.last()))
    }

    @Test fun `un trait de fraction ne déclenche pas`() {
        val s = listOf(trait(110f, 60f, 111f, 90f), trait(100f, 100f, 125f, 100f), trait(110f, 110f, 111f, 140f))
        assertNull(InkCalc.find(s, s[1]))
        val avecEgal = s + trait(140f, 95f, 160f, 95f) + trait(140f, 105f, 160f, 105f)
        // suivie d'un « = », la fraction est désormais comprise (voir InkLayoutTest)
        assertNotNull(InkCalc.find(avecEgal, avecEgal.last())!!.layout)
    }

    @Test fun `rien sans écriture à gauche ou avec de l'écriture à droite`() {
        val seul = listOf(trait(150f, 110f, 170f, 110f), trait(150f, 120f, 170f, 120f))
        assertNull(InkCalc.find(seul, seul.last()))
        val suite = calcul()
        assertNull(InkCalc.find(suite + trait(185f, 100f, 186f, 130f), suite.last()))
    }

    @Test fun `un exposant entre le chiffre et un petit égal`() {
        // tailles relevées sur un essai réel : chiffre de 60, exposant de 36, « = » de 30 de large
        val s = listOf(trait(750f, 295f, 790f, 235f), trait(800f, 241f, 822f, 205f), trait(850f, 262f, 880f, 262f), trait(850f, 277f, 880f, 277f))
        val f = InkCalc.find(s, s.last())
        assertEquals(2, f!!.strokes.size)
        assertNotNull(f.layout)
    }

    @Test fun `la ligne du dessus et le surligneur sont ignorés`() {
        val s = listOf(trait(100f, 40f, 102f, 70f), trait(90f, 115f, 140f, 115f, ToolKind.HIGHLIGHTER)) + calcul()
        assertEquals(2, InkCalc.find(s, s.last())!!.strokes.size)
    }
}
