package fr.plumier.notes.geometry

import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.StrokePoint
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// longueurs en unités page, pour un trait d'épaisseur <= 3
private const val DASH = 12f
private const val DASH_GAP = 6f
private const val AXIS_LONG = 24f
private const val AXIS_SHORT = 4f
private const val AXIS_GAP = 5f
private const val MIN_FIT = 0.75f // un motif d'axe peut rétrécir jusque-là avant de laisser le trait continu
private const val MAX_MOTIFS = 400 // trait très long : le motif grandit au lieu de se multiplier
private const val MAX_DOTS = 2000

/**
 * Tirets à dessiner pour la polyligne [points] selon le style [line]. Un tiret garde les sommets intermédiaires.
 * [dash] allonge ou raccourcit les traits et les vides ; le tiret court d'un axe ne change pas.
 * Les vides sont élargis de [width] : les bouts ronds les mangeraient. Trait trop court : rendu continu.
 */
fun dashes(points: List<StrokePoint>, line: LineStyle, width: Float, dash: Dash = Dash()): List<List<StrokePoint>> {
    if (points.isEmpty()) return emptyList()
    if (line == LineStyle.SOLID || points.size < 2) return listOf(points)
    val cum = FloatArray(points.size)
    for (i in 1 until points.size) cum[i] = cum[i - 1] + hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
    val total = cum[points.size - 1]
    if (line == LineStyle.DOTTED) return dots(points, cum, width, dash.gap)
    val s = max(1f, width / 3f)
    val axis = line == LineStyle.AXIS
    // alternance trait, vide
    val long = AXIS_LONG * s * dash.len
    val space = (if (axis) AXIS_GAP else DASH_GAP) * s * dash.gap + width
    val pattern = if (axis) floatArrayOf(long, space, AXIS_SHORT * s, space) else floatArrayOf(DASH * s * dash.len, space)
    val period = pattern.sum()
    val k = if (axis) {
        if (total < (period + long) * MIN_FIT) return listOf(points)
        val n = ((total - long) / period).roundToInt().coerceIn(1, MAX_MOTIFS)
        total / (n * period + long) // un trait long termine l'axe
    } else {
        if (total < period) return listOf(points)
        max(1f, total / (period * MAX_MOTIFS))
    }

    var i = 0 // segment courant : les tirets avancent, on ne revient jamais en arrière
    fun at(d: Float): StrokePoint {
        val len = cum[i + 1] - cum[i]
        val t = if (len > 0f) ((d - cum[i]) / len).coerceIn(0f, 1f) else 0f
        val a = points[i]; val b = points[i + 1]
        return StrokePoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.pressure + (b.pressure - a.pressure) * t, a.tilt + (b.tilt - a.tilt) * t)
    }

    val out = ArrayList<List<StrokePoint>>()
    var from = 0f
    var j = 0
    while (from < total - 0.01f) {
        val len = pattern[j % pattern.size] * k
        if (j % 2 == 0) {
            val to = if (total - (from + len) < 0.01f) total else min(from + len, total)
            while (i < points.size - 2 && cum[i + 1] <= from) i++
            val piece = arrayListOf(at(from))
            while (i < points.size - 2 && cum[i + 1] < to) { i++; piece.add(points[i]) }
            piece.add(at(to))
            out.add(piece)
        }
        from += len
        j++
    }
    return out
}

/** Pointillés : un point seul (dessiné rond) tous les deux diamètres et un peu plus. Trait trop court : rendu continu. */
private fun dots(points: List<StrokePoint>, cum: FloatArray, width: Float, gap: Float): List<List<StrokePoint>> {
    val total = cum.last()
    val step = width + (width + 3f) * gap
    if (total < 2f * step) return listOf(points)
    val n = (total / step).roundToInt().coerceIn(1, MAX_DOTS)
    var i = 0
    return List(n + 1) { k ->
        val d = total * k / n
        while (i < points.size - 2 && cum[i + 1] < d) i++
        val len = cum[i + 1] - cum[i]
        val t = if (len > 0f) ((d - cum[i]) / len).coerceIn(0f, 1f) else 0f
        val a = points[i]; val b = points[i + 1]
        listOf(StrokePoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.pressure + (b.pressure - a.pressure) * t, a.tilt + (b.tilt - a.tilt) * t))
    }
}
