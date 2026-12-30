package fr.plumier.notes.geometry

import fr.plumier.notes.ai.Expr
import fr.plumier.notes.ai.ExprException
import fr.plumier.notes.ai.curveRuns
import fr.plumier.notes.ai.fmt
import fr.plumier.notes.ai.ticks
import fr.plumier.notes.model.AlignKind
import fr.plumier.notes.model.FontKind
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Plot
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private const val SAMPLES = 400
private const val MAX_CURVES = 8
private const val OPAQUE_BITS = 0xFF000000.toInt()

/**
 * Boîte d'un repère, lue dans ses points : coin bas gauche, vecteur largeur W et vecteur hauteur H. Elle peut être
 * tournée et étirée (parallélogramme) : un point de la boîte est BL + u·W + v·H, u et v dans [0, 1].
 */
internal class AxesFrame(val x: Float, val y: Float, val wx: Float, val wy: Float, val hx: Float, val hy: Float) {
    val width = hypot(wx, wy)
    val height = hypot(hx, hy)
    fun px(u: Float, v: Float) = x + u * wx + v * hx
    fun py(u: Float, v: Float) = y + u * wy + v * hy
    fun u(px: Float, py: Float) = ((px - x) * hy - (py - y) * hx) / (wx * hy - wy * hx)
    fun v(px: Float, py: Float) = (wx * (py - y) - wy * (px - x)) / (wx * hy - wy * hx)
}

/** Points : 0 = bout gauche, 1 = pointe x, 6 = origine, 7 = pointe y, 13 = bout bas. */
internal fun axesFrame(p: List<StrokePoint>) = AxesFrame(
    p[0].x + p[13].x - p[6].x, p[0].y + p[13].y - p[6].y,
    p[1].x - p[0].x, p[1].y - p[0].y, p[7].x - p[13].x, p[7].y - p[13].y,
)

fun Stroke.isPlottable(): Boolean {
    val p = points
    if (!shape || p.size != 14) return false
    fun same(a: Int, b: Int) = abs(p[a].x - p[b].x) < 0.05f && abs(p[a].y - p[b].y) < 0.05f
    if (!same(1, 3) || !same(1, 5) || !same(7, 9) || !same(7, 11) || !same(6, 12) || same(1, 2) || same(7, 8)) return false
    val f = axesFrame(p)
    // y « au-dessus » de x : à l'écran (y vers le bas), le produit vectoriel est négatif
    if (f.width < 5f || f.height < 5f || f.wx * f.hy - f.wy * f.hx > -0.1f * f.width * f.height) return false
    // l'origine est sur les deux axes, entre leurs bouts
    fun onAxis(a: Int, b: Int): Boolean {
        val dx = p[b].x - p[a].x; val dy = p[b].y - p[a].y
        val len = hypot(dx, dy)
        val ox = p[6].x - p[a].x; val oy = p[6].y - p[a].y
        val t = (ox * dx + oy * dy) / (len * len)
        return t in -0.01f..1.01f && abs(ox * dy - oy * dx) / len <= 0.5f + 0.005f * len
    }
    return onAxis(0, 1) && onAxis(13, 7)
}

/** Les quatre coins de la boîte : un repère tourné déborde du rectangle de ses points. */
fun plotCorners(s: Stroke): Box? {
    if (!s.isPlottable()) return null
    val f = axesFrame(s.points)
    val xs = floatArrayOf(f.px(0f, 0f), f.px(1f, 0f), f.px(0f, 1f), f.px(1f, 1f))
    val ys = floatArrayOf(f.py(0f, 0f), f.py(1f, 0f), f.py(0f, 1f), f.py(1f, 1f))
    return Box(xs.min(), ys.min(), xs.max(), ys.max())
}

/**
 * Déplace la croisée des axes pour qu'elle tombe en (0, 0) de la fenêtre (au bord si 0 en est hors), sans changer
 * la boîte. null retire les courbes et laisse les axes où ils sont.
 */
fun plotted(s: Stroke, plot: Plot?): Stroke {
    if (!s.isPlottable()) return s
    if (plot == null || !plot.isDrawable) return s.copy(plot = plot)
    val f = axesFrame(s.points)
    val a = (-plot.xMin / (plot.xMax - plot.xMin)).toFloat().coerceIn(0f, 1f)
    val b = (-plot.yMin / (plot.yMax - plot.yMin)).toFloat().coerceIn(0f, 1f)
    val p = s.points
    fun at(i: Int, u: Float, v: Float) = p[i].copy(x = f.px(u, v), y = f.py(u, v))
    val tx = at(1, 1f, b); val ty = at(7, a, 1f); val o = at(6, a, b)
    // les ailes gardent leur place par rapport à leur pointe
    fun wing(i: Int, tip: StrokePoint, old: StrokePoint) = p[i].copy(x = p[i].x + tip.x - old.x, y = p[i].y + tip.y - old.y)
    return s.copy(
        points = listOf(
            at(0, 0f, b), tx, wing(2, tx, p[1]), tx, wing(4, tx, p[1]), tx, o,
            ty, wing(8, ty, p[7]), ty, wing(10, ty, p[7]), ty, o, at(13, a, 0f),
        ),
        plot = plot,
    )
}

/**
 * Grille, nombres et courbes d'un repère, à dessiner sous ses axes ; tout reste dans la boîte. Gardé dans le trait :
 * le rendu le relit à chaque image. Les ids négatifs ne sont jamais enregistrés (cache de mise en page des nombres).
 */
