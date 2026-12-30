package fr.plumier.notes.editor

import fr.plumier.notes.model.PAGE_W
import kotlin.math.abs
import kotlin.math.min

/** Coin haut gauche et facteur de réduction d'une formule. */
data class LatexPlace(val x: Float, val y: Float, val scale: Float)

/**
 * Centre vertical libre le plus proche de [cy], entre [top] et [bottom], pour une formule haute de [h].
 * [taken] : haut et bas de ce qui est déjà écrit dans la même colonne. Rien de libre : [cy], elle se pose par-dessus.
 */
fun freeLatexY(cy: Float, h: Float, taken: List<Pair<Float, Float>>, top: Float, bottom: Float): Float {
    val gap = 8f
    return (taken.flatMap { (t, b) -> listOf(t - gap - h / 2, b + gap + h / 2) } + cy)
        .filter { c -> c - h / 2 >= top && c + h / 2 <= bottom && taken.none { (t, b) -> c - h / 2 < b && c + h / 2 > t } }
        .minByOrNull { abs(it - cy) } ?: cy
}

/** Formule de [w] × [h] centrée sur ([cx], [cy]) : réduite si plus grande que la page, puis ramenée dedans. */
fun placeLatex(cx: Float, cy: Float, w: Float, h: Float, pageH: Float): LatexPlace {
    // 0,98 : sans marge, un arrondi rendrait les bornes de coerceIn incohérentes
    val s = min(1f, 0.98f * min(PAGE_W / w, pageH / h))
    return LatexPlace((cx - w * s / 2).coerceIn(0f, PAGE_W - w * s), (cy - h * s / 2).coerceIn(0f, pageH - h * s), s)
}
