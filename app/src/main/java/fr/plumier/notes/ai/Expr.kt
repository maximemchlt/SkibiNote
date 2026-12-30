package fr.plumier.notes.ai

import kotlin.math.E
import kotlin.math.PI

/** Expression non comprise ; [message] est lisible par l'utilisateur. */
class ExprException(message: String) : IllegalArgumentException(message)

/**
 * Expression en x : + - * / ^, parenthèses, moins unaire, multiplication implicite (2x, 2(x+1)),
 * sin cos tan asin/arcsin acos/arccos atan/arctan exp ln log (décimal) sqrt abs, pi, e, |x|, √ ∛ ³√ √[n], exposants
 * Unicode, sin⁻¹, sin², « ° » (sinon radians). Analysée une fois en arbre, jamais d'évaluation de code.
 * L'évaluation ne lève rien : un résultat hors domaine vaut NaN ou l'infini.
 */
class Expr private constructor(val tree: Node) {
    fun eval(x: Double): Double = tree.eval(x)

    companion object {
        fun parse(source: String): Expr {
            if (source.length > 500) throw ExprException("Expression trop longue")
            return Expr(Parser(tokenize(normalize(source))).run())
        }

        private val FUNCS: Map<String, String> =
            listOf("sin", "cos", "tan", "asin", "acos", "atan", "exp", "ln", "log", "sqrt", "abs").associateWith { it } +
                mapOf("arcsin" to "asin", "arccos" to "acos", "arctan" to "atan")
        // Du plus long au plus court : « exp » avant « e », « xsin » se lit x·sin.
        private val NAMES = (FUNCS.keys + listOf("root", "pi", "e", "x")).sortedByDescending { it.length }

        private const val SUPER = "⁰¹²³⁴⁵⁶⁷⁸⁹⁻⁺"
        private const val PLAIN = "0123456789-+"
        private val INDEXED = Regex("""([⁰¹²³⁴⁵⁶⁷⁸⁹]+)√""")
        private val SUPER_RUN = Regex("[$SUPER]+")
        private fun plain(s: String) = s.map { PLAIN[SUPER.indexOf(it)] }.joinToString("")

        private fun normalize(s: String): String {
            var t = s.substringAfterLast('=').lowercase() // « y = x² » ou « f(x) = … »
            t = INDEXED.replace(t) { m ->
                // « 2³√8 » : puissance ou indice de racine ? on ne devine pas
                val before = t.substring(0, m.range.first).trimEnd().lastOrNull()
                if (before != null && (before.isDigit() || before in ")xπ|°")) throw ExprException("Exposant ou indice de racine ? Ajoutez des parenthèses")
                "root(${plain(m.groupValues[1])})"
            }
            t = SUPER_RUN.replace(t) { "^(${plain(it.value)})" }
            return t.replace("**", "^").replace('−', '-').replace('×', '*').replace('·', '*').replace('⋅', '*')
                .replace('÷', '/').replace("π", "pi").replace(Regex("""√\[([^\]]*)]"""), "root($1)")
                .replace("∛", "root(3)").replace("√", "sqrt").replace(',', '.')
        }

        private sealed interface Tok
        private class Num(val v: Double) : Tok
        private class Name(val s: String) : Tok
        private class Op(val c: Char) : Tok

        private fun tokenize(s: String): List<Tok> {
            val out = ArrayList<Tok>()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c.isWhitespace() -> i++
                    c.isDigit() || c == '.' -> {
                        var j = i
                        while (j < s.length && (s[j].isDigit() || s[j] == '.')) j++
                        val v = s.substring(i, j).toDoubleOrNull() ?: throw ExprException("Nombre non compris : « ${s.substring(i, j)} »")
                        out += Num(v); i = j
                    }
                    c in 'a'..'z' -> {
                        var j = i
                        while (j < s.length && s[j] in 'a'..'z') j++
                        var k = i
                        while (k < j) {
                            val name = NAMES.firstOrNull { s.startsWith(it, k) && k + it.length <= j }
                                ?: throw ExprException("Mot non compris : « ${s.substring(k, j)} »")
                            out += Name(name); k += name.length
                        }
                        i = j
                    }
                    c in "+-*/^()|°" -> { out += Op(c); i++ }
                    else -> throw ExprException("Caractère non compris : « $c »")
                }
            }
            return out
        }

        private fun bin(op: Char, a: Node, b: Node): Node = Node.Bin(op, a, b)

        private class Parser(val t: List<Tok>) {
            var i = 0
            var depth = 0
            var bars = 0 // « | » ouverts : le suivant ferme

            fun run(): Node {
                if (t.isEmpty()) throw ExprException("Expression vide")
                val e = expr()
                if (i < t.size) throw ExprException("Symbole inattendu : « ${show(t[i])} »")
                return e
            }

            fun show(k: Tok) = when (k) { is Num -> k.v.toString(); is Name -> k.s; is Op -> k.c.toString() }
            fun isOp(c: Char) = (t.getOrNull(i) as? Op)?.c == c
            fun startsPrimary() = t.getOrNull(i).let { it is Num || it is Name || (it is Op && (it.c == '(' || (it.c == '|' && bars == 0))) }

            fun expr(): Node {
                var l = term()
                while (isOp('+') || isOp('-')) {
                    val op = if (isOp('+')) '+' else '-'; i++
                    l = bin(op, l, term())
                }
                return l
            }

            fun term(): Node {
                var l = unary()
                while (true) {
                    if (isOp('*')) { i++; l = bin('*', l, unary()) }
                    else if (isOp('/')) { i++; l = bin('/', l, unary()) }
                    else if (startsPrimary()) l = bin('*', l, power()) // multiplication implicite
                    else return l
                }
            }

            fun unary(): Node {
                if (++depth > 200) throw ExprException("Expression trop imbriquée")
                try {
                    if (isOp('-')) { i++; return Node.Neg(unary()) }
                    if (isOp('+')) { i++; return unary() }
                    return power()
                } finally { depth-- }
            }

            fun power(): Node {
                var b = primary()
                while (isOp('°')) { i++; b = Node.Deg(b) }
                if (!isOp('^')) return b
                i++
                return bin('^', b, unary()) // associative à droite, accepte « 2^-3 »
            }

            fun primary(): Node {
                val k = t.getOrNull(i) ?: throw ExprException("Expression incomplète")
                i++
                if (k is Num) return Node.Num(k.v)
                if (k is Op) {
                    if (k.c == '|') {
                        bars++
                        val e = expr()
                        if (!isOp('|')) throw ExprException("Barre « | » fermante manquante")
                        i++; bars--
                        return Node.Call("abs", e)
                    }
                    if (k.c != '(') throw ExprException("Symbole inattendu : « ${k.c} »")
                    return paren()
                }
                k as Name
                return when (k.s) {
                    "x" -> Node.X
                    "pi" -> Node.Const("pi", PI)
                    "e" -> Node.Const("e", E)
                    "root" -> {
                        if (!isOp('(')) throw ExprException("Indice de racine manquant")
                        i++
                        val n = paren()
                        Node.Root(n, argument())
                    }
                    else -> function(FUNCS.getValue(k.s))
                }
            }

            fun argument(): Node = if (isOp('(')) { i++; paren() } else bareArg()

            /** « sin²x » est le carré du sinus, « sin⁻¹x » l'arc sinus. */
            fun function(name: String): Node {
                if (!isOp('^')) return Node.Call(name, argument())
                i++
                val p = if (isOp('-')) unary() else primary()
                val inverse = p == Node.Neg(Node.Num(1.0))
                if (inverse && name in Node.TRIG) return Node.Call("a$name", argument())
                if (p !is Node.Num || p.v < 2 || p.v % 1 != 0.0) throw ExprException("Exposant de fonction non compris")
                return bin('^', Node.Call(name, argument()), p)
            }

            /** Sans parenthèses, « sin 2x » se lit sin(2x), et « sin x cos x » s'arrête avant cos. */
            fun bareArg(): Node {
                var a = unary()
                while (t.getOrNull(i).let { it is Num || (it is Name && it.s !in FUNCS && it.s != "root") }) a = bin('*', a, power())
                return a
            }

            /** Après une parenthèse ouvrante déjà lue. */
            fun paren(): Node {
                val outer = bars
                bars = 0
                val e = expr()
                if (!isOp(')')) throw ExprException("Parenthèse fermante manquante")
                i++
                bars = outer
                return e
            }
        }
    }
}
