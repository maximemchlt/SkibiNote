package fr.plumier.notes.ai

import fr.plumier.notes.geometry.TextHeight
import fr.plumier.notes.geometry.shapePoints
import fr.plumier.notes.model.AlignKind
import fr.plumier.notes.model.FontKind
import fr.plumier.notes.model.PAGE_H
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private const val MARGIN = 48f
private const val CONTENT_W = PAGE_W - 2 * MARGIN
private const val TOP = MARGIN
private const val LIMIT = PAGE_H - MARGIN // bas de la zone utile
private const val BODY = 22f
private val INK = 0xFF1A1A1A.toInt()
private val GREY = 0xFF444444.toInt()
private val GRID = 0xFFC8C8C8.toInt()
private val ACCENT = 0xFF1E5AA8.toInt()
private val CURVE_COLORS = intArrayOf(ACCENT, 0xFFC0392B.toInt(), 0xFF1E8449.toInt(), 0xFFD68910.toInt(), 0xFF7D3C98.toInt(), 0xFF148F77.toInt())
private val STYLE = PageStyle(paper = Paper.BLANK)

private fun pt(x: Float, y: Float) = StrokePoint(x, y, 0.6f, 0f)
private fun rect(l: Float, t: Float, r: Float, b: Float) = listOf(pt(l, t), pt(r, t), pt(r, b), pt(l, b), pt(l, t))
private fun shorten(s: String, n: Int) = if (s.length <= n) s else s.take(n - 1) + "…"
private fun refText(ref: Int, refs: RefLabel) = if (ref > 0) " (${refs(ref)})" else ""

/** Une page en construction. Tous les ids restent à 0 : le dépôt les renouvelle à l'insertion. */
private class Sheet {
    val strokes = ArrayList<Stroke>()
    val texts = ArrayList<TextItem>()
    val isEmpty get() = strokes.isEmpty() && texts.isEmpty()
    /** z croissant : l'ordre de dessin est celui de l'ajout. */
    fun line(color: Int, width: Float, pts: List<StrokePoint>) {
        strokes += Stroke(0, ToolKind.BALLPOINT, color, width, pts, strokes.size.toLong())
    }
    fun page() = Page(0, STYLE, strokes.toList(), emptyList(), texts.toList())
}

private val TOKEN = Regex("""\S+\s*""")

/** Mots avec leur espace final, les mots de plus de 40 caractères coupés : de quoi paginer sans rien perdre. */
private fun tokens(s: String): List<String> = TOKEN.findAll(s).flatMap { m ->
    val t = m.value
    if (t.trimEnd().length <= 40) sequenceOf(t) else t.chunked(40).asSequence()
}.toList()

/** Écoulement de texte et de blocs de haut en bas, avec saut de page automatique. */
private class Flow(val height: TextHeight) {
    val sheets = arrayListOf(Sheet())
    var y = TOP
    val cur get() = sheets.last()

    fun newPage() {
        if (!cur.isEmpty) sheets += Sheet()
        y = TOP
    }

    fun pages(): List<Page> = sheets.filter { !it.isEmpty }.map { it.page() }

    private fun mk(text: String, x: Float, w: Float, size: Float, color: Int, font: FontKind, align: AlignKind) =
        TextItem(0, text, x, y, w, size, color, font, align)

    fun heading(title: String) {
        if (title.isNotBlank()) add(title.trim(), 34f, ACCENT, reserve = 120f, gap = 20f)
    }

    /**
     * Ajoute [text] ; [reserve] = place à garder dessous (un titre ne reste pas seul en bas de page).
     * Un bloc qui tient sur une page passe en entier à la page suivante ; un bloc plus haut qu'une page est coupé entre deux mots.
     */
    fun add(
        text: String, size: Float = BODY, color: Int = INK, font: FontKind = FontKind.SANS, align: AlignKind = AlignKind.LEFT,
        x: Float = MARGIN, w: Float = CONTENT_W - (x - MARGIN), gap: Float = size * 0.5f, reserve: Float = 0f,
    ) {
        var rest = text.trim()
        while (rest.isNotEmpty()) {
            val item = mk(rest, x, w, size, color, font, align)
            val h = height(item)
            val room = LIMIT - y
            val fresh = y <= TOP + 0.5f
            if (h + reserve <= room || (fresh && h <= room)) {
                cur.texts += item; y += h + gap
                return
            }
            if (!fresh && (h + reserve <= LIMIT - TOP || room < size * 3)) { newPage(); continue }
            val (head, tail) = cut(item, h, room)
            cur.texts += item.copy(text = head)
            rest = tail
            newPage()
        }
    }

