package fr.plumier.notes.geometry

import fr.plumier.notes.model.StrokePoint
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private typealias XY = Pair<Double, Double>

class ShapeRecognizerTest {
    private val sizes = listOf(40.0, 120.0, 300.0)
    private val seeds = 1L..4L

    // ---- génération d'un tracé "à main levée"

    private fun len(p: List<XY>) = (1 until p.size).sumOf { hypot(p[it].first - p[it - 1].first, p[it].second - p[it - 1].second) }

    private fun place(pts: List<XY>, cx: Double, cy: Double, deg: Double): List<XY> {
        val a = Math.toRadians(deg)
        return pts.map { (x, y) -> (cx + x * cos(a) - y * sin(a)) to (cy + x * sin(a) + y * cos(a)) }
    }

    private fun cutTo(p: List<XY>, total: Double): List<XY> {
        val out = arrayListOf(p[0]); var rem = total
        for (i in 1 until p.size) {
            val d = hypot(p[i].first - p[i - 1].first, p[i].second - p[i - 1].second)
            if (d >= rem) {
                val t = rem / d
                out.add((p[i - 1].first + (p[i].first - p[i - 1].first) * t) to (p[i - 1].second + (p[i].second - p[i - 1].second) * t))
                return out
            }
            rem -= d; out.add(p[i])
        }
        return out
    }

    /** Polygone dont les coins sont coupés (arrondis), départ près du coin 0 ; tail < 0 : ne se ferme pas, tail > 0 : dépasse. */
    private fun polygon(c: List<XY>, tail: Double = 0.0, round: Double = 0.06): List<XY> {
        val n = c.size
        fun mix(a: XY, b: XY, f: Double) = (a.first + (b.first - a.first) * f) to (a.second + (b.second - a.second) * f)
        val cyc = ArrayList<XY>()
        for (k in 0..n + 1) {
            val i = k % n
            cyc.add(mix(c[i], c[(i + n - 1) % n], round)); cyc.add(mix(c[i], c[(i + 1) % n], round))
        }
        val run = cyc.drop(1) // commence juste après le coin 0
        val one = len(run.take(2 * n + 1))
        return cutTo(run, one * (1 + tail))
    }

    private fun ellipse(rx: Double, ry: Double, turns: Double = 1.0): List<XY> =
        List(241) { val a = 2 * PI * turns * it / 240; (rx * cos(a)) to (ry * sin(a)) }

    /** Trace du doigt : pas irréguliers, bruit, puis le paquet de points de la pause finale. */
    private fun hand(path: List<XY>, size: Double, seed: Long, noise: Double = 0.008): List<StrokePoint> {
        val r = Random(seed)
        val total = len(path)
        fun at(s: Double) = cutTo(path, s).last()
        fun sp(p: XY, jit: Double) = StrokePoint(
            (p.first + r.nextGaussian() * jit).toFloat(), (p.second + r.nextGaussian() * jit).toFloat(), 0.3f + 0.5f * r.nextFloat(), 0.2f,
        )
        val out = ArrayList<StrokePoint>()
        var s = 0.0
        while (s < total) { out.add(sp(at(s), noise * size)); s += size * (0.004 + 0.03 * r.nextDouble()) }
        val end = at(total)
        repeat(8) { out.add(sp(end, max(0.3, 0.004 * size))) }
        return out
    }

    /** Distances au centre d'un contour fermé (dernier point = premier, compté une fois). */
    private fun radii(o: List<StrokePoint>): List<Double> {
        val p = o.dropLast(1)
        val cx = p.map { it.x.toDouble() }.average(); val cy = p.map { it.y.toDouble() }.average()
        return p.map { hypot(it.x - cx, it.y - cy) }
    }
    private fun side(o: List<StrokePoint>, i: Int) = hypot((o[i + 1].x - o[i].x).toDouble(), (o[i + 1].y - o[i].y).toDouble())
    private fun isClosed(o: List<StrokePoint>) = o.first().x == o.last().x && o.first().y == o.last().y

