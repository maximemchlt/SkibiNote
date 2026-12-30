package fr.plumier.notes.ai

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Arbre d'une expression en x. */
sealed class Node {
    data class Num(val v: Double) : Node()
    object X : Node()
    data class Const(val name: String, val v: Double) : Node()
    data class Neg(val a: Node) : Node()
    /** [op] : + - * / ^ */
    data class Bin(val op: Char, val a: Node, val b: Node) : Node()
    data class Call(val f: String, val a: Node) : Node()
    data class Root(val n: Node, val a: Node) : Node()
    /** « ° » : la valeur de [a] est en degrés. */
    data class Deg(val a: Node) : Node()

    fun eval(x: Double): Double = when (this) {
        is Num -> v
        X -> x
        is Const -> v
        is Neg -> -a.eval(x)
        is Bin -> {
            val p = a.eval(x); val q = b.eval(x)
            when (op) { '+' -> p + q; '-' -> p - q; '*' -> p * q; '/' -> p / q; else -> Math.pow(p, q) }
        }
        is Call -> apply(f, a.eval(x))
        is Root -> root(n.eval(x), a.eval(x))
        is Deg -> a.eval(x) * PI / 180
    }

    val children: List<Node> get() = when (this) {
        is Neg -> listOf(a)
        is Bin -> listOf(a, b)
        is Call -> listOf(a)
        is Root -> listOf(n, a)
        is Deg -> listOf(a)
        else -> emptyList()
    }

    fun any(p: (Node) -> Boolean): Boolean = p(this) || children.any { it.any(p) }
    val hasX get() = any { it == X }
    val hasDegree get() = any { it is Deg }
    val hasTrig get() = any { it is Call && it.f in TRIG }
    val hasAngleMark get() = any { it is Deg || (it is Const && it.name == "pi") }

    /** Une fonction d'angle porte sur un nombre sans « ° » ni π : l'unité (radian) doit être dite. */
    val needsRadians get() = any { it is Call && (it.f in TRIG || it.f in INVERSE) && !it.a.hasX && !it.a.hasAngleMark }

    // --- simplification ---

    object S {
        val ZERO = Num(0.0)
        val ONE = Num(1.0)

        private fun fold(v: Double, or: () -> Node): Node = if (v.isFinite()) Num(v) else or()

        fun add(a: Node, b: Node): Node = when {
            a == ZERO -> b
            b == ZERO -> a
            a is Num && b is Num -> fold(a.v + b.v) { Bin('+', a, b) }
            b is Neg -> sub(a, b.a)
            b is Num && b.v < 0 -> sub(a, Num(-b.v))
            else -> Bin('+', a, b)
        }

        fun sub(a: Node, b: Node): Node = when {
            b == ZERO -> a
            a == ZERO -> neg(b)
            a is Num && b is Num -> fold(a.v - b.v) { Bin('-', a, b) }
            b is Neg -> add(a, b.a)
            else -> Bin('-', a, b)
        }

        fun neg(a: Node): Node = when (a) {
            is Num -> if (a.v == 0.0) ZERO else Num(-a.v)
            is Neg -> a.a
            else -> Neg(a)
        }

        fun mul(a: Node, b: Node): Node = when {
            a == ZERO || b == ZERO -> ZERO
            a == ONE -> b
            b == ONE -> a
            a is Num && b is Num -> fold(a.v * b.v) { Bin('*', a, b) }
            b is Num -> mul(b, a)
            a is Neg -> neg(mul(a.a, b))
            a is Num && a.v == -1.0 -> neg(b)
            b is Neg -> if (a is Num) mul(Num(-a.v), b.a) else neg(mul(a, b.a))
            a is Num && b is Bin && b.op == '*' && b.a is Num -> mul(Num(a.v * b.a.v), b.b)
            b is Bin && b.op == '*' && b.a is Num -> mul(b.a, mul(a, b.b))
            a is Num && b is Bin && b.op == '/' && b.a is Num -> div(Num(a.v * b.a.v), b.b)
            b is Bin && b.op == '/' && b.a == ONE -> div(a, b.b)
            else -> Bin('*', a, b)
        }

        fun div(a: Node, b: Node): Node = when {
            a == ZERO && b != ZERO -> ZERO
            b == ONE -> a
            b is Num && b.v != 0.0 -> mul(Num(1 / b.v), a)
            a is Neg -> neg(div(a.a, b))
            b is Neg -> neg(div(a, b.a))
            else -> Bin('/', a, b)
        }

        fun pow(a: Node, b: Node): Node = when {
            b == ZERO -> ONE
            b == ONE -> a
            a is Num && b is Num -> fold(a.v.pow(b.v)) { Bin('^', a, b) }
            else -> Bin('^', a, b)
        }
    }

    // --- dérivation ---