    /** Plus long début de [item] qui tient dans [room] (au moins un mot), et le reste. */
    private fun cut(item: TextItem, whole: Float, room: Float): Pair<String, String> {
        val toks = tokens(item.text)
        val n = toks.size
        fun head(k: Int) = toks.subList(0, k).joinToString("").trimEnd()
        fun fits(k: Int) = height(item.copy(text = head(k))) <= room
        var lo = 0 // plus grand k connu qui tient
        var hi = n + 1 // plus petit k connu qui ne tient pas
        var probe = (n * (room / whole)).toInt().coerceIn(1, n) // estimation proportionnelle, puis dichotomie
        while (hi - lo > 1) {
            if (fits(probe)) lo = probe else hi = probe
            probe = if (hi > n) min(n, max(lo * 2, lo + 1)) else (lo + hi) / 2
        }
        val k = max(lo, 1)
        return head(k) to toks.subList(k, n).joinToString("").trimStart()
    }

    /** Fiche encadrée : recto, trait, verso. Trop grande pour une page, elle est écrite sans cadre. */
    fun card(front: String, back: String) {
        val pad = 14f
        val x = MARGIN + pad; val w = CONTENT_W - 2 * pad
        val fi = mk(front.trim(), x, w, BODY, INK, FontKind.SANS, AlignKind.LEFT)
        val bi = mk(back.trim(), x, w, 20f, GREY, FontKind.SANS, AlignKind.LEFT)
        val hf = height(fi); val hb = height(bi)
        val total = 3 * pad + hf + hb
        if (total > LIMIT - TOP) { add("${front.trim()}\n\n${back.trim()}"); return }
        if (y + total > LIMIT) newPage()
        val top = y
        cur.line(ACCENT, 2f, rect(MARGIN, top, MARGIN + CONTENT_W, top + total))
        val sep = top + pad + hf + pad / 2
        cur.line(GRID, 1.5f, listOf(pt(MARGIN + pad, sep), pt(MARGIN + CONTENT_W - pad, sep)))
        cur.texts += fi.copy(y = top + pad)
        cur.texts += bi.copy(y = top + 2 * pad + hf)
        y = top + total + 18f
    }

    fun blocks(blocks: List<Block>, refs: RefLabel) {
        val sizes = floatArrayOf(34f, 28f, 24f, 22f, 22f, 22f)
        for (b in blocks) when (b) {
            is Block.Heading -> {
                val s = sizes[(b.level - 1).coerceIn(0, 5)]
                add(Markup.plain(b.spans, refs), s, if (b.level <= 2) ACCENT else INK, reserve = s * 4, gap = s * 0.4f)
            }
            is Block.Para -> add(Markup.plain(b.spans, refs))
            is Block.Item -> add("${b.marker} ${Markup.plain(b.spans, refs)}", x = MARGIN + 20f + b.depth.coerceIn(0, 4) * 24f, gap = 6f)
            is Block.Table -> add(tableText(b, refs), 16f, font = FontKind.MONO)
        }
    }
}

/** Tableau en texte à chasse fixe, colonnes alignées. */
private fun tableText(t: Block.Table, refs: RefLabel): String {
    val rows = t.rows.map { r -> r.map { Markup.plain(it, refs) } }
    val cols = rows.maxOfOrNull { it.size } ?: return ""
    val widths = IntArray(cols) { c -> rows.maxOf { it.getOrElse(c) { "" }.length } }
    fun line(r: List<String>) = (0 until cols).joinToString(" | ") { c -> r.getOrElse(c) { "" }.padEnd(widths[c]) }.trimEnd()
    val sb = ArrayList<String>()
    rows.forEachIndexed { i, r ->
        sb += line(r)
        if (i == 0 && t.header) sb += widths.joinToString("-+-") { "-".repeat(it) }
    }
    return sb.joinToString("\n")
}

internal class Ticks(val values: List<Double>, val decimals: Int)