    // ---- positifs

    @Test fun straightLinesAreRecognisedAndSnapped() {
        for (sz in sizes) for (a in listOf(0.0, 3.0, 30.0, 87.0, 90.0, 135.0, 181.0, -60.0)) for (sd in seeds) {
            val path = place(listOf(-sz / 2 to 0.0, sz / 2 to 0.0), 400.0, 500.0, a)
            val o = recognizeShape(hand(path, sz, sd))
            assertNotNull("line size=$sz a=$a seed=$sd", o)
            assertEquals(2, o!!.size)
            assertEquals(sz, side(o, 0), 0.1 * sz)
            if (min(abs(a % 90), 90 - abs(a % 90)) <= 3.0) assertTrue("snap a=$a", o[0].x == o[1].x || o[0].y == o[1].y)
            val ang = Math.toDegrees(Math.atan2((o[1].y - o[0].y).toDouble(), (o[1].x - o[0].x).toDouble()))
            val d = abs(((ang - a) % 360 + 540) % 360 - 180)
            assertTrue("angle a=$a got=$ang", d <= 6.0)
        }
    }

    @Test fun lineKeepsPressureMeanAndZeroTilt() {
        val inp = hand(place(listOf(-100.0 to 0.0, 100.0 to 0.0), 300.0, 300.0, 10.0), 200.0, 5)
        val o = recognizeShape(inp)!!
        val mean = inp.map { it.pressure }.average().toFloat()
        assertTrue(o.all { it.pressure == mean && it.tilt == 0f })
    }

    private fun arrowPath(s: Double, oneBarb: Boolean): List<XY> {
        val a = 30 * PI / 180; val bl = 0.25 * s
        val tip = s / 2 to 0.0
        val b1 = (tip.first - bl * cos(a)) to (bl * sin(a))
        val b2 = (tip.first - bl * cos(a)) to (-bl * sin(a))
        return if (oneBarb) listOf(-s / 2 to 0.0, tip, b1, tip) else listOf(-s / 2 to 0.0, tip, b1, tip, b2)
    }

    @Test fun arrowsWithOneOrTwoBarbs() {
        for (one in listOf(true, false)) for (sz in listOf(80.0, 150.0, 300.0)) for (ang in listOf(0.0, 40.0, 100.0, 200.0)) for (sd in seeds) {
            val o = recognizeShape(hand(place(arrowPath(sz, one), 400.0, 400.0, ang), sz, sd))
            assertNotNull("arrow one=$one sz=$sz ang=$ang seed=$sd", o)
            assertEquals(5, o!!.size)
            assertTrue(o[1].x == o[3].x && o[1].y == o[3].y)
            val tip = place(listOf(sz / 2 to 0.0), 400.0, 400.0, ang)[0]
            assertEquals(tip.first, o[1].x.toDouble(), 0.08 * sz); assertEquals(tip.second, o[1].y.toDouble(), 0.08 * sz)
            // les deux barbes ont la même longueur et sont de part et d'autre de la hampe
            assertEquals(side(o, 1), side(o, 3), 1e-3)
        }
    }

    @Test fun circlesBecomeRegular() {
        for (sz in sizes) for (turns in listOf(1.0, 1.08, 0.93)) for (rot in listOf(0.0, 100.0)) for (sd in seeds) {
            val pts = place(ellipse(sz / 2, sz / 2, turns), 300.0, 300.0, rot)
            val o = recognizeShape(hand(pts, sz, sd))
            assertNotNull("circle sz=$sz turns=$turns seed=$sd", o)
            assertEquals(65, o!!.size)
            assertTrue(isClosed(o))
            val r = radii(o)
            assertEquals(sz / 2, r.average(), 0.08 * sz)
            assertTrue("regular", r.max() - r.min() < 1e-2 * sz)
        }
    }

