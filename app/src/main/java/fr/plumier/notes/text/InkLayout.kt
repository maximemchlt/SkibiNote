package fr.plumier.notes.text

import fr.plumier.notes.model.Stroke
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Disposition en deux dimensions d'un calcul manuscrit (fraction, exposant, racine, intégrale), par la seule géométrie.
 * Chaque groupe de traits [Part.Text] est lu séparément puis [candidates] réassemble. Au moindre doute, null.
 */
object InkLayout {
    sealed interface Part {
        class Text(val strokes: List<Stroke>) : Part
        class Frac(val num: List<Part>, val den: List<Part>) : Part
        class Pow(val exp: List<Part>) : Part
        class Sqrt(val body: List<Part>, val index: List<Part>) : Part
        class Integral(val low: List<Part>, val high: List<Part>) : Part
    }

    internal class Box(val strokes: List<Stroke>, val l: Float, val t: Float, val r: Float, val b: Float) {
        constructor(s: Stroke, v: FloatArray = s.bounds()) : this(listOf(s), v[0], v[1], v[2], v[3])
        val s get() = strokes[0]
        val w get() = r - l
        val h get() = b - t
        val cx get() = (l + r) / 2
        val cy get() = (t + b) / 2
        operator fun plus(o: Box) = Box(strokes + o.strokes, min(l, o.l), min(t, o.t), max(r, o.r), max(b, o.b))
    }

    /** Trait plat et droit : moins, égal ou barre de fraction. */
    internal fun isFlat(x: Box): Boolean {
        if (x.strokes.size != 1 || x.h > 0.35f * x.w) return false
        var length = 0f
        val p = x.s.points
        for (i in 1 until p.size) length += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return length <= 1.3f * x.w
    }

    /** « √ » d'un seul trait écrit de gauche à droite : abscisse où commence sa barre, sinon null. */
    internal fun radicalBar(x: Box): Float? {
        val p = x.s.points
        if (p.size < 4 || x.w <= 0f || x.h <= 0f) return null
        val low = p.indices.maxBy { p[it].y }
        val first = p.first(); val last = p.last()
        if (low == 0 || p[low].x - x.l > 0.45f * x.w) return null
        if (first.y < x.t + 0.25f * x.h || first.y > x.b - 0.2f * x.h) return null
        if (last.y > x.t + 0.2f * x.h || last.x < x.r - 0.1f * x.w) return null
        val start = (low + 1 until p.size).firstOrNull { p[it].y <= x.t + 0.15f * x.h } ?: return null
        if ((start until p.size).any { p[it].y > x.t + 0.2f * x.h } || last.x - p[start].x < 0.35f * x.w) return null
        return p[start].x
    }

    /** « ∫ » d'un seul trait : haut, étroit, avec ses deux crochets (ce qui écarte « / », « 1 » et les parenthèses). */
    internal fun isIntegral(x: Box, unit: Float): Boolean {
        val p = x.s.points
        if (x.strokes.size != 1 || p.size < 4 || x.h < 1.8f * unit || x.w > 0.7f * x.h) return false
        val (top, bottom) = if (p.first().y <= p.last().y) p.first() to p.last() else p.last() to p.first()
        if (top.y > x.t + 0.25f * x.h || bottom.y < x.b - 0.25f * x.h || top.x - bottom.x < 0.4f * x.w) return false
        if (top.y < x.t + 0.02f * x.h || bottom.y > x.b - 0.02f * x.h) return false
        return p.minBy { it.y }.x < top.x && p.maxBy { it.y }.x > bottom.x
    }

    /** Hauteur d'écriture : médiane des traits qui ne sont pas plats. */
    internal fun unit(boxes: List<Box>, fallback: Float): Float {
        val v = boxes.filter { it.h > 0.35f * it.w }.map { it.h }.sorted()
        return max(if (v.isEmpty()) fallback else v[(v.size - 1) / 2], MIN_UNIT)
    }

    fun analyze(strokes: List<Stroke>): List<Part>? {
        val boxes = strokes.filter { it.points.isNotEmpty() }.map { Box(it) }
        return split(boxes, unit(boxes, 16f), 0)
    }

    private fun split(boxes: List<Box>, u: Float, depth: Int): List<Part>? {
        if (boxes.isEmpty()) return emptyList()
        if (depth > 6) return null

        // la plus large des racines et barres de fraction d'abord : elle contient les autres
        val wide = boxes.sortedByDescending { it.w }.firstOrNull { isFraction(it, boxes, u) || radicand(it, boxes, u).isNotEmpty() }
        val integral = boxes.filter { isIntegral(it, u) }.minByOrNull { it.l }
        if (integral != null && (wide == null || integral.cx < wide.l || integral.cx > wide.r)) return integral(integral, boxes, u, depth)
        if (wide == null) return line(boxes, u)
        return if (radicalBar(wide) != null) root(wide, boxes, u, depth) else fraction(wide, boxes, u, depth)
    }