/** Graduations « rondes » (1, 2, 5 × 10^k) dans [lo, hi], environ six. */
internal fun ticks(lo: Double, hi: Double): Ticks {
    val raw = (hi - lo) / 6.0
    val mag = 10.0.pow(floor(log10(raw)))
    val r = raw / mag
    val step = mag * (if (r <= 1.0) 1.0 else if (r <= 2.0) 2.0 else if (r <= 5.0) 5.0 else 10.0)
    val first = ceil(lo / step - 1e-9).toLong()
    val last = floor(hi / step + 1e-9).toLong()
    val values = if (last - first > 50) emptyList() else (first..last).map { it * step }
    return Ticks(values, max(0, -floor(log10(step)).toInt()))
}

internal fun fmt(v: Double, decimals: Int): String {
    val a = abs(v)
    if (a != 0.0 && (a >= 1e6 || a < 1e-4)) return String.format(Locale.ROOT, "%.3g", v)
    return String.format(Locale.ROOT, "%.${decimals}f", if (a < 1e-12) 0.0 else v)
}

/** Échelle verticale : tout ce qui est fini, sauf si quelques valeurs extrêmes écrasent le reste (asymptotes). */
internal fun autoRange(values: List<Double>): Pair<Double, Double> {
    val all = values.filter { it.isFinite() }.sorted()
    var lo = -1.0; var hi = 1.0
    if (all.isNotEmpty()) {
        val q = { p: Double -> all[((all.size - 1) * p).roundToInt()] }
        val full = all.last() - all.first()
        val core = q(0.98) - q(0.02)
        if (full <= 3 * core + 1e-12) { lo = all.first(); hi = all.last() } else { lo = q(0.02); hi = q(0.98) }
    }
    if (hi - lo < 1e-9 * max(1.0, abs(hi))) {
        val c = (lo + hi) / 2
        val half = max(1.0, abs(c) * 0.1)
        lo = c - half; hi = c + half
    } else {
        val pad = (hi - lo) * 0.06
        lo -= pad; hi += pad
    }
    return lo to hi
}

/** Morceaux continus (x, y) d'une courbe échantillonnée, recadrés dans [lo, hi] et coupés aux asymptotes. */
internal fun curveRuns(xs: DoubleArray, ys: DoubleArray, lo: Double, hi: Double): List<List<Pair<Double, Double>>> {
    val span = hi - lo
    val out = ArrayList<List<Pair<Double, Double>>>()
    var run = ArrayList<Pair<Double, Double>>()
    fun flush() { if (run.size >= 2) out.add(run); run = ArrayList() }
    for (i in 0 until xs.size - 1) {
        val a = ys[i]; val b = ys[i + 1]
        if (!a.isFinite() || !b.isFinite()) { flush(); continue }
        // Asymptote (1/x, tan) : le signe change avec un grand saut, ou le sens s'inverse d'un coup. Pas de trait vertical.
        val prev = if (i > 0) ys[i - 1] else Double.NaN
        val pole = a * b < 0 && (abs(b - a) > 0.5 * span ||
            (prev.isFinite() && (b - a) * (a - prev) < 0 && abs(b - a) > 2 * abs(a - prev)))
        if (pole) { flush(); continue }
        // Recadrage du segment dans [lo, hi] ; t0 et t1 = parties de la distance conservées.
        var t0 = 0.0; var t1 = 1.0
        val d = b - a
        if (d == 0.0) {
            if (a < lo || a > hi) { flush(); continue }
        } else {
            val ta = (lo - a) / d; val tb = (hi - a) / d
            t0 = max(0.0, min(ta, tb)); t1 = min(1.0, max(ta, tb))
            if (t0 > t1) { flush(); continue }
        }
        if (t0 > 0.0) flush() // la courbe entre dans la vue par un bord
        if (run.isEmpty()) run.add(xs[i] + (xs[i + 1] - xs[i]) * t0 to a + d * t0)
        run.add(xs[i] + (xs[i + 1] - xs[i]) * t1 to a + d * t1)
        if (t1 < 1.0) flush() // elle sort par un bord
    }
    flush()
    return out
}

private class Cell(val cx: Float, val cy: Float, val w: Float, val h: Float)

/** Point où la demi-droite partant du centre de [c] dans la direction (dx, dy) sort du cadre. */
private fun border(c: Cell, dx: Float, dy: Float): Pair<Float, Float> {
    if (dx == 0f && dy == 0f) return c.cx to c.cy
    val tx = if (dx != 0f) c.w / 2 / abs(dx) else Float.MAX_VALUE
    val ty = if (dy != 0f) c.h / 2 / abs(dy) else Float.MAX_VALUE
    val t = min(tx, ty)
    return (c.cx + dx * t) to (c.cy + dy * t)
}