    /** Dérivée en x, ou null si elle n'est pas prise en charge. Les degrés sont refusés : le résultat serait illisible. */
    fun derive(): Node? {
        if (!hasX) return S.ZERO
        return when (this) {
            is Num, is Const -> S.ZERO
            X -> S.ONE
            is Neg -> a.derive()?.let { S.neg(it) }
            is Deg -> null
            is Root -> {
                val u = a.derive()
                if (n.hasX || u == null) null else S.div(u, S.mul(n, S.pow(this, S.sub(n, S.ONE))))
            }
            is Call -> a.derive()?.let { u ->
                val one = S.ONE
                val two = Num(2.0)
                when (f) {
                    "sin" -> S.mul(u, Call("cos", a))
                    "cos" -> S.neg(S.mul(u, Call("sin", a)))
                    "tan" -> S.div(u, S.pow(Call("cos", a), two))
                    "asin" -> S.div(u, Call("sqrt", S.sub(one, S.pow(a, two))))
                    "acos" -> S.neg(S.div(u, Call("sqrt", S.sub(one, S.pow(a, two)))))
                    "atan" -> S.div(u, S.add(one, S.pow(a, two)))
                    "exp" -> S.mul(u, this)
                    "ln" -> S.div(u, a)
                    "log" -> S.div(u, S.mul(a, Call("ln", Num(10.0))))
                    "sqrt" -> S.div(u, S.mul(two, this))
                    else -> S.mul(u, S.div(a, this)) // |a| : non définie en 0, comme il se doit
                }
            }
            is Bin -> {
                val u = a.derive(); val v = b.derive()
                if (u == null || v == null) null else when (op) {
                    '+' -> S.add(u, v)
                    '-' -> S.sub(u, v)
                    '*' -> S.add(S.mul(u, b), S.mul(a, v))
                    '/' -> if (!b.hasX) S.div(u, b) else S.div(S.sub(S.mul(u, b), S.mul(a, v)), S.pow(b, Num(2.0)))
                    else -> when {
                        !b.hasX -> S.mul(S.mul(b, S.pow(a, S.sub(b, S.ONE))), u)
                        !a.hasX -> S.mul(v, if (a is Const && a.name == "e") this else S.mul(this, Call("ln", a)))
                        else -> S.mul(this, S.add(S.mul(v, Call("ln", a)), S.div(S.mul(b, u), a)))
                    }
                }
            }
        }
    }

    // --- primitive ---

    /** Coefficients (degré croissant) si l'expression est un polynôme à coefficients numériques. */
    fun polynomial(): DoubleArray? {
        return when (this) {
            is Num -> doubleArrayOf(v)
            X -> doubleArrayOf(0.0, 1.0)
            is Neg -> a.polynomial()?.let { p -> DoubleArray(p.size) { -p[it] } }
            is Bin -> {
                val p = a.polynomial() ?: return null
                val q = b.polynomial() ?: return null
                when (op) {
                    '+', '-' -> DoubleArray(max(p.size, q.size)) {
                        p.getOrElse(it) { 0.0 } + (if (op == '+') 1 else -1) * q.getOrElse(it) { 0.0 }
                    }
                    '*' -> product(p, q)
                    '/' -> if (q.size == 1 && q[0] != 0.0) DoubleArray(p.size) { p[it] / q[0] } else null
                    else -> {
                        val n = if (q.size == 1) q[0] else return null
                        if (n != round(n) || n < 0 || n > MAX_DEGREE) return null
                        var r: DoubleArray? = doubleArrayOf(1.0)
                        repeat(n.toInt()) { r = r?.let { product(it, p) } }
                        r
                    }
                }
            }
            else -> null
        }
    }

    private fun product(p: DoubleArray, q: DoubleArray): DoubleArray? {
        if (p.size + q.size - 2 > MAX_DEGREE) return null
        val r = DoubleArray(p.size + q.size - 1)
        for (i in p.indices) for (j in q.indices) r[i + j] += p[i] * q[j]
        return r
    }

