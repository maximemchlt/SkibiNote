package fr.plumier.notes.geometry

import fr.plumier.notes.model.COMMENT_SIZE
import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2f
    val cy get() = (t + b) / 2f
    fun union(o: Box) = Box(min(l, o.l), min(t, o.t), max(r, o.r), max(b, o.b))
}

/** Hauteur d'un bloc de texte, fournie par le rendu. */
typealias TextHeight = (TextItem) -> Float

fun boxOf(s: Stroke): Box {
    if (s.points.isEmpty()) return Box(0f, 0f, 0f, 0f)
    val b = s.bounds(); val hw = s.widthDp / 2f
    return Box(b[0] - hw, b[1] - hw, b[2] + hw, b[3] + hw)
}

/** Boîte alignée sur les axes d'un rectangle (centre cx,cy) tourné de [deg]. */
private fun rotBox(cx: Float, cy: Float, w: Float, h: Float, deg: Float): Box {
    val a = Math.toRadians(deg.toDouble())
    val c = abs(cos(a)).toFloat(); val s = abs(sin(a)).toFloat()
    val hw = (w * c + h * s) / 2f; val hh = (w * s + h * c) / 2f
    return Box(cx - hw, cy - hh, cx + hw, cy + hh)
}

fun boxOf(i: ImageItem) = rotBox(i.x + i.w / 2f, i.y + i.h / 2f, i.w, i.h, i.rotation)

/** Un commentaire est une icône carrée de COMMENT_SIZE, sans rotation, quelles que soient ses autres valeurs. */
private fun textW(t: TextItem) = if (t.comment) COMMENT_SIZE else t.w
private fun textH(t: TextItem, height: TextHeight) = if (t.comment) COMMENT_SIZE else height(t)
private fun textRot(t: TextItem) = if (t.comment) 0f else t.rotation

fun boxOf(t: TextItem, height: TextHeight): Box {
    val h = textH(t, height)
    return rotBox(t.x + textW(t) / 2f, t.y + h / 2f, textW(t), h, textRot(t))
}

fun boxOf(items: Items, height: TextHeight): Box? =
    (items.strokes.map { boxOf(it) } + items.images.map { boxOf(it) } + items.texts.map { boxOf(it, height) })
        .reduceOrNull { a, b -> a.union(b) }

/** p' = centre + R(degrees) * scale * S(sx, sy) * (p - centre) + (dx, dy). [sx], [sy] étirent sans changer les épaisseurs. */
data class Xf(
    val cx: Float, val cy: Float, val scale: Float = 1f, val degrees: Float = 0f, val dx: Float = 0f, val dy: Float = 0f,
    val sx: Float = 1f, val sy: Float = 1f,
) {
    private val rad = Math.toRadians(degrees.toDouble())
    private val co = (cos(rad) * scale).toFloat()
    private val si = (sin(rad) * scale).toFloat()
    fun x(px: Float, py: Float) = cx + co * sx * (px - cx) - si * sy * (py - cy) + dx
    fun y(px: Float, py: Float) = cy + si * sx * (px - cx) + co * sy * (py - cy) + dy
}

private fun norm360(d: Float): Float {
    val m = ((d % 360f) + 360f) % 360f
    return if (m >= 360f) 0f else m
}

/** Agrandir ou rétrécir garde l'épaisseur des traits. */
fun Items.transformed(x: Xf, height: TextHeight): Items = Items(
    strokes.map { s ->
        s.copy(points = s.points.map { it.copy(x = x.x(it.x, it.y), y = x.y(it.x, it.y)) })
    },
    images.map { i ->
        val c = i.x + i.w / 2f; val d = i.y + i.h / 2f
        val w = i.w * x.scale * x.sx; val h = i.h * x.scale * x.sy
        i.copy(x = x.x(c, d) - w / 2f, y = x.y(c, d) - h / 2f, w = w, h = h, rotation = norm360(i.rotation + x.degrees))
    },
    texts.map { t ->
        if (t.comment) { // l'icône suit le groupe sans être ni agrandie ni tournée
            val c = COMMENT_SIZE / 2f
            return@map t.copy(x = x.x(t.x + c, t.y + c) - c, y = x.y(t.x + c, t.y + c) - c)
        }
        val h0 = height(t)
        val w = t.w * x.scale; val h = h0 * x.scale
        t.copy(
            x = x.x(t.x + t.w / 2f, t.y + h0 / 2f) - w / 2f, y = x.y(t.x + t.w / 2f, t.y + h0 / 2f) - h / 2f,
            w = w, size = t.size * x.scale, rotation = norm360(t.rotation + x.degrees),
        )
    },
)