/** Transforme un résultat de l'assistant en pages de carnet, sans rien enregistrer. Toutes les pages ont des ids à 0. */
object PageMaker {
    private const val PL = 90f
    private const val PR = 750f
    private const val PT = 120f
    private const val PB = 720f
    private const val SAMPLES = 400
    private const val GAP_X = 30f
    private const val LANE_W = CONTENT_W - 64f // les liens qui contournent les rangées passent à droite
    private const val GAP_Y = 56f

    /** Texte Markdown (titres, listes, tableaux, renvois) sur autant de pages qu'il faut. Vide si rien à écrire. */
    fun document(title: String, markdown: String, height: TextHeight, refs: RefLabel = Markup.defaultRef): List<Page> {
        val f = Flow(height)
        f.heading(title)
        f.blocks(Markup.parse(markdown), refs)
        return f.pages()
    }

    /** Une fiche encadrée par carte (recto, trait, verso), plusieurs par page. */
    fun cards(cards: Cards, title: String, height: TextHeight, refs: RefLabel = Markup.defaultRef): List<Page> {
        if (cards.items.isEmpty()) return emptyList()
        val f = Flow(height)
        f.heading(title)
        cards.items.forEach { f.card(it.front, it.back + refText(it.ref, refs)) }
        return f.pages()
    }

    /** Questions numérotées, puis les réponses sur une page à part, à la fin. */
    fun quiz(quiz: Quiz, title: String, height: TextHeight, refs: RefLabel = Markup.defaultRef): List<Page> =
        qa(
            title, height,
            quiz.items.map { q -> q.question.trim() + q.choices.withIndex().joinToString("") { (j, c) -> "\n    ${'A' + j}. $c" } },
            quiz.items.map { q ->
                val good = q.choices.getOrNull(q.answer)?.let { "${'A' + q.answer}. $it" } ?: "?"
                good + (if (q.why.isBlank()) "" else " — ${q.why.trim()}") + refText(q.ref, refs)
            },
        )

    fun openQuestions(q: OpenQuestions, title: String, height: TextHeight, refs: RefLabel = Markup.defaultRef): List<Page> =
        qa(title, height, q.items.map { it.question.trim() }, q.items.map { it.answer.trim() + refText(it.ref, refs) })

    private fun qa(title: String, height: TextHeight, questions: List<String>, answers: List<String>): List<Page> {
        if (questions.isEmpty()) return emptyList()
        val f = Flow(height)
        f.heading(title)
        questions.forEachIndexed { i, q -> f.add("${i + 1}. $q", gap = 22f) }
        f.newPage()
        f.add("Réponses", 30f, ACCENT, reserve = 120f, gap = 16f)
        f.add(answers.mapIndexed { i, a -> "${i + 1}. $a" }.joinToString("\n\n"))
        return f.pages()
    }