    /** Primitive (sans la constante) : polynômes, u^n, 1/u, exp, sin, cos avec u affine, et leurs combinaisons linéaires. */
    fun primitive(): Node? {
        if (hasDegree) return null
        if (!hasX) return S.mul(this, X)
        polynomial()?.let { p -> return fromPolynomial(DoubleArray(p.size + 1) { if (it == 0) 0.0 else p[it - 1] / it }) }
        return when (this) {
            is Neg -> a.primitive()?.let { S.neg(it) }
            is Call -> {
                val k = slope(a) ?: return null
                when (f) {
                    "exp" -> S.div(this, k)
                    "sin" -> S.neg(S.div(Call("cos", a), k))
                    "cos" -> S.div(Call("sin", a), k)
                    "sqrt" -> power(a, 0.5)
                    else -> null
                }
            }
            is Bin -> when (op) {
                '+', '-' -> {
                    val p = a.primitive(); val q = b.primitive()
                    if (p == null || q == null) null else if (op == '+') S.add(p, q) else S.sub(p, q)
                }
                '*' -> when {
                    !a.hasX -> b.primitive()?.let { S.mul(a, it) }
                    !b.hasX -> a.primitive()?.let { S.mul(b, it) }
                    else -> null
                }
                '/' -> when {
                    !b.hasX -> a.primitive()?.let { S.div(it, b) }
                    a.hasX -> null
                    b is Bin && b.op == '^' && !b.b.hasX -> power(b.a, -b.b.eval(0.0))?.let { S.mul(a, it) }
                    b is Call && b.f == "sqrt" -> power(b.a, -0.5)?.let { S.mul(a, it) }
                    else -> power(b, -1.0)?.let { S.mul(a, it) }
                }
                else -> when {
                    !b.hasX -> power(a, b.eval(0.0))
                    a is Const && a.name == "e" -> slope(b)?.let { S.div(this, it) }
                    else -> null
                }
            }
            else -> null
        }
    }

    /** Pente de [u] s'il est affine et non constant. */
    private fun slope(u: Node): Node? = u.derive()?.takeIf { !it.hasX && it != S.ZERO }

    private fun power(u: Node, n: Double): Node? {
        if (!n.isFinite()) return null
        val k = slope(u) ?: return null
        return if (abs(n + 1) < 1e-12) S.div(Call("ln", Call("abs", u)), k)
        else S.div(S.div(S.pow(u, Num(n + 1)), Num(n + 1)), k)
    }

    // --- intervalles ---

    /** Encadrement des valeurs sur [lo ; hi], ou null si l'expression peut y être infinie ou non définie. */
    fun range(lo: Double, hi: Double): DoubleArray? {
        fun of(l: Double, h: Double) = if (l.isFinite() && h.isFinite()) doubleArrayOf(l, h) else null
        fun spread(vararg v: Double) = of(v.min(), v.max())
        return when (this) {
            is Num -> of(v, v)
            X -> of(lo, hi)
            is Const -> of(v, v)
            is Neg -> a.range(lo, hi)?.let { of(-it[1], -it[0]) }
            is Deg -> a.range(lo, hi)?.let { of(it[0] * PI / 180, it[1] * PI / 180) }
            is Root -> {
                val k = if (n.hasX) return null else n.eval(0.0)
                val r = a.range(lo, hi) ?: return null
                of(root(k, r[0]), root(k, r[1]))
            }
            is Call -> {
                val r = a.range(lo, hi) ?: return null
                val (l, h) = r[0] to r[1]
                when (f) {
                    "sin", "cos" -> {
                        if (h - l >= 2 * PI) return of(-1.0, 1.0)
                        // cos(x) = sin(x + π/2) : les extrêmes sont aux π/2 + kπ du sinus
                        val shift = if (f == "cos") PI / 2 else 0.0
                        val values = mutableListOf(apply(f, l), apply(f, h))
                        var k = ceil((l + shift - PI / 2) / PI)
                        while (PI / 2 + k * PI <= h + shift) { values += sin(PI / 2 + k * PI); k++ }
                        of(values.min(), values.max())
                    }
                    "tan" -> if (floor((l - PI / 2) / PI) != floor((h - PI / 2) / PI)) null else of(tan(l), tan(h))
                    "acos" -> of(acos(h), acos(l))
                    "abs" -> of(if (l > 0) l else if (h < 0) -h else 0.0, max(abs(l), abs(h)))
                    "ln", "log" -> if (l <= 0) null else of(apply(f, l), apply(f, h))
                    else -> of(apply(f, l), apply(f, h)) // asin, atan, exp, sqrt : croissantes, NaN hors domaine
                }
            }
            is Bin -> {
                val p = a.range(lo, hi) ?: return null
                val q = b.range(lo, hi) ?: return null
                when (op) {
                    '+' -> of(p[0] + q[0], p[1] + q[1])
                    '-' -> of(p[0] - q[1], p[1] - q[0])
                    '*' -> spread(p[0] * q[0], p[0] * q[1], p[1] * q[0], p[1] * q[1])
                    '/' -> if (q[0] <= 0 && q[1] >= 0) null else spread(p[0] / q[0], p[0] / q[1], p[1] / q[0], p[1] / q[1])
                    else -> {
                        val n = q[0]
                        if (q[0] == q[1] && n == round(n)) {
                            if (n < 0 && p[0] <= 0 && p[1] >= 0) null
                            else if (n % 2 == 0.0 && p[0] < 0 && p[1] > 0) of(min(0.0.pow(n), 1.0), max(p[0].pow(n), p[1].pow(n)))
                            else spread(p[0].pow(n), p[1].pow(n))
                        } else if (p[0] < 0 || (p[0] == 0.0 && q[0] <= 0)) null
                        else spread(p[0].pow(q[0]), p[0].pow(q[1]), p[1].pow(q[0]), p[1].pow(q[1]))
                    }
                }
            }
        }
    }