    private fun tiny(x: Box, u: Float) = max(x.w, x.h) < 0.35f * u

    private fun isFraction(bar: Box, all: List<Box>, u: Float): Boolean {
        if (!isFlat(bar) || bar.w < 0.4f * u) return false
        val near = all.filter { it !== bar && it.cx >= bar.l && it.cx <= bar.r }
        // deux traits plats proches et de même largeur : un « = »
        if (near.any { isFlat(it) && abs(it.cy - bar.cy) <= 0.6f * u && min(it.w, bar.w) >= 0.6f * max(it.w, bar.w) }) return false
        val real = near.filter { max(it.w, it.h) > 0.25f * u } // les points d'un « ÷ » ne comptent pas
        return real.any { it.b <= bar.cy + 0.1f * u } && real.any { it.t >= bar.cy - 0.1f * u }
    }

    private fun radicand(sign: Box, all: List<Box>, u: Float): List<Box> {
        val start = radicalBar(sign) ?: return emptyList()
        return all.filter {
            it !== sign && it.cx > start - 0.2f * u && it.cx <= sign.r + 0.15f * u && it.cy > sign.t && it.cy <= sign.b + 0.3f * u
        }
    }

    private fun around(
        sign: Box, left: List<Box>, part: Part, right: List<Box>, u: Float, depth: Int,
    ): List<Part>? {
        val before = split(left, u, depth + 1) ?: return null
        val after = split(right, u, depth + 1) ?: return null
        // un petit signe en hauteur contre une fraction ou une racine : exposant ou non ? on ne devine pas
        // seul compte le signe qui touche presque : plus loin, « x² » ou un numérateur ont leur propre base
        fun high(x: Box?, side: List<Box>) = x != null && x.b < sign.cy - (if (isFlat(x)) 0.5f else 0.1f) * u &&
            side.none { it !== x && x.cx >= it.l && x.cx <= it.r && isFraction(it, side, u) }
        if (part !is Part.Integral && high(right.filter { !tiny(it, u) }.minByOrNull { it.l }, right)) return null
        if (part is Part.Sqrt && high(left.filter { !tiny(it, u) }.maxByOrNull { it.r }, left)) return null
        return before + part + after
    }

    private fun fraction(bar: Box, all: List<Box>, u: Float, depth: Int): List<Part>? {
        val rest = all.filter { it !== bar }
        val inside = rest.filter { it.cx >= bar.l - 0.15f * u && it.cx <= bar.r + 0.15f * u }
        if (inside.any { it.t < bar.cy - 0.2f * u && it.b > bar.cy + 0.2f * u }) return null
        val (num, den) = inside.partition { it.cy < bar.cy }
        val out = rest.filter { it !in inside }
        return around(
            bar, out.filter { it.cx < bar.cx }, Part.Frac(split(num, u, depth + 1) ?: return null, split(den, u, depth + 1) ?: return null),
            out.filter { it.cx >= bar.cx }, u, depth,
        )
    }

    private fun root(sign: Box, all: List<Box>, u: Float, depth: Int): List<Part>? {
        val start = radicalBar(sign) ?: return null
        val body = radicand(sign, all, u)
        val rest = all.filter { it !== sign && it !in body }
        val index = rest.filter { it.cx >= sign.l - 0.5f * u && it.cx < start && it.b <= sign.cy + 0.1f * u && it.h <= 0.75f * sign.h && !isFlat(it) }
        val out = rest.filter { it !in index }
        if (out.any { it.cx > sign.l && it.cx < sign.r }) return null
        val part = Part.Sqrt(split(body, u, depth + 1) ?: return null, split(index, u, depth + 1) ?: return null)
        return around(sign, out.filter { it.cx < sign.cx }, part, out.filter { it.cx >= sign.cx }, u, depth)
    }

    private fun integral(sign: Box, all: List<Box>, u: Float, depth: Int): List<Part>? {
        val rest = all.filter { it !== sign }
        val near = rest.filter { it.cx >= sign.l - 0.5f * sign.w - 0.3f * u && it.cx <= sign.r + 1.5f * u }
        val high = near.filter { it.cy <= sign.t + 0.2f * sign.h }
        val low = near.filter { it.cy >= sign.b - 0.2f * sign.h }
        if (high.isEmpty() != low.isEmpty()) return null
        val out = rest.filter { it !in high && it !in low }
        val part = Part.Integral(split(low, u, depth + 1) ?: return null, split(high, u, depth + 1) ?: return null)
        return around(sign, out.filter { it.cx < sign.cx }, part, out.filter { it.cx >= sign.cx }, u, depth)
    }