/** Règle pair-impair : le point est-il dans la boucle, implicitement fermée ? */
private fun inside(loop: List<StrokePoint>, px: Float, py: Float): Boolean {
    var in_ = false
    var j = loop.size - 1
    for (i in loop.indices) {
        val a = loop[i]; val b = loop[j]
        if ((a.y > py) != (b.y > py) && px < (b.x - a.x) * (py - a.y) / (b.y - a.y) + a.x) in_ = !in_
        j = i
    }
    return in_
}

fun lassoPick(page: Page, loop: List<StrokePoint>, height: TextHeight): Set<Long> {
    if (loop.size < 3) return emptySet()
    val lb = Box(loop.minOf { it.x }, loop.minOf { it.y }, loop.maxOf { it.x }, loop.maxOf { it.y })
    fun overlaps(b: Box) = b.l <= lb.r && b.r >= lb.l && b.t <= lb.b && b.b >= lb.t
    return buildSet {
        for (s in page.strokes) {
            if (s.points.isEmpty() || !overlaps(boxOf(s))) continue
            if (s.points.count { inside(loop, it.x, it.y) } * 10 >= s.points.size * 6) add(s.id)
        }
        for (i in page.images) if (overlaps(boxOf(i)) && inside(loop, i.x + i.w / 2f, i.y + i.h / 2f)) add(i.id)
        for (t in page.texts) {
            val b = boxOf(t, height)
            if (overlaps(b) && inside(loop, b.cx, b.cy)) add(t.id)
        }
    }
}

/** Le point (x,y) est-il dans le rectangle (x0,y0,w,h) tourné de [deg] autour de son centre ? */
private fun inRotRect(x: Float, y: Float, x0: Float, y0: Float, w: Float, h: Float, deg: Float): Boolean {
    val a = Math.toRadians(-deg.toDouble())
    val dx = x - (x0 + w / 2f); val dy = y - (y0 + h / 2f)
    val u = (dx * cos(a) - dy * sin(a)).toFloat(); val v = (dx * sin(a) + dy * cos(a)).toFloat()
    return abs(u) <= w / 2f && abs(v) <= h / 2f
}

fun textAt(page: Page, x: Float, y: Float, height: TextHeight): TextItem? =
    page.texts.lastOrNull { inRotRect(x, y, it.x, it.y, textW(it), textH(it, height), textRot(it)) }

fun itemAt(page: Page, x: Float, y: Float, slop: Float, height: TextHeight): Long? {
    textAt(page, x, y, height)?.let { return it.id }
    for (s in page.strokes.asReversed()) {
        val b = boxOf(s)
        if (s.points.isEmpty() || x < b.l - slop || x > b.r + slop || y < b.t - slop || y > b.b + slop) continue
        if (distToStroke(s.points, x, y) <= s.widthDp / 2f + slop) return s.id
        if (s.fill != null && isClosed(s.points) && inside(s.points, x, y)) return s.id
    }
    return page.images.lastOrNull { inRotRect(x, y, it.x, it.y, it.w, it.h, it.rotation) }?.id
}

private fun distSeg(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax; val dy = by - ay
    val l2 = dx * dx + dy * dy
    val t = if (l2 < 1e-12f) 0f else (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0f, 1f)
    return hypot(px - (ax + t * dx), py - (ay + t * dy))
}

fun distToStroke(points: List<StrokePoint>, x: Float, y: Float): Float {
    if (points.isEmpty()) return Float.MAX_VALUE
    if (points.size == 1) return hypot(x - points[0].x, y - points[0].y)
    var best = Float.MAX_VALUE
    for (i in 0 until points.size - 1) {
        val a = points[i]; val b = points[i + 1]
        best = min(best, distSeg(x, y, a.x, a.y, b.x, b.y))
    }
    return best
}

