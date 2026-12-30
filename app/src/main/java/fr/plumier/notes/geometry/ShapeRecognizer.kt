package fr.plumier.notes.geometry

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
import kotlin.math.sqrt

private class V(val x: Double, val y: Double)

private operator fun V.plus(o: V) = V(x + o.x, y + o.y)
private operator fun V.minus(o: V) = V(x - o.x, y - o.y)
private operator fun V.times(k: Double) = V(x * k, y * k)
private fun dist(a: V, b: V) = hypot(a.x - b.x, a.y - b.y)
private fun cross(a: V, b: V) = a.x * b.y - a.y * b.x
private fun dot(a: V, b: V) = a.x * b.x + a.y * b.y
private fun rot(v: V, a: Double) = V(v.x * cos(a) - v.y * sin(a), v.x * sin(a) + v.y * cos(a))

private const val MIN_SIZE = 25.0 // en dessous : écriture, pas une forme
private const val SNAP_DEG = 5.0
private const val POLY_TOL = 0.03 // erreur quadratique moyenne / diagonale
private const val ELL_TOL = 0.04

/** Version propre d'un dessin approximatif, ou null s'il ne ressemble à aucune forme. */
fun recognizeShape(points: List<StrokePoint>): List<StrokePoint>? {
    if (points.size < 5) return null
    val raw = points.map { V(it.x.toDouble(), it.y.toDouble()) }
    val diag = diagOf(raw)
    if (diag < MIN_SIZE) return null
    val path = smooth(resample(trimTail(raw, diag), 100))
    val shape = arrow(path, diag) ?: line(path) ?: closed(path, diag) ?: return null
    val pr = points.map { it.pressure }.average().toFloat()
    return shape.map { StrokePoint(it.x.toFloat(), it.y.toFloat(), pr, 0f) }
}

private fun diagOf(p: List<V>) =
    hypot(p.maxOf { it.x } - p.minOf { it.x }, p.maxOf { it.y } - p.minOf { it.y })

private fun distSeg(p: V, a: V, b: V): Double {
    val d = b - a
    val l2 = dot(d, d)
    val t = if (l2 < 1e-12) 0.0 else (dot(p - a, d) / l2).coerceIn(0.0, 1.0)
    return dist(p, a + d * t)
}

/** Retire le paquet de points posés à la fin (stylet immobile pour déclencher la reconnaissance). */
private fun trimTail(p: List<V>, diag: Double): List<V> {
    val tol = max(1.5, 0.02 * diag)
    var end = p.size
    while (end > 2 && dist(p[end - 2], p.last()) < tol) end--
    return p.subList(0, end)
}

private fun resample(p: List<V>, n: Int): List<V> {
    val cum = DoubleArray(p.size)
    for (i in 1 until p.size) cum[i] = cum[i - 1] + dist(p[i - 1], p[i])
    val total = cum.last()
    if (total < 1e-9) return List(n) { p[0] }
    var j = 0
    return List(n) { k ->
        val s = total * k / (n - 1)
        while (j < p.size - 2 && cum[j + 1] < s) j++
        val seg = cum[j + 1] - cum[j]
        val t = if (seg < 1e-12) 0.0 else ((s - cum[j]) / seg).coerceIn(0.0, 1.0)
        p[j] + (p[j + 1] - p[j]) * t
    }
}

private fun smooth(p: List<V>) = p.mapIndexed { i, v ->
    if (i == 0 || i == p.lastIndex) v else (p[i - 1] + v * 2.0 + p[i + 1]) * 0.25
}

private fun pathLen(p: List<V>): Double {
    var l = 0.0
    for (i in 1 until p.size) l += dist(p[i - 1], p[i])
    return l
}

/** Longueur sur un échantillon grossier : le bruit y gonfle peu la longueur. */
private fun coarseLen(p: List<V>) = pathLen(p.filterIndexed { i, _ -> i % 4 == 0 })

