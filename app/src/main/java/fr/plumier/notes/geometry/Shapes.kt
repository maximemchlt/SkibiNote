package fr.plumier.notes.geometry

import fr.plumier.notes.model.PAGE_H
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.StrokePoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PRESSURE = 0.6f
private const val SNAP_DEG = 4.0
private const val SQUARE_TOL = 0.08f
private const val ELLIPSE_POINTS = 64

private fun pt(x: Float, y: Float) = StrokePoint(x, y, PRESSURE, 0f)

/**
 * Points d'une forme tracée du coin (x0,y0) au coin (x1,y1). Droite et flèche : de (x0,y0) à (x1,y1), calées sur un multiple
 * de 45° à 4° près. Autres formes dans la boîte ; deux côtés à moins de 8 % d'écart donnent un carré ou un cercle.
 * Les formes fermées reviennent à leur premier point. Pression constante, sans inclinaison.
 * Repères : x toujours vers la droite, y (xy) ou z (xyz) vers le haut, quel que soit le sens du tracé ; pas de calage carré.
 * Arc : quart d'ellipse du départ à l'arrivée. FREE n'a pas de points : il se trace à main levée.
 */
fun shapePoints(kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float): List<StrokePoint> {
    if (kind == ShapeKind.FREE) return emptyList()
    if (kind == ShapeKind.LINE || kind == ShapeKind.ARROW) return lineOrArrow(kind == ShapeKind.ARROW, x0, y0, x1, y1)
    if (kind == ShapeKind.ARC) return List(ARC_POINTS) { i ->
        val a = PI / 2 * i / (ARC_POINTS - 1)
        pt(x0 + (x1 - x0) * sin(a).toFloat(), y1 - (y1 - y0) * cos(a).toFloat())
    }
    var w = abs(x1 - x0); var h = abs(y1 - y0)
    if (kind.isAxes) {
        w = max(w, AXES_MIN); h = max(h, AXES_MIN)
        return axes(kind, if (x1 >= x0) x0 else x0 - w, if (y1 >= y0) y0 else y0 - h, w, h)
    }
    if (abs(w - h) < SQUARE_TOL * max(w, h)) {
        val s = (w + h) / 2f; w = s
        h = if (kind == ShapeKind.PENTAGON) s / PENTAGON_RATIO else s // cadre presque carré : pentagone régulier
    }
    val l = if (x1 >= x0) x0 else x0 - w
    val t = if (y1 >= y0) y0 else y0 - h
    val r = l + w; val b = t + h
    val cx = (l + r) / 2f; val cy = (t + b) / 2f
    return when (kind) {
        ShapeKind.RECT -> listOf(pt(l, t), pt(r, t), pt(r, b), pt(l, b), pt(l, t))
        ShapeKind.TRIANGLE -> listOf(pt(cx, t), pt(r, b), pt(l, b), pt(cx, t))
        ShapeKind.DIAMOND -> listOf(pt(cx, t), pt(r, cy), pt(cx, b), pt(l, cy), pt(cx, t))
        ShapeKind.PENTAGON -> pentagon(cx, t, w, h)
        else -> List(ELLIPSE_POINTS) { i ->
            val a = 2.0 * PI * i / (ELLIPSE_POINTS - 1) // le dernier point retombe sur le premier
            pt(cx + w / 2f * cos(a).toFloat(), cy + h / 2f * sin(a).toFloat())
        }
    }
}

private const val ARC_POINTS = 33
private const val PENTAGON_RATIO = 1.0515f // largeur / hauteur d'un pentagone régulier

/** Sommet en haut au milieu ; le cadre (largeur [w], hauteur [h], haut [t]) est entièrement rempli. */
private fun pentagon(cx: Float, t: Float, w: Float, h: Float): List<StrokePoint> {
    val halfW = w / 2f
    val shoulder = t + h * 0.382f
    val foot = t + h
    val footW = halfW * 0.618f
    return listOf(pt(cx, t), pt(cx + halfW, shoulder), pt(cx + footW, foot), pt(cx - footW, foot), pt(cx - halfW, shoulder), pt(cx, t))
}

/** Contour qui revient à son point de départ : seul un tel trait se remplit. */
fun isClosed(points: List<StrokePoint>) =
    points.size >= 4 && hypot(points.last().x - points[0].x, points.last().y - points[0].y) < 0.5f