    // --- écriture ---

    /** Écriture française, relisible par [Expr]. */
    fun show(): String = write(this).first

    companion object {
        val TRIG = setOf("sin", "cos", "tan")
        val INVERSE = setOf("asin", "acos", "atan")

        private fun apply(f: String, v: Double) = when (f) {
            "sin" -> sin(v); "cos" -> cos(v); "tan" -> tan(v)
            "asin" -> asin(v); "acos" -> acos(v); "atan" -> atan(v)
            "exp" -> exp(v); "ln" -> ln(v); "log" -> log10(v)
            "sqrt" -> sqrt(v); else -> abs(v)
        }

        private fun root(n: Double, v: Double): Double {
            if (n != round(n) || n < 2) return Double.NaN
            return if (v < 0 && n % 2 != 0.0) -(-v).pow(1 / n) else v.pow(1 / n)
        }

        private const val MAX_DEGREE = 20
        private const val SUM = 1
        private const val PRODUCT = 2
        private const val POWER = 3
        private const val ATOM = 4

        fun fromPolynomial(c: DoubleArray): Node {
            var out: Node = S.ZERO
            for (k in c.indices.reversed()) {
                if (abs(c[k]) < 1e-12) continue
                val term = S.mul(Num(abs(c[k])), S.pow(X, Num(k.toDouble())))
                out = if (out == S.ZERO) (if (c[k] < 0) S.neg(term) else term) else if (c[k] < 0) S.sub(out, term) else S.add(out, term)
            }
            return out
        }

        fun number(v: Double): String =
            BigDecimal(v).round(MathContext(10)).stripTrailingZeros().toPlainString().replace('.', ',')

        /** v = p/q avec q petit : 0,333… s'écrit 1/3. */
        private fun ratio(v: Double): Pair<Long, Long>? {
            for (q in 1L..1000L) {
                val p = v * q
                if (abs(p) < 1e12 && abs(p - round(p)) < 1e-9 * max(1.0, abs(p))) return round(p).toLong() to q
            }
            return null
        }

        private fun wrap(n: Node, level: Int): String {
            val (s, p) = write(n)
            return if (p < level) "($s)" else s
        }

        private fun write(n: Node): Pair<String, Int> = when (n) {
            is Num -> {
                val r = ratio(n.v)
                val s = if (r == null) number(n.v) else if (r.second == 1L) "${r.first}" else "${r.first}/${r.second}"
                s to if (n.v < 0) SUM else if (r != null && r.second != 1L) PRODUCT else ATOM
            }
            X -> "x" to ATOM
            is Const -> (if (n.name == "pi") "π" else n.name) to ATOM
            is Neg -> "-${wrap(n.a, PRODUCT)}" to SUM
            is Deg -> "${wrap(n.a, ATOM)}°" to ATOM
            is Root -> (if (n.n == Num(3.0)) "∛(${n.a.show()})" else "√[${n.n.show()}](${n.a.show()})") to ATOM
            is Call -> when (n.f) {
                "abs" -> "|${n.a.show()}|"
                "sqrt" -> "√(${n.a.show()})"
                "asin", "acos", "atan" -> "arc${n.f.drop(1)}(${n.a.show()})"
                else -> "${n.f}(${n.a.show()})"
            } to ATOM
            is Bin -> when (n.op) {
                '+' -> {
                    val r = write(n.b).first
                    (write(n.a).first + if (r.startsWith("-")) " - ${r.drop(1)}" else " + $r") to SUM
                }
                '-' -> "${write(n.a).first} - ${wrap(n.b, PRODUCT)}" to SUM
                '*' -> product(n)
                '/' -> "${wrap(n.a, PRODUCT)}/${wrap(n.b, POWER)}" to PRODUCT
                else -> "${wrap(n.a, ATOM)}^${wrap(n.b, ATOM)}" to POWER
            }
        }

        private fun product(n: Bin): Pair<String, Int> {
            val c = (n.a as? Num)?.v
            val r = c?.let { ratio(it) }
            val body = wrap(n.b, PRODUCT)
            fun join(k: String) = if (body.first().isDigit() || body.first() == '-') "$k × $body" else "$k$body"
            if (c == null) {
                val left = wrap(n.a, PRODUCT)
                return (if (n.a is Const) join(left) else "$left × $body") to PRODUCT
            }
            val s = if (r == null) join(number(c)) else {
                val (p, q) = r
                val top = when (p) { 1L -> body; -1L -> "-$body"; else -> join("$p") }
                if (q == 1L) top else "$top/$q"
            }
            return s to if (c < 0) SUM else PRODUCT
        }
    }
}
