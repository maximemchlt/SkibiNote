package fr.plumier.notes.geometry

import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.StrokePoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Instrument { RULER, SQUARE, PROTRACTOR }

// dimensions réelles, en cm
const val RULER_W = 16f
const val RULER_H = 3f
const val SQUARE_LEG = 11f
const val PROTRACTOR_R = 6f

/** Longueur d'un centimètre en unités page, pour une page large de [wPt] points PDF. */
fun cmUnits(wPt: Float) = PAGE_W / (wPt / 72f * 2.54f)

/** Angle aimanté tous les 15°, à 2° près. */
fun magnetAngle(deg: Float): Float {
    val k = (deg / 15f).roundToInt() * 15f
    return if (abs(deg - k) <= 2f) k else deg
}

/** Bord traçable, en cm dans le repère de l'instrument. */
sealed interface Edge {
    data class Segment(val ax: Float, val ay: Float, val bx: Float, val by: Float) : Edge
    /** Demi-cercle supérieur (y <= 0) centré à l'origine. */
    data class Arc(val r: Float) : Edge
}

data class EdgeHit(val edge: Edge, val dist: Float)

/**
 * Pose en unités « monde » de la caméra. Repère local en cm, y vers le bas ; l'origine est le centre de la latte,
 * le centre de gravité de l'équerre et le repère central du rapporteur. [cm] = unités page par centimètre.
 */
data class InstrumentPose(val kind: Instrument, val cx: Float, val cy: Float, val angleDeg: Float, val cm: Float) {
    private val c get() = cos(angleDeg * PI / 180).toFloat()
    private val s get() = sin(angleDeg * PI / 180).toFloat()

    fun toWorld(lx: Float, ly: Float): Pair<Float, Float> = cx + (lx * c - ly * s) * cm to cy + (lx * s + ly * c) * cm

    fun toLocal(x: Float, y: Float): Pair<Float, Float> {
        val dx = (x - cx) / cm; val dy = (y - cy) / cm
        return dx * c + dy * s to -dx * s + dy * c
    }

    fun contains(x: Float, y: Float): Boolean {
        val (lx, ly) = toLocal(x, y)
        return when (kind) {
            Instrument.RULER -> abs(lx) <= RULER_W / 2 && abs(ly) <= RULER_H / 2
            Instrument.SQUARE -> {
                val a = SQUARE_LEG / 3
                lx >= -a && ly <= a && ly >= lx - a
            }
            Instrument.PROTRACTOR -> ly <= 0f && hypot(lx, ly) <= PROTRACTOR_R
        }
    }

    fun edges(): List<Edge> = when (kind) {
        Instrument.RULER -> {
            val w = RULER_W / 2; val h = RULER_H / 2
            listOf(Edge.Segment(-w, -h, w, -h), Edge.Segment(w, -h, w, h), Edge.Segment(w, h, -w, h), Edge.Segment(-w, h, -w, -h))
        }
        Instrument.SQUARE -> {
            val a = SQUARE_LEG / 3; val b = 2 * a
            listOf(Edge.Segment(-a, a, b, a), Edge.Segment(b, a, -a, -b), Edge.Segment(-a, -b, -a, a))
        }
        Instrument.PROTRACTOR -> listOf(Edge.Segment(-PROTRACTOR_R, 0f, PROTRACTOR_R, 0f), Edge.Arc(PROTRACTOR_R))
    }

    /** Bord le plus proche du point monde ([x], [y]) ; distance en unités page. */
    fun nearestEdge(x: Float, y: Float): EdgeHit {
        val (lx, ly) = toLocal(x, y)
        return edges().map { e ->
            val d = when (e) {
                is Edge.Segment -> param(e, lx, ly).coerceIn(0f, 1f).let { t ->
                    hypot(lx - e.ax - t * (e.bx - e.ax), ly - e.ay - t * (e.by - e.ay))
                }
                is Edge.Arc -> if (ly <= 0f) abs(hypot(lx, ly) - e.r) else hypot(abs(lx) - e.r, ly)
            }
            EdgeHit(e, d * cm)
        }.minBy { it.dist }
    }

    private fun param(e: Edge.Segment, lx: Float, ly: Float): Float {
        val vx = e.bx - e.ax; val vy = e.by - e.ay
        return ((lx - e.ax) * vx + (ly - e.ay) * vy) / (vx * vx + vy * vy)
    }

    /**
     * Trait le long de [edge], du point monde (x0, y0) à (x1, y1), tous deux projetés dessus, sans sortir de [page].
     * Résultat en monde : un seul point si les deux se confondent.
     */
    fun trace(edge: Edge, x0: Float, y0: Float, x1: Float, y1: Float, page: Box, pressure: Float, tilt: Float): List<StrokePoint> {
        val (ax, ay) = toLocal(x0, y0); val (bx, by) = toLocal(x1, y1)
        fun pt(p: Pair<Float, Float>) = StrokePoint(p.first.coerceIn(page.l, page.r), p.second.coerceIn(page.t, page.b), pressure, tilt)
        val out = when (edge) {
            is Edge.Segment -> {
                // portion du bord qui est sur la page : borner les coordonnées une à une ferait dévier la droite
                val a = toWorld(edge.ax, edge.ay); val b = toWorld(edge.bx, edge.by)
                var lo = 0f; var hi = 1f
                fun clip(from: Float, d: Float, from0: Float, to0: Float) {
                    if (abs(d) < 1e-6f) return
                    val u = (from0 - from) / d; val v = (to0 - from) / d
                    lo = max(lo, min(u, v)); hi = min(hi, max(u, v))
                }
                clip(a.first, b.first - a.first, page.l, page.r)
                clip(a.second, b.second - a.second, page.t, page.b)
                if (lo > hi) { lo = 0f; hi = 1f }
                fun on(t: Float) = pt(a.first + t * (b.first - a.first) to a.second + t * (b.second - a.second))
                listOf(on(param(edge, ax, ay).coerceIn(lo, hi)), on(param(edge, bx, by).coerceIn(lo, hi)))
            }
            is Edge.Arc -> {
                fun theta(lx: Float, ly: Float) = if (ly <= 0f) atan2(-ly, lx) else if (lx > 0f) 0f else PI.toFloat()
                val from = theta(ax, ay); val to = theta(bx, by)
                val n = max(1, ceil(abs(to - from) / (PI.toFloat() / 120f)).toInt())
                val all = (0..n).map { i ->
                    val t = from + (to - from) * i / n
                    toWorld(edge.r * cos(t), -edge.r * sin(t))
                }
                // hors page : on s'arrête au bord plutôt que de l'écraser dessus
                val inside = all.takeWhile { it.first in page.l..page.r && it.second in page.t..page.b }
                inside.ifEmpty { all.take(1) }.map(::pt)
            }
        }
        val first = out.first(); val last = out.last()
        return if (out.size <= 2 && hypot(last.x - first.x, last.y - first.y) < 0.3f) listOf(first) else out
    }
}
