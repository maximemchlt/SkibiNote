package fr.plumier.notes.text

import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InkLayoutTest {
    private var id = 0L
    private val noms = HashMap<Long, String>()

    private fun trait(nom: String, vararg xy: Int): Stroke {
        val s = Stroke(++id, ToolKind.PEN, 0, 2f, xy.toList().chunked(2).map { StrokePoint(it[0].toFloat(), it[1].toFloat(), 1f, 0f) })
        noms[s.id] = nom
        return s
    }

    /** Signe de 12 de large, lu [nom]. */
    private fun signe(nom: String, x: Int, haut: Int, bas: Int = haut + 30) = trait(nom, x, haut, x + 12, bas)
    private fun barre(x0: Int, x1: Int, y: Int) = trait("-", x0, y, x1, y)

    /** Lecture parfaite : chaque groupe vaut la suite des noms de ses traits, de gauche à droite. */
    private fun lire(s: List<Stroke>): String? {
        val parts = InkLayout.analyze(s) ?: return null
        val reads = InkLayout.leaves(parts).map { g -> listOf(g.sortedBy { it.bounds()[0] }.joinToString("") { noms.getValue(it.id) }) }
        return InkLayout.candidates(parts, reads).firstOrNull()
    }

    @Test fun fraction() {
        assertEquals("(1)/(2) =", lire(listOf(signe("1", 110, 60), barre(100, 135, 100), signe("2", 110, 110))))
    }

    @Test fun `fraction dans une fraction`() {
        val s = listOf(signe("1", 115, 20), barre(105, 140, 60), signe("2", 115, 70), barre(95, 150, 115), signe("3", 115, 125))
        assertEquals("((1)/(2))/(3) =", lire(s))
    }

    @Test fun `un moins, un plus et un divisé restent en ligne`() {
        val s = listOf(
            signe("8", 100, 100), barre(120, 140, 115), signe("2", 150, 100),
            barre(172, 192, 115), trait("", 182, 105, 182, 125), signe("1", 200, 100),
        )
        assertEquals("8-2-1 =", lire(s))
        assertEquals(1, InkLayout.analyze(s)!!.size)
    }

    @Test fun exposant() {
        val s = listOf(signe("x", 100, 100), signe("2", 116, 88, 106), signe("+", 140, 105, 125), signe("1", 160, 100))
        assertEquals("x^(2)+1 =", lire(s))
    }

    @Test fun `signe à moitié en l'air, rien`() {
        assertNull(lire(listOf(signe("2", 100, 100), signe("3", 118, 94, 121))))
    }

    private fun racine() = trait("√", 100, 120, 106, 135, 115, 92, 180, 92)

    @Test fun `racine et racine cubique`() {
        assertEquals("√(16) =", lire(listOf(racine(), signe("1", 125, 100), signe("6", 150, 100))))
        assertEquals("√[3](8) =", lire(listOf(signe("3", 96, 90, 105), racine(), signe("8", 130, 100))))
    }

    private fun integrale() = trait("∫", 130, 60, 124, 50, 118, 60, 112, 150, 106, 160, 100, 150)

    @Test fun `intégrale avec bornes`() {
        val s = listOf(integrale(), signe("1", 128, 30, 48), signe("0", 104, 165, 183), signe("x", 150, 90), signe("d", 180, 90), signe("x", 196, 90))
        assertEquals("∫_(0)^(1) xdx =", lire(s))
    }

    @Test fun `intégrale sans borne, et une seule borne refusée`() {
        val corps = listOf(signe("x", 150, 90), signe("d", 180, 90), signe("x", 196, 90))
        assertEquals("∫ xdx =", lire(listOf(integrale()) + corps))
        assertNull(lire(listOf(integrale(), signe("1", 128, 30, 48)) + corps))
    }

    @Test fun `dérivée d'un carré`() {
        val s = listOf(
            signe("d", 118, 60), barre(98, 150, 100), signe("d", 105, 110), signe("x", 128, 110),
            signe("x", 165, 85), signe("2", 182, 72, 90),
        )
        assertEquals("d/dxx^(2) =", lire(s))
        assertEquals("2x", Calc.suggestAny(listOf(lire(s)!!))!!.result)
    }

    @Test fun `somme de fractions, dans les deux ordres de largeur`() {
        for (extra in listOf(0, 10)) {
            val s = listOf(
                signe("1", 110, 60), barre(100, 135, 100), signe("2", 110, 110),
                trait("+", 150, 100, 166, 100), trait("", 158, 92, 158, 108),
                signe("3", 190, 60), barre(180, 215 + extra, 100), signe("4", 190, 110),
            )
            assertEquals("1,25", Calc.suggestAny(listOf(lire(s)!!))!!.result)
        }
    }

    @Test fun `un petit signe en hauteur juste après une fraction est ambigu`() {
        assertNull(lire(listOf(signe("1", 110, 60), barre(100, 135, 100), signe("2", 110, 110), signe("2", 140, 60, 78))))
    }

    @Test fun `le calcul assemblé est calculé`() {
        val s = listOf(signe("1", 110, 60), barre(100, 135, 100), signe("4", 110, 110))
        assertEquals("0,25", Calc.suggestAny(listOf(lire(s)!!))!!.result)
    }

    @Test fun `un nombre devant une fraction est ambigu`() {
        assertNull(lire(listOf(signe("1", 70, 85), signe("1", 110, 60), barre(100, 135, 100), signe("2", 110, 110))))
    }

    @Test fun `le déclenchement rattache numérateur, dénominateur et bornes`() {
        // créé après le reste : le « = » doit être parmi les traits les plus récents
        fun egal(x: Int) = listOf(barre(x, x + 20, 100), barre(x, x + 20, 112))
        val fraction = listOf(signe("1", 110, 60), barre(100, 135, 106), signe("2", 110, 116)).let { it + egal(150) }
        val f = InkCalc.find(fraction, fraction.last())
        assertEquals(3, f!!.strokes.size)
        assertNotNull(f.layout)

        val integrale = listOf(
            integrale(), signe("1", 128, 30, 48), signe("0", 104, 165, 183), signe("x", 150, 90), signe("d", 180, 90), signe("x", 196, 90),
        ).let { it + egal(220) }
        assertEquals(6, InkCalc.find(integrale, integrale.last())!!.strokes.size)
    }
}
