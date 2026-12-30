package fr.plumier.notes.geometry

import fr.plumier.notes.ai.Expr
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Plot
import fr.plumier.notes.model.PlotCurve
import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.model.decodePlot
import fr.plumier.notes.model.encodePlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlotGeometryTest {
    private fun shape(kind: ShapeKind) =
        Stroke(1, ToolKind.BALLPOINT, -0x1000000, 2f, shapePoints(kind, 100f, 100f, 500f, 400f), shape = true)

    private val axes = shape(ShapeKind.AXES_XY)
    private fun plot(vararg e: String) = Plot(e.map { PlotCurve(it, -0x10000) }, -10.0, 10.0, -5.0, 5.0)
    private fun turned(s: Stroke) =
        Items(strokes = listOf(s)).transformed(Xf(300f, 250f, degrees = 33f, sx = 1.5f, sy = 0.7f), { 0f }).strokes[0]

    @Test fun `seul un repère xy est traçable, même tourné et étiré`() {
        assertTrue(axes.isPlottable())
        assertTrue(turned(axes).isPlottable())
        ShapeKind.entries.filter { it != ShapeKind.AXES_XY && it != ShapeKind.FREE }.forEach { assertFalse(it.name, shape(it).isPlottable()) }
    }

    @Test fun `la croisée va en zéro sans changer la boîte, au bord si zéro est hors fenêtre`() {
        val s = plotted(axes, plot("x"))
        assertTrue(s.isPlottable())
        assertEquals(300f, s.points[6].x, 0.01f)
        assertEquals(250f, s.points[6].y, 0.01f)
        assertEquals(plotCorners(axes), plotCorners(s))
        val edge = plotted(axes, Plot(emptyList(), 2.0, 10.0, -5.0, 5.0))
        assertTrue(edge.isPlottable())
        assertEquals(100f, edge.points[6].x, 0.01f)
    }

    @Test fun `courbes recadrées, coupées à l'asymptote, une expression fausse n'empêche pas les autres`() {
        val s = plotted(turned(axes), plot("y = 1/x", "((", "f(x) = 0,5x").copy(grid = false))
        val curves = plotItems(s).strokes
        assertEquals(3, curves.size) // deux branches de 1/x et la droite
        val f = axesFrame(s.points)
        for (p in curves.flatMap { it.points }) {
            assertTrue(f.u(p.x, p.y) in -0.001f..1.001f)
            assertTrue(f.v(p.x, p.y) in -0.001f..1.001f)
        }
        assertEquals(1.0, Expr.parse("f(x) = 0,5x").eval(2.0), 1e-9)
    }

    @Test fun `un plot illisible vaut null`() {
        val p = plot("sin(x)")
        assertEquals(p, decodePlot(encodePlot(p)))
        assertNull(decodePlot("{\"curves\":"))
        assertNull(decodePlot(null))
    }
}