/** Douglas-Peucker : indices conservés. */
private fun rdp(p: List<V>, eps: Double): List<Int> {
    val keep = BooleanArray(p.size)
    keep[0] = true; keep[p.lastIndex] = true
    fun rec(a: Int, b: Int) {
        var m = -1; var md = eps
        for (i in a + 1 until b) { val d = distSeg(p[i], p[a], p[b]); if (d > md) { md = d; m = i } }
        if (m >= 0) { keep[m] = true; rec(a, m); rec(m, b) }
    }
    rec(0, p.lastIndex)
    return p.indices.filter { keep[it] }
}

/** Angle de déviation en degrés au sommet b. */
private fun turn(a: V, b: V, c: V): Double {
    val e1 = b - a; val e2 = c - b
    return Math.toDegrees(atan2(abs(cross(e1, e2)), dot(e1, e2)))
}

/** Droite des moindres carrés orthogonaux : centroïde et direction unitaire. */
private fun tls(p: List<V>): Pair<V, V> {
    val mx = p.sumOf { it.x } / p.size; val my = p.sumOf { it.y } / p.size
    var sxx = 0.0; var syy = 0.0; var sxy = 0.0
    for (v in p) { val dx = v.x - mx; val dy = v.y - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy }
    val th = 0.5 * atan2(2 * sxy, sxx - syy)
    return V(mx, my) to V(cos(th), sin(th))
}

/** Rend le segment exactement horizontal ou vertical s'il l'est à 5° près (rotation autour du milieu). */
private fun snapSeg(a: V, b: V): Pair<V, V> {
    val ang = Math.toDegrees(atan2(b.y - a.y, b.x - a.x))
    val k = (ang / 90).roundToInt()
    if (abs(ang - k * 90.0) > SNAP_DEG) return a to b
    val h = dist(a, b) / 2
    val m = (a + b) * 0.5
    val d = V(listOf(1.0, 0.0, -1.0, 0.0)[((k % 4) + 4) % 4], listOf(0.0, 1.0, 0.0, -1.0)[((k % 4) + 4) % 4]) * h
    return (m - d) to (m + d)
}

/** Flèche d'un seul trait : hampe, puis barbe aller-retour jusqu'à la pointe, éventuellement la seconde barbe. */
private fun arrow(p: List<V>, diag: Double): List<V>? {
    val v = rdp(p, max(0.04 * diag, 2.0)).map { p[it] }.toMutableList()
    // on retire d'abord les sommets qui comptent le moins (bruit sur la hampe, pointe arrondie)
    fun drop() { v.removeAt((1 until v.size - 1).minBy { distSeg(v[it], v[it - 1], v[it + 1]) }) }
    while (v.size > 5) drop()
    return arrowOf(v) ?: if (v.size == 5) { drop(); arrowOf(v) } else null
}

private fun arrowOf(v: List<V>): List<V>? {
    if (v.size !in 4..5) return null
    val a = v[0]; val t1 = v[1]; val b1 = v[2]; val t2 = v[3]; val b2 = v.getOrNull(4)
    val s = dist(a, t1)
    if (s < MIN_SIZE) return null
    val u = (a - t1) * (1 / s) // de la pointe vers la queue
    fun barb(from: V, to: V): Double {
        val l = dist(from, to)
        val ang = Math.toDegrees(atan2(abs(cross(u, to - from)), dot(u, to - from)))
        return if (l >= 0.15 * s && l <= 0.65 * s && ang in 12.0..65.0) l else -1.0
    }
    val l1 = barb(t1, b1)
    if (l1 < 0 || dist(t1, t2) > 0.4 * l1) return null
    var len = l1
    if (b2 != null) {
        val l2 = barb(t2, b2)
        if (l2 < 0 || cross(u, b1 - t1) * cross(u, b2 - t2) >= 0) return null // barbes de part et d'autre
        len = (l1 + l2) / 2
    }
    val (qa, qt) = snapSeg(a, (t1 + t2) * 0.5)
    val d = (qa - qt) * (1 / dist(qa, qt))
    val bl = len.coerceIn(0.12 * s, 0.3 * s).coerceAtMost(ARROW_HEAD.toDouble())
    val ang = Math.toRadians(30.0)
    return listOf(qa, qt, qt + rot(d, ang) * bl, qt, qt + rot(d, -ang) * bl)
}