    @Test fun ellipsesStayEllipses() {
        for (sz in sizes) for (rot in listOf(0.0, 30.0, 90.0)) for (sd in seeds) {
            val pts = place(ellipse(sz * 0.8, sz * 0.4), 300.0, 300.0, rot)
            val o = recognizeShape(hand(pts, sz * 1.6, sd))
            assertNotNull("ellipse sz=$sz rot=$rot seed=$sd", o)
            assertEquals(65, o!!.size)
            val r = radii(o)
            assertEquals(sz * 0.8, r.max(), 0.1 * sz); assertEquals(sz * 0.4, r.min(), 0.1 * sz)
        }
    }

    private fun rect(w: Double, h: Double) = listOf(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2)

    @Test fun rectanglesAreExactAndRotatedOnes() {
        for (sz in sizes) for (rot in listOf(0.0, 2.0, 25.0, 70.0, 130.0)) for (tail in listOf(0.0, -0.06, 0.07)) for (sd in seeds) {
            val w = sz; val h = sz * 0.55
            val o = recognizeShape(hand(place(polygon(rect(w, h), tail), 300.0, 300.0, rot), sz, sd))
            assertNotNull("rect sz=$sz rot=$rot tail=$tail seed=$sd", o)
            assertEquals(5, o!!.size)
            assertTrue(isClosed(o))
            val s = (0 until 4).map { side(o, it) }
            assertEquals(s[0], s[2], 1e-2); assertEquals(s[1], s[3], 1e-2)
            assertEquals(max(w, h), max(s[0], s[1]), 0.1 * sz); assertEquals(min(w, h), min(s[0], s[1]), 0.1 * sz)
            // angles droits
            for (i in 0 until 3) {
                val d = (o[i + 1].x - o[i].x) * (o[i + 2].x - o[i + 1].x) + (o[i + 1].y - o[i].y) * (o[i + 2].y - o[i + 1].y)
                assertEquals(0.0, d / (s[i] * s[i + 1]), 1e-3)
            }
            if (rot == 0.0 || rot == 2.0) assertTrue("axes", o.all { p -> o.count { it.x == p.x } >= 2 && o.count { it.y == p.y } >= 2 })
        }
    }

    @Test fun nearSquaresBecomeSquaresAndCirclesLikeEllipsesBecomeCircles() {
        for (sz in sizes) for (rot in listOf(0.0, 25.0, 45.0)) for (sd in seeds) {
            val o = recognizeShape(hand(place(polygon(rect(sz, sz * 0.92)), 300.0, 300.0, rot), sz, sd))
            assertNotNull("square sz=$sz rot=$rot seed=$sd", o)
            assertEquals(5, o!!.size)
            for (i in 1 until 4) assertEquals(side(o, 0), side(o, i), 1e-2)
            val c = recognizeShape(hand(place(ellipse(sz / 2, sz / 2 * 0.9), 300.0, 300.0, rot), sz, sd))
            assertNotNull("circle-ish sz=$sz seed=$sd", c)
            val r = radii(c!!)
            assertTrue(r.max() - r.min() < 1e-2 * sz)
        }
    }

    private fun regular(n: Int, r: Double, ph: Double) = List(n) { (r * cos(ph + 2 * PI * it / n)) to (r * sin(ph + 2 * PI * it / n)) }

    @Test fun trianglesPentagonsAndHexagons() {
        for (n in listOf(3, 5, 6)) for (sz in listOf(80.0, 160.0, 320.0)) for (ph in listOf(0.0, 0.4, 1.9)) for (sd in seeds) {
            val corners = regular(n, sz / 2, ph).map { it.first + 300 to it.second + 300 }
            val o = recognizeShape(hand(polygon(corners, round = 0.04), sz, sd))
            assertNotNull("n=$n sz=$sz ph=$ph seed=$sd", o)
            assertEquals(n + 1, o!!.size)
            assertTrue(isClosed(o))
            for (c in corners) assertTrue("corner $c", o.any { hypot(it.x - c.first, it.y - c.second) < 0.1 * sz })
        }
    }

