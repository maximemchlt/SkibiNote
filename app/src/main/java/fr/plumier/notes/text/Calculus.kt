package fr.plumier.notes.text

import fr.plumier.notes.ai.Expr
import fr.plumier.notes.ai.ExprException
import fr.plumier.notes.ai.Node
import kotlin.math.abs
import kotlin.math.max

/**
 * Dérivées et intégrales écrites en texte (sans le « = » final).
 * Dérivée : « (f)' », « d/dx(f) » ou « d/dx f » pour un seul terme, suivies ou non de « x=3 ». Intégrale : « ∫(a,b) f dx », « ∫_a^b f dx »,
 * « ∫ de a à b f dx », « ∫ f dx » (primitive). Au moindre doute, null.
 */
internal object Calculus {
    private val PRIMES = Regex("[’′]")
    private val DDX = Regex("""^(?:d\s*/\s*d\s*[xX]|\(\s*d\s*\)\s*/\s*\(\s*d\s*[xX]\s*\))\s*""")
    private val AT = Regex("""\s*(?:[,;]|\bpour\b|\ben\b)?\s*\b[xX]\s*=\s*([^=]+)$""")
    private val DX = Regex("""\s*d\s*[xX]$""")
    private val FROM_TO = Regex("""^de\s+(\S+)\s+[àa]\s+(\S+)\s+(.+)$""")

    fun handles(e: String): Boolean {
        val t = e.replace(PRIMES, "'")
        return t.startsWith("∫") || DDX.containsMatchIn(t) || (t.startsWith("(") && ")'" in t)
    }

    fun answer(e: String): Calc.Answer? = try {
        val t = e.replace(PRIMES, "'")
        if (t.startsWith("∫")) integral(t.drop(1).trim()) else derivative(t)
    } catch (x: ExprException) {
        null
    }

    private fun parse(s: String): Node? =
        if ('=' in s || Calc.LOST_OPERATOR.containsMatchIn(s)) null else Expr.parse(s).tree

    private fun constant(s: String): Pair<Node, Double>? {
        val n = parse(s) ?: return null
        val v = n.eval(0.0)
        return if (n.hasX || !v.isFinite()) null else n to v
    }

    /** Contenu de la parenthèse ouverte en tête, et ce qui suit sa fermeture. */
    private fun group(s: String): Pair<String, String>? {
        if (!s.startsWith("(")) return null
        var depth = 0
        for (i in s.indices) {
            if (s[i] == '(') depth++
            if (s[i] == ')' && --depth == 0) return s.substring(1, i) to s.substring(i + 1)
        }
        return null
    }

    /** Ni « + » ni « - » hors des parenthèses. */
    private fun oneTerm(s: String): Boolean {
        var depth = 0
        for (c in s) when (c) {
            '(' -> depth++
            ')' -> depth--
            '+', '-', '−', '–' -> if (depth == 0) return false
        }
        return !s.startsWith("(") && s.isNotBlank()
    }

    private fun derivative(e: String): Calc.Answer? {
        var t = e
        var at: Pair<Node, Double>? = null
        AT.find(t)?.let { m -> at = constant(m.groupValues[1]) ?: return null; t = t.substring(0, m.range.first) }
        t = t.trim()
        val ddx = DDX.find(t)
        val f0 = if (ddx != null) t.substring(ddx.range.last + 1) else t
        // sans parenthèses, « d/dx x^2 » est clair mais pas « d/dx x^2 + 1 »
        val (body, rest) = group(f0) ?: if (ddx != null && oneTerm(f0)) f0 to "" else return null
        if (rest.trim() != if (ddx != null) "" else "'") return null
        val f = parse(body) ?: return null
        var d = f.derive() ?: return null
        d.polynomial()?.let { if (it.size <= 5) d = Node.fromPolynomial(it) } // regroupe « 2x + 2x »
        val shown = "d/dx(${f.show()})"
        val point = at ?: return Calc.Answer("$shown =", d.show())
        val (node, x) = point
        val v = d.eval(x)
        if (!f.eval(x).isFinite() || !v.isFinite()) return null
        val rad = if (f.hasTrig && !node.hasAngleMark) Calc.RADIANS else ""
        return Calc.Answer("$shown en x = ${node.show()}$rad =", Calc.format(v))
    }

    private fun integral(s: String): Calc.Answer? {
        val dx = DX.find(s) ?: return null
        var t = s.substring(0, dx.range.first).trim()
        var bounds: Pair<String, String>? = null
        val fromTo = FROM_TO.find(t)
        if (t.startsWith("_")) {
            val (a, afterA) = bound(t.drop(1)) ?: return null
            if (!afterA.startsWith("^")) return null
            val (b, afterB) = bound(afterA.drop(1)) ?: return null
            bounds = a to b
            t = afterB.trim()
        } else if (fromTo != null) {
            bounds = fromTo.groupValues[1] to fromTo.groupValues[2]
            t = fromTo.groupValues[3]
        } else group(t)?.let { (inside, rest) ->
            // « (a,b) f » ; une parenthèse sans séparateur ou sans suite est la fonction elle-même
            val parts = when {
                ';' in inside -> inside.split(';')
                ", " in inside -> inside.split(", ")
                else -> inside.split(',')
            }
            if (rest.isNotBlank() && parts.size == 2) { bounds = parts[0] to parts[1]; t = rest.trim() }
            else if (rest.isNotBlank() && ',' in inside && parts.size > 2) return null
        }
        if (t.isEmpty()) return null
        val f = parse(t) ?: return null
        val limits = bounds ?: return primitive(f)
        val a = constant(limits.first) ?: return null
        val b = constant(limits.second) ?: return null
        val v = integrate(f, a.second, b.second) ?: return null
        val rad = if (f.hasTrig && !a.first.hasAngleMark && !b.first.hasAngleMark) Calc.RADIANS else ""
        return Calc.Answer("∫ de ${a.first.show()} à ${b.first.show()} ${f.show()} dx$rad =", Calc.format(v, 8))
    }