/** Droite de [from] à ([x], [y]), calée à l'horizontale, à la verticale ou à 45° à moins de 3°. */
fun straightPoints(from: StrokePoint, x: Float, y: Float, pressure: Float): List<StrokePoint> {
    val end = lineOrArrow(false, from.x, from.y, x, y, STRAIGHT_DEG)[1]
    return listOf(from.copy(pressure = pressure), StrokePoint(end.x, end.y, pressure, from.tilt))
}

private const val STRAIGHT_DEG = 3.0
private const val ANCHOR_MIN = 10f // une ellipse n'est pas réduite en dessous de ce diamètre

/**
 * Forme reconnue [base] dont on déplace de (dx, dy) le seul point d'ancrage le plus proche de ([nearX], [nearY]),
 * position du stylet à la reconnaissance. L'ancre reste sur la page. Droite et flèche : toujours leur bout.
 */
fun moveAnchor(base: List<StrokePoint>, nearX: Float, nearY: Float, dx: Float, dy: Float, pageH: Float = PAGE_H): List<StrokePoint> {
    if (base.size < 2) return base
    fun ax(p: StrokePoint) = (p.x + dx).coerceIn(0f, PAGE_W)
    fun ay(p: StrokePoint) = (p.y + dy).coerceIn(0f, pageH)
    fun nearest(n: Int) = (0 until n).minBy { hypot(base[it].x - nearX, base[it].y - nearY) }

    val arrow = base.size == 5 && base[1] == base[3]
    if (base.size == 2 || arrow) {
        val tip = base[1]
        return lineOrArrow(arrow, base[0].x, base[0].y, ax(tip), ay(tip)).mapIndexed { i, p ->
            // le calage d'angle tourne autour du départ : il ne doit pas sortir de la page
            StrokePoint(p.x.coerceIn(0f, PAGE_W), p.y.coerceIn(0f, pageH), base[i].pressure, base[i].tilt)
        }
    }
    val closed = hypot(base.last().x - base[0].x, base.last().y - base[0].y) < 0.5f
    if (closed && base.size > 20) { // ellipse : similitude autour du point opposé
        val n = base.size - 1
        val i = nearest(n)
        val a = base[i]; val o = base[(i + n / 2) % n]
        val vx = a.x - o.x; val vy = a.y - o.y
        val v2 = vx * vx + vy * vy
        if (v2 < 1e-3f) return base
        var wx = ax(a) - o.x; var wy = ay(a) - o.y
        val len = hypot(wx, wy)
        if (len < ANCHOR_MIN) {
            if (len < 1e-3f) { wx = vx; wy = vy }
            val f = ANCHOR_MIN / hypot(wx, wy)
            wx *= f; wy *= f
        }
        val re = (wx * vx + wy * vy) / v2; val im = (vx * wy - vy * wx) / v2
        return base.map { p ->
            val rx = p.x - o.x; val ry = p.y - o.y
            p.copy(x = o.x + re * rx - im * ry, y = o.y + im * rx + re * ry)
        }
    }
    val i = if (closed) nearest(base.size - 1) else base.lastIndex
    val moved = base[i].copy(x = ax(base[i]), y = ay(base[i]))
    return base.mapIndexed { k, p -> if (k == i || (closed && i == 0 && k == base.lastIndex)) moved else p }
}

/**
 * Droite ou flèche reconnue dans [drawn], raccrochée au premier point tracé : la reconnaissance l'avait décalé.
 * La droite finit sous le stylet, la flèche garde sa pointe. Autre forme : inchangée.
 */
fun anchoredToStart(shape: List<StrokePoint>, drawn: List<StrokePoint>): List<StrokePoint> {
    val arrow = shape.size == 5 && shape[1] == shape[3]
    if (shape.size != 2 && !arrow || drawn.size < 2) return shape
    val from = drawn.first(); val to = if (arrow) shape[1] else drawn.last()
    return lineOrArrow(arrow, from.x, from.y, to.x, to.y).map { it.copy(pressure = shape[0].pressure, tilt = shape[0].tilt) }
}