    @Test fun scaleneTriangle() {
        val c = listOf(100.0 to 100.0, 330.0 to 140.0, 160.0 to 290.0)
        for (sd in seeds) {
            val o = recognizeShape(hand(polygon(c, tail = 0.05), 250.0, sd))
            assertNotNull(o); assertEquals(4, o!!.size)
            for (p in c) assertTrue(o.any { hypot(it.x - p.first, it.y - p.second) < 20 })
        }
    }

    // ---- négatifs

    private fun zigzag(n: Int, s: Double) = List(n + 1) { (it * s * 0.6) to (if (it % 2 == 0) 0.0 else s) }
    private fun spiral(turns: Double, r: Double) =
        List(300) { val t = it / 299.0; val a = 2 * PI * turns * t; (r * (1 - 0.85 * t) * cos(a)) to (r * (1 - 0.85 * t) * sin(a)) }
    private fun sCurve(s: Double) = List(120) { val t = it / 119.0; (s * 0.4 * sin(2 * PI * t)) to (s * (t - 0.5)) }
    private fun wave(s: Double, waves: Int) = List(200) { val t = it / 199.0; (s * t) to (s * 0.15 * sin(2 * PI * waves * t)) }

    @Test fun roughScribblesAreRejected() {
        for (sd in seeds) for (rot in listOf(0.0, 50.0)) {
            fun check(name: String, path: List<XY>, size: Double) =
                assertNull("$name seed=$sd rot=$rot", recognizeShape(hand(place(path, 300.0, 300.0, rot), size, sd)))
            check("zigzag", zigzag(5, 80.0), 100.0)
            check("zigzag big", zigzag(7, 200.0), 250.0)
            check("spiral", spiral(3.0, 80.0), 160.0)
            check("spiral 2", spiral(2.0, 150.0), 300.0)
            check("s curve", sCurve(150.0), 150.0)
            check("s curve big", sCurve(400.0), 400.0)
            check("wave", wave(200.0, 3), 200.0)
        }
    }

    @Test fun smallThingsAndLettersAreRejected() {
        for (sd in seeds) {
            // trait, cercle, carré trop petits pour être des formes
            assertNull(recognizeShape(hand(listOf(0.0 to 0.0, 18.0 to 0.0), 18.0, sd)))
            assertNull(recognizeShape(hand(place(ellipse(8.0, 8.0), 50.0, 50.0, 0.0), 16.0, sd)))
            assertNull(recognizeShape(hand(place(polygon(rect(15.0, 15.0)), 50.0, 50.0, 0.0), 15.0, sd)))
            // un "e" : barre puis arc, petit puis très grand
            for (k in listOf(1.0, 3.0)) {
                val e = List(20) { (-7.0 + 14.0 * it / 19) to 0.0 } + List(80) { val a = 2 * PI * 0.8 * it / 79; (7 * cos(a)) to (-6 * sin(a)) }
                assertNull("e x$k", recognizeShape(hand(e.map { it.first * k to it.second * k }, 14.0 * k, sd)))
            }
            // mot : onde basse fréquence avec boucles
            val word = List(300) { val t = it / 299.0; (120 * t + 8 * cos(40 * t)) to (10 * sin(40 * t)) }
            assertNull("word", recognizeShape(hand(word, 120.0, sd)))
        }
    }

    @Test fun degenerateInputsDoNotCrash() {
        assertNull(recognizeShape(emptyList()))
        assertNull(recognizeShape(List(10) { StrokePoint(5f, 5f, 0.5f, 0f) }))
        assertNull(recognizeShape(listOf(StrokePoint(0f, 0f, 1f, 0f), StrokePoint(100f, 0f, 1f, 0f))))
    }
}