fun plotItems(s: Stroke): Items = s.plotCache ?: buildPlot(s).also { s.plotCache = it }

private fun buildPlot(s: Stroke): Items {
    val plot = s.plot ?: return Items()
    if (!plot.isDrawable || !s.isPlottable()) return Items()
    val f = axesFrame(s.points)
    val strokes = ArrayList<Stroke>()
    val texts = ArrayList<TextItem>()
    var id = -(s.id * 1000)
    fun line(color: Int, width: Float, pts: List<StrokePoint>) {
        strokes += Stroke(--id, ToolKind.BALLPOINT, color, width, pts)
    }
    fun pt(u: Float, v: Float) = StrokePoint(f.px(u, v), f.py(u, v), 1f, 0f)
    fun u(x: Double) = ((x - plot.xMin) / (plot.xMax - plot.xMin)).toFloat()
    fun v(y: Double) = ((y - plot.yMin) / (plot.yMax - plot.yMin)).toFloat()

    val tx = ticks(plot.xMin, plot.xMax)
    val ty = ticks(plot.yMin, plot.yMax)
    if (plot.grid) {
        val grid = (s.color and 0xFFFFFF) or 0x30000000
        for (x in tx.values) line(grid, 0.8f, listOf(pt(u(x), 0f), pt(u(x), 1f)))
        for (y in ty.values) line(grid, 0.8f, listOf(pt(0f, v(y)), pt(1f, v(y))))
    }

    val size = (min(f.width, f.height) * 0.04f).coerceIn(8f, 15f)
    val angle = Math.toDegrees(atan2(f.wy.toDouble(), f.wx.toDouble())).toFloat().mod(360f)
    val u0 = u(0.0).coerceIn(0f, 1f); val v0 = v(0.0).coerceIn(0f, 1f)
    fun label(text: String, cx: Float, cy: Float) {
        val half = 0.3f * size * text.length
        val h = 1.2f * size
        val mu = min(0.5f, half / f.width); val mv = min(0.5f, h / 2f / f.height)
        val cu = f.u(cx, cy).coerceIn(mu, 1f - mu); val cv = f.v(cx, cy).coerceIn(mv, 1f - mv)
        val w = max(2f * half, size) + size
        texts += TextItem(
            --id, text, f.px(cu, cv) - w / 2f, f.py(cu, cv) - h / 2f, w, size, s.color or OPAQUE_BITS,
            FontKind.SANS, AlignKind.CENTER, angle,
        )
    }
    // le bout des axes est laissé à la flèche et à sa lettre ; le zéro de la croisée serait barré par les axes
    for (x in tx.values) {
        val at = u(x)
        if (at > 0.94f || abs(x) < 1e-12) continue
        val d = 0.75f * size // sous l'axe x : (wy, -wx) pointe vers le haut
        label(fmt(x, tx.decimals).replace('.', ','), f.px(at, v0) - f.wy / f.width * d, f.py(at, v0) + f.wx / f.width * d)
    }
    for (y in ty.values) {
        val at = v(y)
        if (at > 0.94f || abs(y) < 1e-12) continue
        val text = fmt(y, ty.decimals).replace('.', ',')
        val d = 0.3f * size * text.length + 3f // à gauche de l'axe y : (-hy, hx) pointe vers la droite
        label(text, f.px(u0, at) + f.hy / f.height * d, f.py(u0, at) - f.hx / f.height * d)
    }

    val xs = DoubleArray(SAMPLES + 1) { plot.xMin + (plot.xMax - plot.xMin) * it / SAMPLES }
    val width = s.widthDp.coerceIn(2f, 4f)
    for (curve in plot.curves.take(MAX_CURVES)) {
        val e = try {
            Expr.parse(curve.expr)
        } catch (_: ExprException) {
            continue // les autres courbes restent ; le dialogue dit ce qui ne va pas
        }
        val ys = DoubleArray(xs.size) { e.eval(xs[it]) }
        for (run in curveRuns(xs, ys, plot.yMin, plot.yMax)) line(curve.color or OPAQUE_BITS, width, run.map { pt(u(it.first), v(it.second)) })
    }
    return Items(strokes = strokes, texts = texts)
}

/** Lettres « x » et « y » posées près des pointes de [axes], avec le rang de leur pointe. */
fun axisLetters(texts: List<TextItem>, axes: Stroke, height: TextHeight): List<Pair<TextItem, Int>> {
    val used = HashSet<Long>()
    return listOf("x" to 1, "y" to 7).mapNotNull { (name, i) ->
        val tip = axes.points[i]
        fun dist(t: TextItem) = hypot(t.x + t.w / 2f - tip.x, t.y + height(t) / 2f - tip.y)
        val t = texts.filter { it.text == name && !it.comment && !it.latex && it.id !in used && dist(it) <= 2f * it.size }
            .minByOrNull(::dist) ?: return@mapNotNull null
        used += t.id
        t to i
    }
}

/** Les lettres de [old] suivies jusqu'aux pointes de [new] : (avant, après). */
fun movedAxisLetters(texts: List<TextItem>, old: Stroke, new: Stroke, height: TextHeight): List<Pair<TextItem, TextItem>> =
    axisLetters(texts, old, height).mapNotNull { (t, i) ->
        val dx = new.points[i].x - old.points[i].x; val dy = new.points[i].y - old.points[i].y
        if (dx == 0f && dy == 0f) null else t to t.copy(x = t.x + dx, y = t.y + dy)
    }
