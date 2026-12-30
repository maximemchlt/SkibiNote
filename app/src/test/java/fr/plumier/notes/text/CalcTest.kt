package fr.plumier.notes.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalcTest {
    private fun vaut(expected: String, input: String) = assertEquals(input, expected, Calc.suggest(input))
    private fun rien(input: String) = assertNull(input, Calc.suggest(input))

    @Test fun `opérations courantes`() {
        vaut("47", "12 + 35 =")
        vaut("47", "12+35=  ")
        vaut("12", "3 x 4 =")
        vaut("12", "3X4=")
        vaut("14", "2 × (3 + 4) =")
        vaut("4", "12 : 3 =")
        vaut("4", "12 ÷ 3 =")
        vaut("-2", "3 − 5 =")
        vaut("25", "5² =")
        vaut("9", "√81 =")
        vaut("10", "20 % × 50 =")
    }

    @Test fun `format français`() {
        vaut("0,3", "0,1 + 0,2 =")
        vaut("0", "0,1 × 3 − 0,3 =")
        vaut("0,3333333333", "1 / 3 =")
        vaut("1201", "1 200 + 1 =")
        vaut("97408265472", "123456 × 789012 =")
        vaut("1,5 × 10^16", "1,5 × 10^16 =")
        vaut("2 × 10^-9", "2 : 1000000000 =")
    }

    @Test fun `étiquette devant le calcul`() {
        vaut("15", "Total : 12 + 3 =")
        vaut("15", "Total 12 + 3 =")
    }

    @Test fun `rien à proposer`() {
        rien("12 =")
        rien("-5 =")
        rien("12 + 35")
        rien("y = 2 + 3 =")
        rien("x + 3 =")
        rien("2x + 1 =")
        rien("3a + 2 =")
        rien("1 / 0 =")
        rien("12 35 + 1 =")
        rien("5 kg - 3 =")
        rien("50 + 20 % =")
        rien("(2 + 3 =")
        rien("=")
    }

    @Test fun `écriture mal lue`() {
        val a = Calc.suggestAny(listOf("bonjour", "lO + S ="))!!
        assertEquals("15", a.result)
        assertEquals("10 + 5 =", a.expression)
        assertEquals("7", Calc.suggestAny(listOf("10 — 3 ="))!!.result)
        assertEquals("12 × 2 =", Calc.suggestAny(listOf("12x2="))!!.expression)
        assertNull(Calc.suggestAny(listOf("Sol + 1 =")))
    }
}