    /**
     * Graphique sur une page : cadre, grille, graduations, axes (par zéro quand il est dans la vue) et courbes en traits (6 au plus).
     * Une valeur infinie ou hors domaine coupe le trait ; un saut de signe très grand (1/x, tan) aussi, au lieu d'un trait vertical.
     * Les courbes sont recadrées dans la vue ; une courbe plate reçoit une échelle constante autour de sa valeur.
     * Une expression non comprise est signalée dans la légende. Vide s'il n'y a aucune courbe.
     */
    fun plot(plot: Plot, title: String, height: TextHeight): List<Page> {
        if (plot.curves.isEmpty()) return emptyList()
        var xa = plot.xMin; var xb = plot.xMax
        if (!xa.isFinite() || !xb.isFinite()) { xa = -10.0; xb = 10.0 }
        if (xa > xb) { val t = xa; xa = xb; xb = t }
        if (xb - xa < 1e-9) { xa -= 1.0; xb += 1.0 }
        val curves = plot.curves.take(6)
        val xs = DoubleArray(SAMPLES + 1) { xa + (xb - xa) * it / SAMPLES }

        class Sampled(val curve: Curve, val ys: DoubleArray?, val error: String?)
        val sampled = curves.map { c ->
            try {
                val e = Expr.parse(c.expression)
                Sampled(c, DoubleArray(xs.size) { e.eval(xs[it]) }, null)
            } catch (e: ExprException) {
                Sampled(c, null, e.message)
            }
        }

        val (lo, hi) = autoRange(sampled.flatMap { s -> s.ys?.toList().orEmpty() })
        val x0 = xa; val x1 = xb; val y0 = lo; val y1 = hi
        fun px(x: Double) = (PL + (x - x0) / (x1 - x0) * (PR - PL)).toFloat()
        fun py(y: Double) = (PB - (y - y0) / (y1 - y0) * (PB - PT)).toFloat()

        val sheet = Sheet()
        fun label(text: String, x: Float, y: Float, w: Float, size: Float, color: Int, align: AlignKind, centerY: Boolean = false) {
            val item = TextItem(0, text, x, y, w, size, color, FontKind.SANS, align)
            val h = height(item)
            sheet.texts += if (centerY) item.copy(y = (y - h / 2).coerceIn(0f, PAGE_H - h)) else item
        }

        if (title.isNotBlank()) label(shorten(title.trim(), 70), MARGIN, TOP, CONTENT_W, 26f, ACCENT, AlignKind.LEFT)
        val tx = ticks(xa, xb); val ty = ticks(lo, hi)
        for (v in tx.values) {
            val p = px(v)
            sheet.line(GRID, 1f, listOf(pt(p, PT), pt(p, PB)))
            label(fmt(v, tx.decimals), p - 35f, PB + 8f, 70f, 14f, GREY, AlignKind.CENTER)
        }
        for (v in ty.values) {
            val p = py(v)
            sheet.line(GRID, 1f, listOf(pt(PL, p), pt(PR, p)))
            label(fmt(v, ty.decimals), PL - 78f, p, 70f, 14f, GREY, AlignKind.RIGHT, centerY = true)
        }
        sheet.line(GREY, 1.5f, rect(PL, PT, PR, PB))
        if (lo <= 0.0 && 0.0 <= hi) sheet.line(INK, 2f, shapePoints(ShapeKind.ARROW, PL, py(0.0), PR, py(0.0)))
        if (xa <= 0.0 && 0.0 <= xb) sheet.line(INK, 2f, shapePoints(ShapeKind.ARROW, px(0.0), PB, px(0.0), PT))

        for ((ci, s) in sampled.withIndex()) {
            val ys = s.ys ?: continue
            val color = CURVE_COLORS[ci % CURVE_COLORS.size]
            for (run in curveRuns(xs, ys, lo, hi)) sheet.line(color, 2.5f, run.map { pt(px(it.first), py(it.second)) })
        }

        var ly = PB + 60f
        for ((ci, s) in sampled.withIndex()) {
            val name = if (s.curve.label.isBlank()) "y = ${s.curve.expression.trim()}" else "${s.curve.label.trim()} : y = ${s.curve.expression.trim()}"
            val text = if (s.error != null) shorten("(non comprise : ${s.error}) $name", 80) else shorten(name, 80)
            val item = TextItem(0, text, MARGIN + 46f, ly, CONTENT_W - 46f, 18f, if (s.error != null) GREY else INK, FontKind.SANS, AlignKind.LEFT)
            val h = height(item)
            if (ly + h > LIMIT) break
            if (s.error == null) {
                val m = ly + min(h, 24f) / 2
                sheet.line(CURVE_COLORS[ci % CURVE_COLORS.size], 3f, listOf(pt(MARGIN, m), pt(MARGIN + 34f, m)))
            }
            sheet.texts += item
            ly += h + 8f
        }
        if (plot.curves.size > curves.size && ly + 24f <= LIMIT) label("(${plot.curves.size - curves.size} autre(s) courbe(s) non tracée(s))", MARGIN, ly, CONTENT_W, 16f, GREY, AlignKind.LEFT)
        return listOf(sheet.page())
    }