/**
 * Intervalle de t ∈ [0,1] où le point A + t(B-A) est à moins de r du segment S. La capsule est convexe : un seul intervalle,
 * union exacte du rectangle central et des deux disques d'extrémité.
 */
private fun capsuleSpan(
    ax: Double, ay: Double, bx: Double, by: Double, s0x: Double, s0y: Double, s1x: Double, s1y: Double, r: Double,
): DoubleArray? {
    var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
    val dx = bx - ax; val dy = by - ay
    fun disc(cx: Double, cy: Double) {
        val a = dx * dx + dy * dy
        val ex = ax - cx; val ey = ay - cy
        val c = ex * ex + ey * ey - r * r
        if (a < 1e-12) { if (c <= 0) { lo = min(lo, 0.0); hi = max(hi, 1.0) }; return }
        val b = 2 * (ex * dx + ey * dy)
        val d = b * b - 4 * a * c
        if (d < 0) return
        val q = sqrt(d)
        lo = min(lo, (-b - q) / (2 * a)); hi = max(hi, (-b + q) / (2 * a))
    }
    disc(s0x, s0y); disc(s1x, s1y)
    val len = hypot(s1x - s0x, s1y - s0y)
    if (len > 1e-9) {
        val ux = (s1x - s0x) / len; val uy = (s1y - s0y) / len
        var t0 = -Double.MAX_VALUE; var t1 = Double.MAX_VALUE; var ok = true
        // contrainte lo <= c0 + t*c1 <= hi, linéaire en t
        fun clip(c0: Double, c1: Double, l: Double, h: Double) {
            if (abs(c1) < 1e-12) { if (c0 < l || c0 > h) ok = false; return }
            val ta = (l - c0) / c1; val tb = (h - c0) / c1
            t0 = max(t0, min(ta, tb)); t1 = min(t1, max(ta, tb))
        }
        clip((ax - s0x) * ux + (ay - s0y) * uy, dx * ux + dy * uy, 0.0, len)
        clip(-(ax - s0x) * uy + (ay - s0y) * ux, -dx * uy + dy * ux, -r, r)
        if (ok && t0 <= t1) { lo = min(lo, t0); hi = max(hi, t1) }
    }
    lo = max(lo, 0.0); hi = min(hi, 1.0)
    return if (lo <= hi) doubleArrayOf(lo, hi) else null
}

private fun lerp(a: StrokePoint, b: StrokePoint, t: Double): StrokePoint {
    val f = t.toFloat()
    return StrokePoint(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.pressure + (b.pressure - a.pressure) * f, a.tilt + (b.tilt - a.tilt) * f)
}

private fun pieceLength(p: List<StrokePoint>): Float {
    var l = 0f
    for (i in 1 until p.size) l += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
    return l
}

/** Gomme partielle : ce qui reste des points une fois retiré tout ce qui est à moins de r du segment. null = intact. */
fun eraseSegment(points: List<StrokePoint>, x0: Float, y0: Float, x1: Float, y1: Float, r: Float): List<List<StrokePoint>>? {
    if (points.isEmpty()) return null
    if (points.size == 1) return if (distSeg(points[0].x, points[0].y, x0, y0, x1, y1) <= r) emptyList() else null
    val out = ArrayList<List<StrokePoint>>()
    var touched = false
    var cur: MutableList<StrokePoint>? = null
    if (distSeg(points[0].x, points[0].y, x0, y0, x1, y1) > r) cur = mutableListOf(points[0]) else touched = true
    for (i in 0 until points.size - 1) {
        val a = points[i]; val b = points[i + 1]
        val sp = capsuleSpan(a.x.toDouble(), a.y.toDouble(), b.x.toDouble(), b.y.toDouble(), x0.toDouble(), y0.toDouble(), x1.toDouble(), y1.toDouble(), r.toDouble())
        if (sp == null) { if (cur == null) cur = mutableListOf(b) else cur.add(b); continue }
        touched = true
        cur?.let { if (sp[0] > 0) it.add(lerp(a, b, sp[0])); out.add(it) }
        cur = if (sp[1] < 1) mutableListOf(lerp(a, b, sp[1]), b) else null
    }
    cur?.let { out.add(it) }
    if (!touched) return null
    return out.filter { it.size >= 2 && pieceLength(it) >= 0.5f }
}