private fun line(p: List<V>): List<V>? {
    val (c, d) = tls(p)
    val n = V(-d.y, d.x)
    val us = p.map { dot(it - c, d) }
    val vs = p.map { dot(it - c, n) }
    val lo = us.min(); val hi = us.max(); val len = hi - lo
    if (len < MIN_SIZE || vs.max() - vs.min() > 0.07 * len + 1.5) return null
    // départ et arrivée aux deux bouts, sinon le trait revient sur lui-même
    val fwd = us.first() < us.last()
    val tol = 0.15 * len
    if (abs(us.first() - (if (fwd) lo else hi)) > tol || abs(us.last() - (if (fwd) hi else lo)) > tol) return null
    val (a, b) = if (fwd) (c + d * lo) to (c + d * hi) else (c + d * hi) to (c + d * lo)
    return snapSeg(a, b).toList()
}

private class Ell(val c: V, val a: Double, val b: Double, val th: Double, val err: Double)

/** Axes par l'orientation principale et les étendues ; erreur = distance radiale moyenne à l'ellipse / diagonale. */
private fun fitEllipse(c: List<V>, dq: Double): Ell? {
    val mx = c.sumOf { it.x } / c.size; val my = c.sumOf { it.y } / c.size
    var sxx = 0.0; var syy = 0.0; var sxy = 0.0
    for (v in c) { val dx = v.x - mx; val dy = v.y - my; sxx += dx * dx; syy += dy * dy; sxy += dx * dy }
    val th = 0.5 * atan2(2 * sxy, sxx - syy)
    val co = cos(th); val si = sin(th)
    val us = c.map { (it.x - mx) * co + (it.y - my) * si }
    val vs = c.map { -(it.x - mx) * si + (it.y - my) * co }
    val uc = (us.max() + us.min()) / 2; val vc = (vs.max() + vs.min()) / 2
    val a = (us.max() - us.min()) / 2; val b = (vs.max() - vs.min()) / 2
    if (a < 1e-6 || b < 1e-6) return null
    var s = 0.0
    for (i in c.indices) {
        val du = us[i] - uc; val dv = vs[i] - vc
        val rho = hypot(du / a, dv / b)
        val rad = hypot(du, dv)
        val e = if (rho < 1e-6) min(a, b) else rad * abs(1 - 1 / rho)
        s += e * e
    }
    return Ell(rot(V(uc, vc), th) + V(mx, my), a, b, th, sqrt(s / c.size) / dq)
}

private class Poly(val v: List<V>, val err: Double)

private fun polyErr(c: List<V>, w: List<V>): Double {
    var s = 0.0
    for (p in c) { var d = Double.MAX_VALUE; for (i in w.indices) d = min(d, distSeg(p, w[i], w[(i + 1) % w.size])); s += d * d }
    return sqrt(s / c.size)
}

/** Erreur quadratique moyenne des points à la corde de leur tronçon, pour des sommets d'indices [idx] triés. */
private fun spanErr(c: List<V>, idx: List<Int>): Double {
    val m = c.size
    var s = 0.0
    for (k in idx.indices) {
        val a = idx[k]; val b = idx[(k + 1) % idx.size]
        var i = a
        while (true) { val d = distSeg(c[i], c[a], c[b]); s += d * d; if (i == b) break; i = (i + 1) % m }
    }
    return sqrt(s / m)
}