private fun lineOrArrow(arrow: Boolean, x0: Float, y0: Float, x1: Float, y1: Float, tol: Double = SNAP_DEG): List<StrokePoint> {
    var ex = x1; var ey = y1
    val len = hypot(x1 - x0, y1 - y0)
    if (len > 0f) {
        val deg = Math.toDegrees(atan2((y1 - y0).toDouble(), (x1 - x0).toDouble()))
        val snapped = (deg / 45.0).roundToInt() * 45.0
        if (abs(deg - snapped) <= tol) {
            val a = Math.toRadians(snapped)
            ex = x0 + len * cos(a).toFloat(); ey = y0 + len * sin(a).toFloat()
        }
    }
    if (!arrow || len < 1f) return listOf(pt(x0, y0), pt(ex, ey))
    return listOf(pt(x0, y0)) + arrowHead(x0, y0, ex, ey, min(len * 0.3f, ARROW_HEAD))
}

internal const val ARROW_HEAD = 16f // longueur des deux traits de la pointe

/** Pointe au bout (ex, ey) d'un segment venant de (x0, y0) : bout, aile, bout, aile. */
private fun arrowHead(x0: Float, y0: Float, ex: Float, ey: Float, head: Float): List<StrokePoint> {
    val back = atan2((y0 - ey).toDouble(), (x0 - ex).toDouble())
    val wing = 0.5 // demi-ouverture de la pointe, en radians
    fun w(s: Double) = pt(ex + head * cos(back + s).toFloat(), ey + head * sin(back + s).toFloat())
    return listOf(pt(ex, ey), w(wing), pt(ex, ey), w(-wing))
}

// ------------------------------------------------------------------ repères

private const val AXES_MIN = 24f // en dessous, les points se confondent
private const val AXES_HEAD = 12f
private const val XY_ORIGIN = 0.12f
private const val XYZ_ORIGIN = 0.38f

val ShapeKind.isAxes get() = this == ShapeKind.AXES_XY || this == ShapeKind.AXES_XYZ

/**
 * Repère d'un seul trait dans la boîte, qui repasse sur ses pas d'un axe à l'autre. [axisLabels] lit les pointes
 * à des rangs fixes : xy → x en 1, y en 7, origine en 6 ; xyz → y en 1, z en 7, x en 13, origine en 0.
 */
private fun axes(kind: ShapeKind, l: Float, t: Float, w: Float, h: Float): List<StrokePoint> {
    val r = l + w; val b = t + h
    val f = if (kind == ShapeKind.AXES_XY) XY_ORIGIN else XYZ_ORIGIN
    val ox = l + f * w; val oy = b - f * h
    val o = pt(ox, oy)
    // une aile qui sortirait d'une boîte très allongée est ramenée sur son bord
    fun arrow(ex: Float, ey: Float) = arrowHead(ox, oy, ex, ey, min(hypot(ex - ox, ey - oy) * 0.4f, AXES_HEAD))
        .map { pt(it.x.coerceIn(l, r), it.y.coerceIn(t, b)) } + pt(ex, ey)
    return if (kind == ShapeKind.AXES_XY) {
        listOf(pt(l, oy)) + arrow(r, oy) + o + arrow(ox, t) + o + pt(ox, b)
    } else {
        listOf(o) + arrow(r, oy) + o + arrow(ox, t) + o + arrow(l, b) // y, z, puis x vers l'avant
    }
}

/** Lettre d'un axe, centrée en (x, y). */
data class AxisLabel(val text: String, val x: Float, val y: Float)

/** Taille des lettres d'un repère, selon sa plus grande dimension. */
fun axisLabelSize(points: List<StrokePoint>): Float =
    (0.1f * max(points.maxOf { it.x } - points.minOf { it.x }, points.maxOf { it.y } - points.minOf { it.y })).coerceIn(14f, 28f)

/** Lettres des axes d'un repère issu de [shapePoints], chacune à côté de sa pointe et hors des ailes. */
fun axisLabels(kind: ShapeKind, points: List<StrokePoint>): List<AxisLabel> {
    val d = 9f + axisLabelSize(points) / 2f // 9 ≈ écartement maximal d'une aile
    fun at(text: String, i: Int, dx: Float, dy: Float) = AxisLabel(text, points[i].x + dx, points[i].y + dy)
    return when (kind) {
        ShapeKind.AXES_XY -> listOf(at("x", 1, 0f, d), at("y", 7, -d, 0f))
        ShapeKind.AXES_XYZ -> listOf(at("x", 13, d * 0.7f, d * 0.7f), at("y", 1, 0f, d), at("z", 7, -d, 0f))
        else -> emptyList()
    }
}