    /** Une ligne sans fraction, racine ni intégrale : on n'en détache que les exposants. */
    private fun line(boxes: List<Box>, u: Float): List<Part>? {
        // les traits d'un même signe (« x », « + », « = ») se recouvrent horizontalement et se touchent presque
        val glyphs = ArrayList<Box>()
        for (x in boxes.sortedBy { it.l }) {
            var g = x
            while (true) {
                val other = glyphs.firstOrNull {
                    min(it.r, g.r) - max(it.l, g.l) >= 0.3f * max(min(it.w, g.w), 2f) && max(it.t, g.t) - min(it.b, g.b) < 0.5f * u
                } ?: break
                glyphs.remove(other)
                g += other
            }
            glyphs.add(g)
        }
        glyphs.sortBy { it.l }

        val out = ArrayList<Part>()
        val run = ArrayList<Stroke>()
        val high = ArrayList<Box>()
        var base: Box? = null
        fun flushRun() {
            if (run.isNotEmpty()) out.add(Part.Text(run.sortedBy { it.id }))
            run.clear()
        }
        fun flushHigh(): Boolean {
            if (high.isEmpty()) return true
            // un trait plat seul en hauteur est un « moins » un peu haut, pas un exposant
            if (high.all { isFlat(it) }) high.forEach { run.addAll(it.strokes) } else {
                flushRun()
                val strokes = high.flatMap { it.strokes }.map { Box(it) }
                out.add(Part.Pow(line(strokes, unit(strokes, u)) ?: return false))
            }
            high.clear()
            return true
        }
        for (g in glyphs) {
            val b = base
            if (b != null && b.h >= 0.5f * u && !tiny(g, u)) {
                val flat = isFlat(g)
                val raised = if (flat) g.cy <= b.t + 0.15f * b.h && g.b < b.cy
                else g.b <= b.cy + 0.15f * b.h && g.cy <= b.t + 0.25f * b.h && g.h <= 1.1f * max(u, b.h)
                if (raised) { high.add(g); continue }
                if (!flat && g.cy < b.cy - 0.2f * b.h && g.b < b.b - 0.2f * b.h) return null // à moitié en l'air
            }
            if (!flushHigh()) return null
            run.addAll(g.strokes)
            if (!tiny(g, u)) base = g
        }
        if (!flushHigh()) return null
        flushRun()
        return out
    }

    /** Groupes à lire, dans l'ordre attendu par [candidates]. */
    fun leaves(row: List<Part>): List<List<Stroke>> = row.flatMap {
        when (it) {
            is Part.Text -> listOf(it.strokes)
            is Part.Frac -> leaves(it.num) + leaves(it.den)
            is Part.Pow -> leaves(it.exp)
            is Part.Sqrt -> leaves(it.index) + leaves(it.body)
            is Part.Integral -> leaves(it.low) + leaves(it.high)
        }
    }

    /**
     * Textes possibles (terminés par « = ») à partir des lectures de chaque groupe, meilleure en premier :
     * d'abord toutes les meilleures, puis une seule changée à la fois.
     */
    fun candidates(row: List<Part>, reads: List<List<String>>): List<String> {
        if (reads.any { it.isEmpty() }) return emptyList()
        val best = reads.map { it[0] }
        val tries = listOf(best) + reads.indices.flatMap { i -> reads[i].drop(1).map { alt -> best.toMutableList().also { it[i] = alt } } }
        return tries.mapNotNull { t -> assemble(row, t.iterator())?.let { "$it =" } }
    }

    private fun assemble(row: List<Part>, reads: Iterator<String>): String? {
        val out = StringBuilder()
        for (part in row) {
            when (part) {
                is Part.Text -> out.append(reads.next().trim().removeSuffix("="))
                is Part.Frac -> {
                    val num = assemble(part.num, reads) ?: return null
                    val den = assemble(part.den, reads) ?: return null
                    // « 1 ½ » : nombre mixte ou produit ? on ne devine pas
                    if (out.lastOrNull()?.isDigit() == true) return null
                    if (num.equals("d", true) && den.equals("dx", true)) out.append("d/dx")
                    else if (row.size == 1) out.append("($num)/($den)")
                    else out.append("(($num)/($den))")
                }
                is Part.Pow -> out.append("^(").append(assemble(part.exp, reads) ?: return null).append(')')
                is Part.Sqrt -> {
                    val index = assemble(part.index, reads) ?: return null
                    val body = assemble(part.body, reads) ?: return null
                    out.append('√')
                    if (index.isNotEmpty()) out.append('[').append(index).append(']')
                    out.append('(').append(body).append(')')
                }
                is Part.Integral -> {
                    val low = assemble(part.low, reads) ?: return null
                    val high = assemble(part.high, reads) ?: return null
                    out.append('∫')
                    if (low.isNotEmpty()) out.append("_($low)^($high)")
                    out.append(' ')
                }
            }
        }
        return out.toString()
    }

    private const val MIN_UNIT = 6f
}