    /**
     * Schéma en cadres et flèches, disposé par niveaux (les liens qui bouclent sont tracés sans fausser les niveaux ;
     * les nœuds sans lien sont en dernière rangée). Un niveau large est réparti sur plusieurs rangées.
     * Trop grand pour une page : réduit (jusqu'à 75 %), sinon réparti sur plusieurs pages, les liens d'une page à l'autre
     * étant listés à la fin. Vide s'il n'y a aucun nœud.
     */
    fun diagram(d: Diagram, height: TextHeight): List<Page> {
        val nodes = d.nodes.filter { it.id.isNotBlank() && it.label.isNotBlank() }.distinctBy { it.id }
        if (nodes.isEmpty()) return emptyList()
        val n = nodes.size
        val index = nodes.withIndex().associate { it.value.id to it.index }
        val edges = d.edges.filter { it.from != it.to && it.from in index && it.to in index }.distinct()
        val ends = edges.map { index.getValue(it.from) to index.getValue(it.to) }

        // Parcours en profondeur : les arêtes qui referment un cycle sont mises de côté pour calculer les niveaux.
        val out = Array(n) { ArrayList<Int>() }
        ends.forEach { (u, v) -> out[u].add(v) }
        val state = IntArray(n); val pos = IntArray(n)
        val post = ArrayList<Int>()
        val back = HashSet<Long>()
        val stack = ArrayDeque<Int>()
        for (s in 0 until n) {
            if (state[s] != 0) continue
            state[s] = 1; stack.addLast(s)
            while (stack.isNotEmpty()) {
                val u = stack.last()
                if (pos[u] < out[u].size) {
                    val v = out[u][pos[u]++]
                    if (state[v] == 0) { state[v] = 1; stack.addLast(v) } else if (state[v] == 1) back.add(u.toLong() * n + v)
                } else { state[u] = 2; post.add(u); stack.removeLast() }
            }
        }
        val level = IntArray(n)
        val preds = Array(n) { ArrayList<Int>() }
        for (u in post.asReversed()) for (v in out[u]) {
            if (u.toLong() * n + v in back) continue
            level[v] = max(level[v], level[u] + 1); preds[v].add(u)
        }
        val linked = BooleanArray(n)
        ends.forEach { (u, v) -> linked[u] = true; linked[v] = true }
        val maxLevel = (0 until n).filter { linked[it] }.maxOfOrNull { level[it] } ?: -1
        for (v in 0 until n) if (!linked[v]) level[v] = maxLevel + 1
        val levels = (0..level.max()).map { l -> (0 until n).filter { level[it] == l }.toMutableList() }.filter { it.isNotEmpty() }
        val rank = IntArray(n)
        for ((l, lv) in levels.withIndex()) {
            if (l > 0) lv.sortBy { v -> preds[v].map { rank[it] }.average().let { if (it.isNaN()) 0.0 else it } } // limite les croisements
            lv.forEachIndexed { i, v -> rank[v] = i }
        }

        val k = levels.maxOf { it.size }.coerceIn(1, 5)
        val bw = ((LANE_W - (k - 1) * GAP_X) / k).coerceIn(100f, 220f)
        val rows = levels.flatMap { it.chunked(k) }
        fun nodeText(v: Int, s: Float) = TextItem(0, shorten(nodes[v].label.trim(), 100), 0f, 0f, bw - 16f * s, 18f * s, INK, FontKind.SANS, AlignKind.CENTER)
        fun rowHeights(s: Float) = FloatArray(rows.size) { r -> rows[r].maxOf { v -> max(40f * s, height(nodeText(v, s)) + 16f * s) } }
        fun total(h: FloatArray, s: Float) = h.sum() + (h.size - 1) * GAP_Y * s

        val f = Flow(height)
        f.heading(d.title)
        val first = LIMIT - f.y
        var scale = 1f
        var hs = rowHeights(1f)
        if (total(hs, 1f) > first) for (s in listOf(0.85f, 0.75f)) {
            val h = rowHeights(s)
            if (total(h, s) <= first) { scale = s; hs = h; break }
        }
        val gap = GAP_Y * scale

        val groups = ArrayList<List<Int>>() // rangées de chaque page
        var group = ArrayList<Int>()
        var used = 0f; var cap = first
        for (r in rows.indices) {
            if (group.isNotEmpty() && used + gap + hs[r] > cap) { groups.add(group); group = ArrayList(); used = 0f; cap = LIMIT - TOP }
            used += (if (group.isEmpty()) 0f else gap) + hs[r]
            group.add(r)
        }
        groups.add(group)

        val pairs = HashMap<Long, MutableList<Int>>() // liens entre deux mêmes nœuds : écartés pour ne pas se superposer
        ends.forEachIndexed { ei, (u, v) -> pairs.getOrPut(min(u, v).toLong() * n + max(u, v)) { ArrayList() }.add(ei) }
        val cells = HashMap<Int, Cell>()
        val pageOf = IntArray(n) { -1 }
        val rowOf = IntArray(n)
        rows.forEachIndexed { r, row -> row.forEach { rowOf[it] = r } }
        var y = f.y
        var slot = 0
        for ((gi, g) in groups.withIndex()) {
            if (gi > 0) { f.newPage(); y = f.y }
            for ((ri, r) in g.withIndex()) {
                if (ri > 0) y += gap
                val row = rows[r]; val h = hs[r]
                val x0 = MARGIN + (LANE_W - (row.size * bw + (row.size - 1) * GAP_X)) / 2f
                for ((i, v) in row.withIndex()) {
                    val x = x0 + i * (bw + GAP_X)
                    cells[v] = Cell(x + bw / 2, y + h / 2, bw, h); pageOf[v] = gi
                    f.cur.line(INK, 2f, rect(x, y, x + bw, y + h))
                    val item = nodeText(v, scale)
                    f.cur.texts += item.copy(x = x + 8f * scale, y = y + (h - height(item)) / 2f)
                }
                y += h
            }
            for ((ei, e) in edges.withIndex()) {
                val (u, v) = ends[ei]
                if (pageOf[u] != gi || pageOf[v] != gi) continue
                val a = cells.getValue(u); val b = cells.getValue(v)
                val lx: Float; val ly: Float // milieu du lien, pour son libellé
                if (abs(rowOf[u] - rowOf[v]) > 1) {
                    // Lien qui saute des rangées : il contourne les cadres par la droite au lieu de les traverser.
                    val between = (min(rowOf[u], rowOf[v])..max(rowOf[u], rowOf[v])).flatMap { rows[it] }
                    val xr = between.maxOf { cells.getValue(it).let { c -> c.cx + c.w / 2 } } + 16f + 10f * (slot++ % 5)
                    val sx = a.cx + a.w / 2; val ex = b.cx + b.w / 2
                    f.cur.line(ACCENT, 2f, listOf(pt(sx, a.cy), pt(xr, a.cy), pt(xr, b.cy)) + shapePoints(ShapeKind.ARROW, xr, b.cy, ex, b.cy))
                    lx = xr; ly = (a.cy + b.cy) / 2
                } else {
                    val sib = pairs.getValue(min(u, v).toLong() * n + max(u, v))
                    val off = (sib.indexOf(ei) - (sib.size - 1) / 2f) * 16f * scale
                    val ca = cells.getValue(min(u, v)); val cb = cells.getValue(max(u, v))
                    val len = hypot(cb.cx - ca.cx, cb.cy - ca.cy).coerceAtLeast(1f)
                    val ox = -(cb.cy - ca.cy) / len * off; val oy = (cb.cx - ca.cx) / len * off
                    val dx = b.cx - a.cx; val dy = b.cy - a.cy
                    val (sx, sy) = border(a, dx, dy)
                    val (ex, ey) = border(b, -dx, -dy)
                    f.cur.line(ACCENT, 2f, shapePoints(ShapeKind.ARROW, sx + ox, sy + oy, ex + ox, ey + oy))
                    lx = (sx + ex) / 2 + ox; ly = (sy + ey) / 2 + oy
                }
                if (e.label.isNotBlank()) {
                    val w = 120f * scale
                    val item = TextItem(0, shorten(e.label.trim(), 40), 0f, 0f, w, 14f * scale, ACCENT, FontKind.SANS, AlignKind.LEFT)
                    val h = height(item)
                    f.cur.texts += item.copy(
                        x = (lx + 6f).coerceIn(8f, PAGE_W - 8f - w),
                        y = (ly - h / 2).coerceIn(4f, PAGE_H - 4f - h),
                    )
                }
            }
        }
        f.y = y + 24f
        val across = ends.indices.filter { pageOf[ends[it].first] != pageOf[ends[it].second] }
        if (across.isNotEmpty()) {
            f.add("Liens entre les pages", 26f, ACCENT, reserve = 80f, gap = 12f)
            f.add(across.joinToString("\n") { ei ->
                val e = edges[ei]
                "• ${nodes[ends[ei].first].label.trim()} → ${nodes[ends[ei].second].label.trim()}" + if (e.label.isBlank()) "" else " : ${e.label.trim()}"
            })
        }
        return f.pages()
    }
}
