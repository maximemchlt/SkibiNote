package fr.plumier.notes.ui

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

// Maths de couleur sans Android (testables en JVM). Espace CIE Lab, blanc D65, sRGB.

internal val DEFAULT_CUSTOM_ACCENT = 0xFF1E6FE0.toInt()
private val GREEN_PRESET = 0xFF0F766E.toInt()
private val VIOLET_PRESET = 0xFF7A1FF0.toInt()

private const val XN = 0.95047
private const val YN = 1.0
private const val ZN = 1.08883
private const val DELTA = 6.0 / 29.0

private class Lab(val l: Double, val a: Double, val b: Double)

private fun srgbToLinear(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
private fun linearToSrgb(c: Double) = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1 / 2.4) - 0.055
private fun labF(t: Double) = if (t > DELTA * DELTA * DELTA) Math.cbrt(t) else t / (3 * DELTA * DELTA) + 4.0 / 29.0
private fun labFInv(f: Double) = if (f > DELTA) f * f * f else 3 * DELTA * DELTA * (f - 4.0 / 29.0)

private fun toLab(argb: Int): Lab {
    val r = srgbToLinear(((argb shr 16) and 0xFF) / 255.0)
    val g = srgbToLinear(((argb shr 8) and 0xFF) / 255.0)
    val b = srgbToLinear((argb and 0xFF) / 255.0)
    val x = 0.4124564 * r + 0.3575761 * g + 0.1804375 * b
    val y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b
    val z = 0.0193339 * r + 0.1191920 * g + 0.9503041 * b
    val fx = labF(x / XN)
    val fy = labF(y / YN)
    val fz = labF(z / ZN)
    return Lab(116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz))
}

/** Null si la couleur sort de sRGB. */
private fun fromLab(lab: Lab): Int? {
    val fy = (lab.l + 16) / 116
    val fx = fy + lab.a / 500
    val fz = fy - lab.b / 200
    val x = XN * labFInv(fx)
    val y = YN * labFInv(fy)
    val z = ZN * labFInv(fz)
    val r = 3.2404542 * x - 1.5371385 * y - 0.4985314 * z
    val g = -0.9692660 * x + 1.8760108 * y + 0.0415560 * z
    val b = 0.0556434 * x - 0.2040259 * y + 1.0572252 * z
    if (listOf(r, g, b).any { it < -1e-6 || it > 1 + 1e-6 }) return null
    fun enc(c: Double) = (linearToSrgb(c.coerceIn(0.0, 1.0)) * 255).roundToInt()
    return (0xFF shl 24) or (enc(r) shl 16) or (enc(g) shl 8) or enc(b)
}

private val REF_CHROMA = hypot(toLab(DEFAULT_CUSTOM_ACCENT).a, toLab(DEFAULT_CUSTOM_ACCENT).b)
private val tints = HashMap<Triple<Int, Int, Boolean>, Int>()

/**
 * [base] prend la teinte de [accent], avec une saturation proportionnée à la sienne (gris = thème gris).
 * La clarté L de [base] est gardée : comme Y ne dépend que de L, le contraste ne bouge pas.
 * [vivid] : garde plutôt toute la saturation de [accent], pour les couleurs qui portent le thème (un orange reste orange).
 */
internal fun tintArgb(base: Int, accent: Int, vivid: Boolean = false): Int =
    tints.getOrPut(Triple(base, accent, vivid)) { computeTint(base, accent, vivid) }

private fun computeTint(base: Int, accent: Int, vivid: Boolean): Int {
    val lb = toLab(base)
    val la = toLab(accent)
    val chromaAccent = hypot(la.a, la.b)
    val ua = if (chromaAccent > 0) la.a / chromaAccent else 0.0
    val ub = if (chromaAccent > 0) la.b / chromaAccent else 0.0
    var c = if (vivid) chromaAccent else hypot(lb.a, lb.b) * chromaAccent / REF_CHROMA
    // on réduit la saturation jusqu'à entrer dans sRGB ; L ne bouge pas
    while (c > 0.5) {
        fromLab(Lab(lb.l, c * ua, c * ub))?.let { return it }
        c *= 0.97
    }
    return fromLab(Lab(lb.l, 0.0, 0.0)) ?: base
}

/** Clarté CIE L (0 à 100) d'une couleur ARGB. */
internal fun lightness(argb: Int): Double = toLab(argb).l

/** Luminance relative WCAG, déduite de L. */
internal fun luminance(argb: Int): Double = labFInv((lightness(argb) + 16) / 116) * YN

/** Rapport de contraste WCAG entre deux couleurs ARGB (1 à 21). */
internal fun contrast(a: Int, b: Int): Double {
    val la = luminance(a)
    val lb = luminance(b)
    return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

/** Teinte (degrés) d'une couleur, dans l'espace Lab. */
private fun hueOf(argb: Int): Double = Math.toDegrees(atan2(toLab(argb).b, toLab(argb).a))

/** Vrai si la teinte de [argb] est plus proche du mauve que du vert, pour l'icône du lanceur. Un gris reste vert. */
internal fun nearerToViolet(argb: Int): Boolean {
    val lab = toLab(argb)
    if (hypot(lab.a, lab.b) < 5) return false
    val h = hueOf(argb)
    return circularDistance(h, hueOf(VIOLET_PRESET)) < circularDistance(h, hueOf(GREEN_PRESET))
}

private fun circularDistance(a: Double, b: Double): Double {
    val d = abs(a - b) % 360
    return minOf(d, 360 - d)
}
