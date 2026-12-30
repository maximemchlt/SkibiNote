package fr.plumier.notes.geometry

import fr.plumier.notes.model.Items
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val STRAIGHT_TOL = 1.5f
private const val MIN_LINE = 10f // en dessous, les deux poignées se confondent : point ou virgule

/** Flèche d'un seul trait : départ, pointe, aile, pointe, aile. */
private fun isArrow(p: List<StrokePoint>) = p.size == 5 && p[1].x == p[3].x && p[1].y == p[3].y

/** Les deux bouts d'une droite ou d'une flèche (départ, arrivée ou pointe). */
fun lineTips(s: Stroke): Pair<StrokePoint, StrokePoint> =
    s.points.first() to if (isArrow(s.points)) s.points[1] else s.points.last()

/** Le trait est-il une droite ou une flèche, qui se règle par ses deux bouts ? */
fun isStraightLine(s: Stroke): Boolean {
    if (s.points.size < 2) return false
    val (a, b) = lineTips(s)
    val len = hypot(b.x - a.x, b.y - a.y)
    if (len < MIN_LINE) return false
    if (isArrow(s.points)) return true
    val ux = (b.x - a.x) / len; val uy = (b.y - a.y) / len
    return s.points.all { p ->
        val t = ((p.x - a.x) * ux + (p.y - a.y) * uy).coerceIn(0f, len)
        hypot(p.x - a.x - t * ux, p.y - a.y - t * uy) <= STRAIGHT_TOL
    }
}

/**
 * Le bout [end] (0 = départ, 1 = arrivée) de la droite [s] amené vers ([x], [y]), calé à 3° sur 0/45/90°.
 * L'autre bout ne bouge pas, la pointe d'une flèche garde sa taille. Trop court : [s] inchangé.
 */
fun moveLineEnd(s: Stroke, end: Int, x: Float, y: Float): Stroke {
    val (a, b) = lineTips(s)
    val fixed = if (end == 0) b else a
    val to = straightPoints(fixed, x, y, fixed.pressure)[1]
    val na = if (end == 0) to else a
    val nb = if (end == 0) b else to
    val len = hypot(b.x - a.x, b.y - a.y)
    val nl = hypot(nb.x - na.x, nb.y - na.y)
    if (len <= 0f || nl < MIN_LINE) return s
    fun StrokePoint.at(px: Float, py: Float) = copy(x = px, y = py)
    if (isArrow(s.points)) {
        val turn = atan2(nb.y - na.y, nb.x - na.x) - atan2(b.y - a.y, b.x - a.x)
        val c = cos(turn); val d = sin(turn)
        fun wing(p: StrokePoint) = p.at(nb.x + c * (p.x - b.x) - d * (p.y - b.y), nb.y + d * (p.x - b.x) + c * (p.y - b.y))
        val start = s.points[0].at(na.x, na.y)
        val tip = s.points[1].at(nb.x, nb.y)
        return s.copy(points = listOf(start, tip, wing(s.points[2]), tip, wing(s.points[4])))
    }
    val ux = (b.x - a.x) / len; val uy = (b.y - a.y) / len
    val vx = (nb.x - na.x) / nl; val vy = (nb.y - na.y) / nl
    // le long de la droite : à l'échelle ; en travers (tremblement) : inchangé
    return s.copy(points = s.points.map { p ->
        val t = ((p.x - a.x) * ux + (p.y - a.y) * uy) / len
        val off = (p.y - a.y) * ux - (p.x - a.x) * uy
        p.at(na.x + t * nl * vx - off * vy, na.y + t * nl * vy + off * vx)
    })
}

/** Triangle posé ou reconnu, qui se règle par ses trois sommets : quatre points, le dernier refermant sur le premier. */
fun isTriangle(s: Stroke): Boolean {
    val p = s.points
    return s.shape && p.size == 4 && hypot(p[3].x - p[0].x, p[3].y - p[0].y) < 0.5f
}

/** Le sommet [corner] (0, 1 ou 2) du triangle [s] amené en ([x], [y]) ; les deux autres ne bougent pas. */
fun moveCorner(s: Stroke, corner: Int, x: Float, y: Float): Stroke = s.copy(
    points = s.points.mapIndexed { i, p -> if (i % 3 == corner) p.copy(x = x, y = y) else p },
)

/** Les textes ne s'étirent pas, ni une photo tournée (elle deviendrait un parallélogramme). */
fun canStretch(items: Items) = items.texts.all { it.comment } && items.images.all { it.rotation == 0f }

/** Cadre sans l'épaisseur des traits : c'est lui que l'étirement met à l'échelle, les épaisseurs ne changeant pas. */
fun coreBox(items: Items, height: TextHeight): Box? = boxOf(items.copy(strokes = items.strokes.map { it.copy(widthDp = 0f) }), height)

/**
 * Transformation d'une poignée tirée de ([dragX], [dragY]). [hx], [hy] : -1, 0 ou 1, la place de la poignée.
 * Coin : proportions gardées, coin opposé fixe. Côté : un seul sens, côté opposé fixe.
 * [box] est le cadre affiché, [core] le même sans les épaisseurs.
 */
fun handleXf(box: Box, core: Box, hx: Int, hy: Int, dragX: Float, dragY: Float, minSize: Float, maxSize: Float): Xf {
    fun factor(f: Float, size: Float) = f.coerceIn(min(1f, minSize / size), max(1f, maxSize / size))
    if (hx != 0 && hy != 0) {
        val vx = hx * core.w; val vy = hy * core.h
        val d2 = vx * vx + vy * vy
        val f = if (d2 > 1f) factor(1f + (dragX * vx + dragY * vy) / d2, max(core.w, core.h)) else 1f
        val ax = core.cx - vx / 2f; val ay = core.cy - vy / 2f
        return Xf(box.cx, box.cy, scale = f, dx = (1f - f) * (ax - box.cx), dy = (1f - f) * (ay - box.cy))
    }
    val sx = if (hx != 0 && core.w >= 1f) factor(1f + dragX * hx / core.w, core.w) else 1f
    val sy = if (hy != 0 && core.h >= 1f) factor(1f + dragY * hy / core.h, core.h) else 1f
    val ax = if (hx > 0) core.l else core.r
    val ay = if (hy > 0) core.t else core.b
    return Xf(box.cx, box.cy, dx = (1f - sx) * (ax - box.cx), dy = (1f - sy) * (ay - box.cy), sx = sx, sy = sy)
}

/** La page reste large de PAGE_W : un point tiré n'en sort pas. */
fun onPage(x: Float, y: Float, pageH: Float) = x.coerceIn(0f, PAGE_W) to y.coerceIn(0f, pageH)
