package fr.plumier.notes.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculusTest {
    private fun vaut(expected: String, input: String) = assertEquals(input, expected, Calc.suggest(input))
    private fun compris(expected: String, input: String) = assertEquals(input, expected, Calc.answer(input)?.expression)
    private fun rien(input: String) = assertNull(input, Calc.suggest(input))

    @Test fun `racines, exposants, fractions et valeur absolue`() {
        vaut("3", "∛27 =")
        vaut("2", "⁴√16 =")
        vaut("-2", "³√(-8) =")
        vaut("3", "√[3](27) =")
        vaut("1024", "2¹⁰ =")
        vaut("0,25", "2⁻² =")
        vaut("0,75", "(1)/(4) + (1)/(2) =")
        vaut("3", "|-3| =")
        vaut("4", "||2 - 5| - 7| =")
        rien("2³√8 =")
        rien("√(-4) =")
    }

    @Test fun `angles en radians ou en degrés`() {
        vaut("0,5", "sin(30°) =")
        compris("sin(30°) =", "sin(30°) =")
        compris("sin(π/2) =".replace("/", " / "), "sin(π/2) =")
        compris("sin(30) (rad) =", "sin(30) =")
        compris("cos 0 + 1 (rad) =".replace(" + ", " + "), "cos 0 + 1 =")
        vaut("0,5235987756", "arcsin(0,5) =")
        vaut("0,5235987756", "sin⁻¹(0,5) =")
        vaut("1,047197551", "arccos(0,5) =")
        vaut("0,7853981634", "arctan(1) =")
        compris("arctan(1) (rad) =", "arctan(1) =")
        vaut("1", "sin²(1) + cos²(1) =")
        vaut("1", "tan(45°) =")
        rien("arcsin(2) =")
    }

    @Test fun `dérivées symboliques et en un point`() {
        vaut("2x + 3", "(x^2+3x)' =")
        vaut("2x + 3", "(x² + 3x)′ =")
        vaut("cos(x)", "d/dx(sin(x)) =")
        vaut("-sin(x)", "d/dx(cos x) =")
        vaut("1/x", "d/dx(ln(x)) =")
        vaut("2cos(2x)", "d/dx(sin(2x)) =")
        vaut("6", "d/dx(x^2) x=3 =")
        vaut("6", "(x^2)' x = 3 =")
        compris("d/dx(x^2) en x = 3 =", "d/dx(x^2) pour x=3 =")
        rien("d/dx(ln(x)) x=-1 =")
        rien("d/dx(|x|) x=0 =")
        vaut("2x", "d/dx x^(2) =")
        rien("d/dx x^2 + 1 =")
        rien("d/dx =")
        rien("(x^2)' + 1 =")
    }

    @Test fun `intégrales définies sous leurs trois formes`() {
        vaut("0,33333333", "∫(0,1) x^2 dx =")
        vaut("0,33333333", "∫_0^1 x^2 dx =")
        vaut("0,33333333", "∫ de 0 à 1 x^2 dx =")
        vaut("2", "∫_0^π sin(x) dx =")
        vaut("2", "∫_(0)^(π) (sin(x)) dx =")
        vaut("-0,5", "∫_1^0 x dx =")
        vaut("0,125", "∫(0;0,5) x dx =")
        vaut("0", "∫_(-1)^1 x^3 dx =")
        vaut("1,5707963", "∫_(-1)^1 √(1 - x²) dx =")
        compris("∫ de 0 à 1 x^2 dx =", "∫_0^1 x^2 dx =")
    }

    @Test fun `intégrales refusées`() {
        rien("∫_(-1)^1 1/x dx =")
        rien("∫ de -1 à 1 1/x dx =")
        rien("∫_0^1 1/x dx =")
        rien("∫_0^1 1/(x - 0,3333) dx =")
        rien("∫_0^1 1/(x - 0,3)^2 dx =")
        rien("∫_0^2 tan(x) dx =")
        rien("∫_(-1)^1 ln(x) dx =")
        rien("∫_0^1 sin(100000x) dx =")
        rien("∫_0^1 x^2 =")
        rien("∫_0 x dx =")
        rien("∫_0^x x dx =")
    }

    @Test fun primitives() {
        vaut("x^3/3 + C", "∫ x^2 dx =")
        vaut("x^2 + x + C", "∫ 2x + 1 dx =")
        vaut("ln(|x|) + C", "∫ 1/x dx =")
        vaut("-cos(x) + C", "∫ sin(x) dx =")
        vaut("sin(2x)/2 + C", "∫ cos(2x) dx =")
        vaut("exp(x) + C", "∫ exp(x) dx =")
        vaut("e^x + C", "∫ e^x dx =")
        vaut("3sin(x) + x^2/2 + C", "∫ 3cos(x) + x dx =")
        rien("∫ x sin(x) dx =")
        rien("∫ exp(x^2) dx =")
        rien("∫ tan(x) dx =")
    }

    @Test fun `texte ordinaire et dates`() {
        rien("12/03/2024 =")
        rien("12-03-2024 =")
        rien("2024-03-12 =")
        rien("Réunion du 12/03/24 =")
        rien("Bonjour =")
        rien("cosinus 3 =")
        rien("sin 30 kg + 1 =")
    }

    @Test fun `lecture manuscrite d'une valeur absolue`() {
        assertEquals("3", Calc.suggestAny(listOf("|-3| ="))!!.result)
    }
}