    /** Une borne : un groupe entre parenthèses, ou un nombre, π ou -π. */
    private fun bound(s: String): Pair<String, String>? {
        val t = s.trimStart()
        if (t.startsWith("(")) return group(t)?.let { it.first to it.second.trimStart() }
        val m = Regex("""^-?(\d+(?:[.,]\d+)?|π|pi)""").find(t) ?: return null
        return m.value to t.substring(m.value.length).trimStart()
    }

    // moins que 2 : près d'une tangente verticale (√ au bord), l'erreur ne décroît qu'en h^1,5
    private const val SPLIT = 1.4

    private val CHECK_POINTS = doubleArrayOf(-9.7, -4.3, -2.1, -0.7, 0.3, 1.1, 2.9, 8.7, 23.5)

    private fun primitive(f: Node): Calc.Answer? {
        val primitive = f.primitive() ?: return null
        val back = primitive.derive() ?: return null
        // preuve numérique avant de proposer : la dérivée de la primitive redonne la fonction
        var checked = 0
        for (x in CHECK_POINTS) {
            val want = f.eval(x)
            if (!want.isFinite()) continue
            if (!(abs(back.eval(x) - want) <= 1e-7 * max(1.0, abs(want)))) return null
            checked++
        }
        if (checked < 3) return null
        val shown = primitive.show()
        return Calc.Answer("∫ ${f.show()} dx =", if (shown == "0") "C" else "$shown + C")
    }

    /** Intégrale sur [a ; b], ou null si la fonction n'y est pas prouvée bornée ou si le calcul ne converge pas. */
    fun integrate(f: Node, a: Double, b: Double): Double? {
        val lo = minOf(a, b); val hi = maxOf(a, b)
        if (!bounded(f, lo, hi)) return null
        // deux découpages différents doivent s'accorder : sinon une oscillation ou un pic a échappé
        // shortcut: un pic bien plus étroit qu'un centième de l'intervalle peut échapper aux deux ; borner l'erreur par intervalles si besoin
        val first = simpson(f, lo, hi, 64) ?: return null
        val second = simpson(f, lo, hi, 97) ?: return null
        if (abs(first - second) > 1e-8 * max(1.0, abs(first))) return null
        return if (a <= b) first else -first
    }

    private fun bounded(f: Node, a: Double, b: Double): Boolean {
        var budget = 4000
        fun ok(l: Double, h: Double, depth: Int): Boolean {
            if (--budget < 0) return false
            if (f.range(l, h) != null) return true
            val m = (l + h) / 2
            return depth < 40 && ok(l, m, depth + 1) && ok(m, h, depth + 1)
        }
        return ok(a, b, 0)
    }

    private fun simpson(f: Node, a: Double, b: Double, pieces: Int): Double? {
        var budget = 200_000
        var failed = false
        fun rule(l: Double, r: Double, fl: Double, fm: Double, fr: Double) = (r - l) / 6 * (fl + 4 * fm + fr)
        fun step(l: Double, r: Double, fl: Double, fm: Double, fr: Double, whole: Double, tol: Double, depth: Int): Double {
            val m = (l + r) / 2
            val f1 = f.eval((l + m) / 2); val f2 = f.eval((m + r) / 2)
            val left = rule(l, m, fl, f1, fm); val right = rule(m, r, fm, f2, fr)
            val error = left + right - whole
            budget -= 2
            if (budget < 0 || !error.isFinite()) failed = true
            if (failed || abs(error) <= 15 * tol) return left + right + error / 15
            if (depth >= 40) { failed = true; return 0.0 }
            return step(l, m, fl, f1, fm, left, tol / SPLIT, depth + 1) + step(m, r, fm, f2, fr, right, tol / SPLIT, depth + 1)
        }
        val width = (b - a) / pieces
        val xs = DoubleArray(pieces + 1) { if (it == pieces) b else a + it * width }
        val ys = DoubleArray(xs.size) { f.eval(xs[it]) }
        val mids = DoubleArray(pieces) { f.eval((xs[it] + xs[it + 1]) / 2) }
        if (ys.any { !it.isFinite() } || mids.any { !it.isFinite() }) return null
        val rough = DoubleArray(pieces) { rule(xs[it], xs[it + 1], ys[it], mids[it], ys[it + 1]) }
        val tol = 1e-11 * max(1.0, rough.sumOf { abs(it) }) / pieces
        var total = 0.0
        for (i in 0 until pieces) total += step(xs[i], xs[i + 1], ys[i], mids[i], ys[i + 1], rough[i], tol, 0)
        return if (failed || !total.isFinite()) null else total
    }
}