/** Redresse les côtés (droites ajustées hors des coins arrondis), recoupe-les ; null si le polygone n'est pas convexe et net. */
private fun refine(c: List<V>, idx: List<Int>, dq: Double): List<V>? {
    val k = idx.size; val m = c.size
    val lines = (0 until k).map { s ->
        val a = idx[s]; val b = idx[(s + 1) % k]
        val span = ArrayList<V>()
        var i = a
        while (true) { span.add(c[i]); if (i == b) break; i = (i + 1) % m }
        val t = span.size / 5
        tls(if (span.size - 2 * t >= 3) span.subList(t, span.size - t) else span)
    }
    val w = (0 until k).map { s ->
        val (p1, d1) = lines[(s + k - 1) % k]; val (p2, d2) = lines[s]
        val x = cross(d1, d2)
        val orig = c[idx[s]]
        if (abs(x) < 0.2) orig else {
            val q = p1 + d1 * (cross(p2 - p1, d2) / x)
            if (dist(q, orig) > 0.25 * dq) orig else q
        }
    }
    var sum = 0.0; var sg = 0.0
    var per = 0.0
    for (s in 0 until k) {
        val a = w[s]; val b = w[(s + 1) % k]; val d = w[(s + 2) % k]
        val cr = cross(b - a, d - b)
        val ang = turn(a, b, d)
        if (sg == 0.0) sg = cr else if (cr * sg <= 0) return null
        if (ang < 30 || ang > 150) return null
        sum += ang; per += dist(a, b)
    }
    if (abs(sum - 360) > 25) return null
    for (s in 0 until k) if (dist(w[s], w[(s + 1) % k]) < 0.35 * per / k) return null
    return w
}

/** Coins du contour fermé, du plus net au moins net : maxima locaux de l'angle de déviation, avec un empan de c.size/20. */
private fun corners(c: List<V>): List<Int> {
    val m = c.size; val w = m / 20
    val s = DoubleArray(m) { turn(c[(it - w + m) % m], c[it], c[(it + w) % m]) }
    val picked = ArrayList<Int>()
    for (i in c.indices.sortedByDescending { s[it] }) {
        if (s[i] < 30 || picked.size == 6) break
        if (picked.none { min(abs(it - i), m - abs(it - i)) < w }) picked.add(i)
    }
    return picked
}

/** Plus petit polygone (3 à 6 coins) qui colle au contour. */
private fun fitPolygon(c: List<V>, dq: Double): Poly? {
    val cs = corners(c)
    for (k in 3..cs.size) {
        val idx = cs.take(k).sorted()
        if (spanErr(c, idx) / dq > POLY_TOL) continue
        val w = refine(c, idx, dq) ?: continue
        val e = polyErr(c, w) / dq
        if (e <= POLY_TOL * 1.2) return Poly(w, e)
    }
    return null
}

/** Quatre coins quasi à angle droit : rectangle exact (éventuellement aligné sur les axes, ou carré). */
private fun rectangle(w: List<V>): List<V>? {
    var sr = 0.0; var si = 0.0
    val ang = DoubleArray(4)
    for (s in 0 until 4) {
        val e = w[(s + 1) % 4] - w[s]
        ang[s] = atan2(e.y, e.x)
        sr += hypot(e.x, e.y) * cos(4 * ang[s]); si += hypot(e.x, e.y) * sin(4 * ang[s])
    }
    val th = atan2(si, sr) / 4
    for (s in 0 until 4) {
        var d = (ang[s] - th) % (PI / 2)
        if (d > PI / 4) d -= PI / 2
        if (d < -PI / 4) d += PI / 2
        if (abs(d) > Math.toRadians(12.0)) return null
    }
    val t = if (abs(Math.toDegrees(th)) <= SNAP_DEG) 0.0 else th
    val uv = w.map { V(it.x * cos(t) + it.y * sin(t), -it.x * sin(t) + it.y * cos(t)) }
    val us = uv.map { it.x }.sorted(); val vs = uv.map { it.y }.sorted()
    var rw = (us[2] + us[3] - us[0] - us[1]) / 2
    var rh = (vs[2] + vs[3] - vs[0] - vs[1]) / 2
    val cu = (us[0] + us[1] + us[2] + us[3]) / 4; val cv = (vs[0] + vs[1] + vs[2] + vs[3]) / 4
    if (abs(rw - rh) <= 0.12 * max(rw, rh)) { rw = (rw + rh) / 2; rh = rw }
    val q = listOf(V(-1.0, -1.0), V(1.0, -1.0), V(1.0, 1.0), V(-1.0, 1.0)).map { rot(V(cu + it.x * rw / 2, cv + it.y * rh / 2), t) }
    return q + q[0]
}

