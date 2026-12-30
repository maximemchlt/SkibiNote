package fr.plumier.notes.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs
import kotlin.math.max

@Serializable
data class PlotCurve(val expr: String, val color: Int)

/** Fonctions tracées sur un repère : la fenêtre [xMin, xMax] × [yMin, yMax] remplit la boîte des axes. */
@Serializable
data class Plot(
    val curves: List<PlotCurve>, val xMin: Double, val xMax: Double, val yMin: Double, val yMax: Double, val grid: Boolean = true,
) {
    /** Bornes finies, dans l'ordre, et assez écartées pour être graduées. */
    val isDrawable get() = span(xMin, xMax) && span(yMin, yMax)

    private fun span(lo: Double, hi: Double) =
        abs(lo) <= 1e9 && abs(hi) <= 1e9 && hi - lo > 1e-9 * max(1.0, max(abs(lo), abs(hi)))
}

private val plotJson = Json { ignoreUnknownKeys = true; allowSpecialFloatingPointValues = true }

fun encodePlot(p: Plot): String = plotJson.encodeToString(p)

/** Illisible (abîmé, version future) = pas de courbes, jamais d'exception : le repère reste. */
fun decodePlot(s: String?): Plot? = s?.let { runCatching { plotJson.decodeFromString<Plot>(it) }.getOrNull() }
