package fr.plumier.notes.text

import fr.plumier.notes.ai.Expr
import fr.plumier.notes.ai.ExprException
import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs
import kotlin.math.round

/** Résultat d'un calcul numérique écrit avec « = » : « 12 + 35 = » donne 47. */
object Calc {
    /** [expression] est ce qui a été compris, à montrer avant d'accepter : « 12 + 35 = ». */
    class Answer(val expression: String, val result: String)

    fun suggest(text: String): String? = answer(text)?.result

    /** Premier candidat de la reconnaissance d'écriture qui forme un calcul, après des corrections prudentes. */
    fun suggestAny(candidates: List<String>): Answer? = candidates.firstNotNullOfOrNull { answer(fixInk(it)) }

    // étiquette en tête (« Total : 12 + 3 ») ; suivie d'un opérateur, elle reste et fait refuser (« cinq - 3 »)
    private val LABEL = Regex("""^(?:[\p{L}'’]+\s+)*\p{L}{2,}\s*:?\s*(?=[\d(√|])""")
    private val FUNCTION = Regex("(?i)arcsin|arccos|arctan|asin|acos|atan|sin|cos|tan|sqrt|abs|ln|log|exp")
    private val THOUSANDS = Regex("""(?<![\d,.])\d{1,3}(?:[ \u00A0\u202F]\d{3})+(?!\d)""")
    private val TIMES = Regex("""(?<=[\d)%²³π°])(\s*)[xX](?=\s*[\d(√π])""")
    // « 50 + 20 % » voudrait dire 60 pour la plupart des gens et 50,2 ici : on ne propose rien
    private val ADDED_PERCENT = Regex("""[+\-]\s*\d+(?:[.,]\d+)?\s*%(?!\s*[×*/÷])""")
    private val PERCENT = Regex("""(\d+(?:[.,]\d+)?)\s*%""")
    private val OPERATION = Regex("""[\d)%²³π°]\s*[-+*/×÷·⋅^]|[√∛⁰¹²³⁴⁵⁶⁷⁸⁹|]|sin|cos|tan|sqrt|abs|ln|log|exp""")
    private val KNOWN = Regex("arcsin|arccos|arctan|asin|acos|atan|sin|cos|tan|sqrt|abs|ln|log|exp|pi|π|e(?=\\s*\\^)")
    private val BINARY = Regex("""(?<=[\d)%²³π°|])\s*([+\-×÷/])\s*""")
    private val DATE = Regex("""(?<![\d,.])(\d{1,2}\s*[-/.]\s*\d{1,2}\s*[-/.]\s*\d{4}|\d{4}-\d{1,2}-\d{1,2}|\d{2}/\d{2}/\d{2})(?![\d,])""")
    internal val LOST_OPERATOR = Regex("""[\d.,]\s+[\d.,]""") // « 12 35 » : Expr en ferait un produit

    fun answer(text: String): Answer? {
        val t = text.trimEnd()
        if (!t.endsWith("=")) return null
        var e = t.dropLast(1).trim()
        if (e.length > 200) return null
        e = e.replace('−', '-')
        if (Calculus.handles(e)) return Calculus.answer(e)
        if ('=' in e || DATE.containsMatchIn(e)) return null
        e = e.replace(LABEL) { if (FUNCTION.containsMatchIn(it.value)) it.value else "" }
        e = e.replace(THOUSANDS) { m -> m.value.filter(Char::isDigit) }
        e = e.replace(TIMES, "$1×").replace(':', '÷')
        if (LOST_OPERATOR.containsMatchIn(e)) return null
        if (!OPERATION.containsMatchIn(e) || ADDED_PERCENT.containsMatchIn(e)) return null
        if (e.replace(KNOWN, "").any(Char::isLetter)) return null
        val parsed = try {
            Expr.parse(e.replace(PERCENT, "($1/100)"))
        } catch (x: ExprException) {
            return null
        }
        val v = parsed.eval(0.0)
        if (!v.isFinite()) return null
        var shown = e.replace('*', '×').replace('.', ',').replace(BINARY, " $1 ")
        if (parsed.tree.needsRadians) shown += RADIANS
        return Answer("$shown =", format(v))
    }

    internal const val RADIANS = " (rad)"

    internal fun format(v: Double, digits: Int = 10): String {
        if (abs(v) < 1e-12) return "0" // reste d'arrondi : 0,1 × 3 − 0,3
        if (v == round(v) && abs(v) < 1e15) return v.toLong().toString()
        val b = BigDecimal(v).round(MathContext(digits)).stripTrailingZeros()
        val exp = b.precision() - b.scale() - 1
        if (exp in -6..9) return b.toPlainString().replace('.', ',')
        return b.movePointLeft(exp).toPlainString().replace('.', ',') + " × 10^$exp"
    }

    private val TOKEN = Regex("""[^\s+\-*/×÷=():,.^%xX√²³°]+""")
    private val LOOKALIKES = mapOf('O' to '0', 'o' to '0', 'l' to '1', 'I' to '1', '|' to '1', 'S' to '5')

    /** Lettres confondues avec des chiffres : seulement dans un nombre, ou un mot d'une ou deux lettres. Jamais « Sol ». */
    private fun fixInk(s: String): String {
        val plain = s.map { if (it in "‒–—―−") '-' else it }.joinToString("")
        val absolute = plain.count { it == '|' } >= 2 // « |-3| » est une valeur absolue, pas « 1-31 »
        return plain.replace(TOKEN) { m ->
            val w = m.value
            if (absolute && '|' in w) return@replace w
            val number = w.all { it.isDigit() || it in LOOKALIKES } && (w.length <= 2 || w.any(Char::isDigit))
            if (number) w.map { LOOKALIKES[it] ?: it }.joinToString("") else w
        }
    }
}
