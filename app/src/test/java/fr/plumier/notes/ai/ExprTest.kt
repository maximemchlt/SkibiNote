package fr.plumier.notes.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.PI

class ExprTest {
    private fun ev(s: String, x: Double = 0.0) = Expr.parse(s).eval(x)

    @Test fun precedenceAndPower() {
        assertEquals(14.0, ev("2+3*4"), 1e-9)
        assertEquals(-9.0, ev("-x^2", 3.0), 1e-9)
        assertEquals(512.0, ev("2^3^2"), 1e-9)
        assertEquals(0.125, ev("2^-3"), 1e-9)
        assertEquals(2.0, ev("8/2/2"), 1e-9)
    }

    @Test fun implicitMultiplication() {
        assertEquals(8.0, ev("2x", 4.0), 1e-9)
        assertEquals(8.0, ev("(x+1)(x-1)", 3.0), 1e-9)
        assertEquals(6.0, ev("3(2)"), 1e-9)
        assertEquals(2 * PI, ev("2pi"), 1e-9)
        assertEquals(2.0 * Math.sin(2.0), ev("xsin(x)", 2.0) , 1e-9)
        assertEquals(50.0, ev("2x^2", 5.0), 1e-9)
    }

    @Test fun functionsAndConstants() {
        assertEquals(1.0, ev("sin(pi/2)"), 1e-9)
        assertEquals(6.0, ev("sqrt(16)+abs(-2)"), 1e-9)
        assertEquals(2.0, ev("log(100)"), 1e-9)
        assertEquals(1.0, ev("ln(e)"), 1e-9)
        assertEquals(1.0, ev("e^x", 0.0), 1e-9)
        assertEquals(1.0, ev("exp(0)"), 1e-9)
    }

    @Test fun unicodeAndPrefix() {
        assertEquals(9.0, ev("y = x²", 3.0), 1e-9)
        assertEquals(6.0, ev("2×3"), 1e-9)
        assertEquals(3.0, ev("√9"), 1e-9)
        assertEquals(2.5, ev("5/2"), 1e-9)
        assertEquals(5.0, ev("2,5*2"), 1e-9)
    }

    @Test fun outOfDomainGivesNanOrInfinity() {
        assertTrue(ev("1/x", 0.0).isInfinite())
        assertTrue(ev("ln(x)", -1.0).isNaN())
    }

    @Test fun badExpressionsExplainThemselves() {
        for (s in listOf("", "2+", "(1+2", "foo(3)", "3 \$ 4", "sin", "1+)", "2 3 )")) {
            try { Expr.parse(s); fail("« $s » aurait dû être refusée") } catch (e: ExprException) { assertTrue(e.message!!.isNotBlank()) }
        }
    }

    @Test fun deepNestingIsRefusedNotCrashed() {
        try { Expr.parse("(".repeat(400) + "x" + ")".repeat(400)); fail() } catch (e: ExprException) { /* attendu */ }
    }

    @Test fun functionWithoutParentheses() {
        assertEquals(kotlin.math.sin(3.0), Expr.parse("sin 2x").eval(1.5), 1e-9)
        assertEquals(kotlin.math.sin(1.5) * kotlin.math.cos(1.5), Expr.parse("sin x cos x").eval(1.5), 1e-9)
    }
}