private fun ellipsePoints(e: Ell): List<V> {
    var a = e.a; var b = e.b; var th = e.th
    if (abs(a - b) <= 0.15 * max(a, b)) { a = (a + b) / 2; b = a } else {
        val k = (th / (PI / 2)).roundToInt()
        if (abs(th - k * PI / 2) <= Math.toRadians(SNAP_DEG)) th = k * PI / 2
    }
    val pts = List(64) { i -> val t = 2 * PI * i / 64; rot(V(a * cos(t), b * sin(t)), th) + e.c }
    return pts + pts[0]
}

/**
 * Tracé qui s'arrête avant de se refermer : si les tangentes des deux bouts se coupent juste devant eux,
 * ce point est le coin manquant (sinon la corde de fermeture couperait le coin).
 */
private fun withMissingCorner(loop: List<V>, diag: Double): List<V> {
    val k = max(3, loop.size / 6)
    val (p1, d0) = tls(loop.subList(0, k)); val (p2, d1) = tls(loop.subList(loop.size - k, loop.size))
    val s0 = loop[0]; val e = loop.last()
    val a = if (dot(d0, s0 - loop[k]) > 0) d0 else d0 * -1.0 // vers l'arrière du départ
    val b = if (dot(d1, e - loop[loop.size - 1 - k]) > 0) d1 else d1 * -1.0 // vers l'avant de l'arrivée
    val sn = cross(a, b)
    if (abs(sn) < 0.5) return loop
    val x = p1 + a * (cross(p2 - p1, b) / sn)
    val ok = dist(x, e) < 0.3 * diag && dist(x, s0) < 0.3 * diag && dot(x - e, b) > 0 && dot(x - s0, a) > 0
    return if (ok) loop + x else loop
}

private fun closed(p: List<V>, diag: Double): List<V>? {
    val n = p.size; val q = n / 4
    // meilleure paire début/fin : couvre l'écart de fermeture comme le dépassement (le tour est alors rogné)
    var bi = 0; var bj = n - 1; var bd = Double.MAX_VALUE
    for (i in 0..q) for (j in n - 1 - q until n) { val d = dist(p[i], p[j]); if (d < bd) { bd = d; bi = i; bj = j } }
    if (bd > 0.2 * diag || bi + (n - 1 - bj) > 0.15 * n) return null // trop de dépassement : pas un tour fermé
    val loop = p.subList(bi, bj + 1)
    val c = resample(loop + loop[0], 121).dropLast(1)
    val dq = diagOf(c)
    val loopLen = coarseLen(loop)
    fun lenOk(per: Double) = loopLen / per in 0.75..1.3 // écarte les spirales et les doubles tours

    val e = fitEllipse(c, dq)?.takeIf {
        it.err <= ELL_TOL && min(it.a, it.b) >= 0.2 * max(it.a, it.b) &&
            lenOk(PI * (3 * (it.a + it.b) - sqrt((3 * it.a + it.b) * (it.a + 3 * it.b))))
    }
    val cp = if (bd > 0.04 * diag) resample(withMissingCorner(loop, diag).let { it + it[0] }, 121).dropLast(1) else c
    val pg = fitPolygon(cp, diagOf(cp))?.takeIf { lenOk(pathLen(it.v + it.v[0])) }
    if (pg != null && (e == null || pg.err < (if (pg.v.size <= 4) 0.6 else 0.5) * e.err)) {
        return (if (pg.v.size == 4) rectangle(pg.v) else null) ?: (pg.v + pg.v[0])
    }
    return e?.let { ellipsePoints(it) }
}
