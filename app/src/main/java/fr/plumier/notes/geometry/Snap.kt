package fr.plumier.notes.geometry

import kotlin.math.abs

/** Lignes d'accroche en unités page : [xs] verticales, [ys] horizontales. Préparées une fois au début du geste. */
class SnapTargets(val xs: FloatArray, val ys: FloatArray)

/** Déplacement corrigé ; [x] et [y] donnent la ligne guide de chaque axe, null si l'axe est libre. */
data class Snapped(val dx: Float, val dy: Float, val x: Float?, val y: Float?)

/** Bords et centres des objets [others] et de la page. */
fun snapTargets(others: List<Box>, pageW: Float, pageH: Float): SnapTargets {
    val all = others + Box(0f, 0f, pageW, pageH)
    return SnapTargets(
        FloatArray(all.size * 3) { i -> all[i / 3].let { b -> when (i % 3) { 0 -> b.l; 1 -> b.cx; else -> b.r } } },
        FloatArray(all.size * 3) { i -> all[i / 3].let { b -> when (i % 3) { 0 -> b.t; 1 -> b.cy; else -> b.b } } },
    )
}

/** Le cadre [box], déplacé de ([dx], [dy]), s'accroche par un bord ou son centre à la ligne la plus proche à moins de [tol]. */
fun snap(box: Box, dx: Float, dy: Float, targets: SnapTargets, tol: Float): Snapped {
    var bx = tol; var by = tol
    var ax = 0f; var ay = 0f
    var gx: Float? = null; var gy: Float? = null
    for (t in targets.xs) for (edge in 0..2) {
        val d = t - dx - when (edge) { 0 -> box.l; 1 -> box.cx; else -> box.r }
        if (abs(d) <= bx) { bx = abs(d); ax = d; gx = t }
    }
    for (t in targets.ys) for (edge in 0..2) {
        val d = t - dy - when (edge) { 0 -> box.t; 1 -> box.cy; else -> box.b }
        if (abs(d) <= by) { by = abs(d); ay = d; gy = t }
    }
    return Snapped(dx + ax, dy + ay, gx, gy)
}
