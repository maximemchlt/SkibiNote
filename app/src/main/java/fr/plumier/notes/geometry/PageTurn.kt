package fr.plumier.notes.geometry

import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.model.COMMENT_SIZE
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import kotlin.math.max
import kotlin.math.min

/** Abscisse, après [q] quarts de tour horaires, du point ([x], [y]) d'une page de hauteur [h] ; elle reste large de PAGE_W. */
private fun turnX(q: Int, h: Float, x: Float, y: Float) = when (q) {
    1 -> (h - y) * (PAGE_W / h)
    2 -> PAGE_W - x
    3 -> y * (PAGE_W / h)
    else -> x
}

private fun turnY(q: Int, h: Float, x: Float, y: Float) = when (q) {
    1 -> x * (PAGE_W / h)
    2 -> h - y
    3 -> (PAGE_W - x) * (PAGE_W / h)
    else -> y
}

/** Rectangle [b] d'une page de hauteur [h] après [quarters] quarts de tour. */
fun turnBox(b: Box, quarters: Int, h: Float): Box {
    val q = quarters.mod(4)
    val x0 = turnX(q, h, b.l, b.t); val y0 = turnY(q, h, b.l, b.t)
    val x1 = turnX(q, h, b.r, b.b); val y1 = turnY(q, h, b.r, b.b)
    return Box(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
}

private fun PageStyle.turnedBy(q: Int): PageStyle {
    if (q == 0) return this
    val side = q % 2 == 1
    val k = if (side) PAGE_W / h else 1f
    return copy(
        turn = (turn + q).mod(4), h = if (side) PAGE_W * k else h, wPt = if (side) wPt * h / PAGE_W else wPt,
        spacing = spacing * k, margin = margin * k,
    )
}

/** Le papier et le fond tels qu'ils étaient avant d'être tournés. */
fun PageStyle.unturned(): PageStyle = turnedBy((-turn).mod(4))

/**
 * La page tournée de [quarters] quarts de tour horaires, mêmes ids. Inchangée si le format obtenu sortait des bornes
 * acceptées par les sauvegardes. [height] donne la hauteur des textes (rendu Android, remplaçable dans les tests).
 */
fun Page.turned(quarters: Int, height: TextHeight = { PageRenderer.textHeight(it) }): Page {
    val q = quarters.mod(4)
    if (q == 0) return this
    val turned = style.turnedBy(q)
    if (turned.h !in 80f..8000f || turned.wPt !in 20f..15000f) return this
    val h = style.h
    val k = if (q % 2 == 1) PAGE_W / h else 1f
    fun rot(deg: Float) = (deg + 90f * q).mod(360f)
    return copy(
        style = turned,
        strokes = strokes.map { s ->
            s.copy(
                widthDp = (s.widthDp * k).coerceIn(0.1f, 200f),
                points = s.points.map { it.copy(x = turnX(q, h, it.x, it.y), y = turnY(q, h, it.x, it.y)) },
            )
        },
        images = images.map { i ->
            val cx = i.x + i.w / 2f; val cy = i.y + i.h / 2f
            val w = i.w * k; val ih = i.h * k
            i.copy(x = turnX(q, h, cx, cy) - w / 2f, y = turnY(q, h, cx, cy) - ih / 2f, w = w, h = ih, rotation = rot(i.rotation))
        },
        texts = texts.map { t ->
            if (t.comment) {
                // L'icône ne change pas de taille : on tourne sa position dans la place libre, elle reste dans la page et revient exactement.
                val freeW = PAGE_W - COMMENT_SIZE
                val u = (t.x / freeW).coerceIn(0f, 1f); val v = (t.y / (h - COMMENT_SIZE)).coerceIn(0f, 1f)
                val nu = when (q) { 1 -> 1f - v; 2 -> 1f - u; else -> v }
                val nv = when (q) { 1 -> u; 2 -> 1f - v; else -> 1f - u }
                t.copy(x = nu * freeW, y = nv * (turned.h - COMMENT_SIZE))
            } else {
                val th = height(t)
                val cx = t.x + t.w / 2f; val cy = t.y + th / 2f
                val w = t.w * k
                t.copy(
                    x = turnX(q, h, cx, cy) - w / 2f, y = turnY(q, h, cx, cy) - th * k / 2f,
                    w = w, size = t.size * k, rotation = rot(t.rotation),
                )
            }
        },
    )
}
