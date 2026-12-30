package fr.plumier.notes.canvas

import fr.plumier.notes.model.PAGE_W
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Espace vertical entre deux pages, en unités « monde ». */
const val PAGE_GAP = 24f

/** Ce que fait un geste à deux doigts ; choisi une fois, il ne change plus jusqu'au relevé. */
enum class PinchKind { SCROLL, ZOOM }

/**
 * [shift] : déplacement du milieu des deux doigts ; [spread] : variation de leur écart ; null tant que rien n'est net.
 * Zoomer demande un écart deux fois plus grand : des doigts qui dérivent en défilant ne zooment pas.
 */
fun pinchKind(shift: Float, spread: Float, slop: Float, zoomLocked: Boolean = false): PinchKind? = when {
    shift >= slop && (zoomLocked || shift >= spread) -> PinchKind.SCROLL
    !zoomLocked && spread >= 2 * slop && spread > shift -> PinchKind.ZOOM
    else -> null
}

/** Un défilement devient un zoom si les doigts s'écartent ou se serrent franchement : [spread] bien au-delà d'une dérive. */
fun becomesZoom(spread: Float, slop: Float, zoomLocked: Boolean) = !zoomLocked && spread >= 4 * slop

/** Barre de défilement : [position] verticale 0..1 et part [visible] de la note, 0..1. */
data class ScrollPos(val position: Float, val visible: Float)

/**
 * Caméra sur les pages. Monde : la page i occupe x dans [leftOf(i), leftOf(i) + PAGE_W] et
 * y dans [topOf(i), topOf(i) + hauteur i] ; les hauteurs varient. Empilées (leftOf = 0) ou, en mode [horizontal],
 * côte à côte (topOf = 0) ; [twoPages] : empilées par rangées de deux. Écran = monde * scale + (tx, ty).
 * Kotlin pur : testable sans Android.
 */
class Camera {
    var scale = 1f; private set
    var tx = 0f; private set
    var ty = 0f; private set
    var vw = 0f; private set
    var vh = 0f; private set

    /** Haut de la vue recouvert par les pastilles : les pages défilent dessous, mais la première peut descendre plus bas. */
    var topInset = 0f
        set(v) {
            if (field == v) return
            val refit = horizontal && vw > 0f && abs(scale / fit - 1f) < 1e-3f // « page entière » le reste
            val cur = centerIndex()
            field = v
            if (refit) { scale = fit; scrollTo(cur) }
        }

    /** Pages côte à côte ; en changer garde la page courante, ajustée à la vue. */
    var horizontal = false
        set(v) {
            if (field == v) return
            val cur = centerIndex()
            field = v
            if (vw > 0f) { scale = fit; scrollTo(cur) }
        }

    /** Rangées de deux pages, défilement vertical ; sans effet en [horizontal]. En changer garde la page courante. */
    var twoPages = false
        set(v) {
            if (field == v) return
            val cur = centerIndex()
            field = v
            layout()
            if (vw > 0f && !horizontal) { scale = fit; scrollTo(cur) }
        }

    /** Page touchée en dernier : à deux par rangée, c'est elle la page courante tant que sa rangée est au centre. */
    var focus = -1

    private val columns get() = if (twoPages && !horizontal && heights.size > 1) 2 else 1
    private var heights = FloatArray(0)
    private var tops = FloatArray(0)
    private var stackH = 0f
    private var tallest = 0f
    val pageCount: Int get() = heights.size

    /** Échelle « page = largeur de l'écran » ; en horizontal, la plus haute page tient aussi en hauteur. */
    val fit: Float get() = when {
        vw <= 0f -> 1f
        horizontal && tallest > 0f -> min(vw / PAGE_W, max(vh - topInset, 1f) / tallest)
        else -> vw / contentW
    }

    private val contentW: Float get() = when {
        horizontal && heights.isNotEmpty() -> leftOf(pageCount - 1) + PAGE_W
        else -> columns * (PAGE_W + PAGE_GAP) - PAGE_GAP
    }
    private val contentH: Float get() = when {
        heights.isEmpty() -> 0f
        horizontal -> tallest
        else -> stackH
    }

    // en horizontal, chaque page doit pouvoir se centrer, même si toutes tiennent dans la vue (page courante, collage)
    private val sideMargin: Float get() = if (horizontal) max(0f, (vw - PAGE_W * scale) / 2f) else 0f

    // Bornes de défilement ; min == max quand le contenu est plus petit que la vue (centré).
    val minTx: Float get() = (contentW * scale).let { if (!horizontal && it <= vw) (vw - it) / 2f else vw - it - sideMargin }
    val maxTx: Float get() = (contentW * scale).let { if (!horizontal && it <= vw) (vw - it) / 2f else sideMargin }
    val minTy: Float get() = (contentH * scale).let { if (it <= vh - topInset) (vh + topInset - it) / 2f else vh - it }
    val maxTy: Float get() = (contentH * scale).let { if (it <= vh - topInset) (vh + topInset - it) / 2f else topInset }

    /** Position verticale 0 (haut) .. 1 (bas) ; null s'il n'y a rien à défiler. */
    val scrollFraction: Float? get() = (maxTy - minTy).let { if (it < 1f) null else ((maxTy - ty) / it).coerceIn(0f, 1f) }

    /** Part de la hauteur défilable visible à l'écran, 0..1. */
    val visibleFraction: Float get() = max(vh - topInset, 0f).let { if (it + maxTy - minTy <= 0f) 1f else it / (it + maxTy - minTy) }

    /** Défile verticalement à la fraction [f], sans toucher à [tx] ni au zoom. */
    fun scrollToFraction(f: Float) {
        if (scrollFraction != null) moveTo(tx, maxTy - f.coerceIn(0f, 1f) * (maxTy - minTy))
    }

    /**
     * Hauteurs des pages. La page en haut de la vue et le décalage dedans sont conservés : seul ce qui change
     * au-dessus d'elle déplace le contenu.
     */
    fun setPages(h: List<Float>) {
        if (h.size == heights.size && h.indices.all { h[it] == heights[it] }) return
        var anchor = -1; var off = 0f
        var cy = 0f
        val rel = scale / fit
        val oldColumns = columns
        if (vw > 0f && heights.isNotEmpty()) {
            if (horizontal) {
                anchor = centerIndex()
                off = toWorldX(vw / 2f) - leftOf(anchor)
                cy = toWorldY((vh + topInset) / 2f)
            } else {
                val y = (topInset - ty) / scale
                anchor = max(indexAt(y), 0)
                off = y - tops[anchor]
            }
        }
        heights = FloatArray(h.size) { h[it] }
        tallest = heights.maxOrNull() ?: 0f
        layout()
        if (columns != oldColumns && vw > 0f) { scale = fit * rel; tx = 0f } // une page seule prend toute la largeur
        if (horizontal) {
            if (vw > 0f && anchor >= 0 && heights.isNotEmpty()) place(min(anchor, heights.size - 1), off, cy, rel)
            else if (vw > 0f) { scale = fit; scrollTo(0) }
        } else if (anchor >= 0 && heights.isNotEmpty()) {
            val a = min(anchor, heights.size - 1)
            ty = topInset - (tops[a] + min(off, heights[a] + PAGE_GAP)) * scale
        }
        clamp()
    }

    /** Haut de chaque page ; les pages d'une rangée partagent le leur. */
    private fun layout() {
        tops = FloatArray(heights.size)
        var y = 0f
        for (first in heights.indices step columns) {
            val row = first until min(first + columns, heights.size)
            for (i in row) tops[i] = y
            stackH = y + row.maxOf { heights[it] }
            y = stackH + PAGE_GAP
        }
        if (heights.isEmpty()) stackH = 0f
    }

    fun heightOf(index: Int): Float = heights.getOrElse(index) { 0f }

    /** Garde le même point monde en haut de l'écran et le même zoom relatif (rotation). */
    fun setViewport(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        if (vw == 0f) {
            vw = w; vh = h
            if (horizontal) { scale = fit; scrollTo(0) } else { ty = topInset; fitWidth() }
            return
        }
        if (horizontal) {
            val rel = scale / fit
            val cur = centerIndex()
            val off = toWorldX(vw / 2f) - leftOf(cur)
            val cy = toWorldY((vh + topInset) / 2f)
            vw = w; vh = h
            place(cur, off, cy, rel)
            clamp()
            return
        }
        val rel = scale / fit
        val topY = (topInset - ty) / scale
        val cx = (vw / 2f - tx) / scale
        vw = w; vh = h
        scale = (fit * rel).coerceIn(fit * MIN_REL, fit * MAX_REL)
        tx = vw / 2f - cx * scale
        ty = topInset - topY * scale
        clamp()
    }

    /** Horizontal : au centre de la vue, le point à [off] du bord de la page [page] et à la hauteur [cy]. */
    private fun place(page: Int, off: Float, cy: Float, rel: Float) {
        scale = (fit * rel).coerceIn(fit * MIN_REL, fit * MAX_REL)
        tx = vw / 2f - (leftOf(page) + off) * scale
        ty = (vh + topInset) / 2f - cy * scale
    }

    fun fitWidth() {
        val topY = (topInset - ty) / scale
        scale = fit
        tx = 0f
        ty = topInset - topY * scale
        clamp()
    }

    fun zoomAt(focusX: Float, focusY: Float, factor: Float) {
        val s = (scale * factor).coerceIn(fit * MIN_REL, fit * MAX_REL)
        val f = s / scale
        tx = focusX - (focusX - tx) * f
        ty = focusY - (focusY - ty) * f
        scale = s
        clamp()
    }

    // aimant du pincement : [snapAcc] = facteur cumulé depuis le calage sur [fit]
    private var snapped = false
    private var snapAcc = 1f

    fun pinchStart() {
        snapped = abs(scale / fit - 1f) < 1e-3f
        snapAcc = 1f
    }

    /** Zoom d'un pincement, retenu à [fit] quand il le traverse. true si l'on vient de se caler. */
    fun pinchBy(focusX: Float, focusY: Float, factor: Float): Boolean {
        if (snapped) {
            snapAcc *= factor
            if (snapAcc > SNAP_HOLD || snapAcc < 1f / SNAP_HOLD) {
                snapped = false // repart de fit avec le seul excès : pas de saut
                val excess = if (snapAcc > 1f) snapAcc / SNAP_HOLD else snapAcc * SNAP_HOLD
                zoomAt(focusX, focusY, fit * excess / scale)
            }
            return false
        }
        val next = scale * factor
        if (!(scale < fit && next >= fit || scale > fit && next <= fit)) {
            zoomAt(focusX, focusY, factor)
            return false
        }
        zoomAt(focusX, focusY, fit / scale)
        snapped = true; snapAcc = 1f
        pinchBy(focusX, focusY, next / fit) // un très grand pas ne reste pas piégé
        return true
    }

    fun pinchEnd(focusX: Float, focusY: Float) {
        if (abs(scale / fit - 1f) < SNAP_RELEASE) zoomAt(focusX, focusY, fit / scale)
        snapped = false
    }

    fun panBy(dx: Float, dy: Float) = moveTo(tx + dx, ty + dy)

    fun moveTo(x: Float, y: Float) {
        tx = x; ty = y
        clamp()
    }

    /** Amène le haut de la page [index] en haut de l'écran ; en horizontal, la page au centre. */
    fun scrollTo(index: Int) {
        focus = index
        if (horizontal) moveTo(sideMargin - leftOf(index.coerceIn(0, max(pageCount - 1, 0))) * scale, topInset)
        // à deux par rangée et zoomé, la page demandée peut être hors de l'écran sur le côté
        else moveTo(if (columns > 1) vw / 2f - (leftOf(index) + PAGE_W / 2f) * scale else tx, topInset - topOf(index) * scale)
    }

    /** Horizontal au zoom « page entière » : le défilement se cale sur une page. */
    val snaps: Boolean get() = horizontal && pageCount > 0 && scale <= fit * SNAP_PAGE

    /**
     * Valeur de [tx] où glisser au relâchement, null sans calage. [from] : page au début du geste ;
     * [vx] : vitesse d'un geste rapide (0 sinon). Une page au plus par geste.
     */
    fun snapTx(from: Int, vx: Float): Float? {
        if (!snaps) return null
        val want = when {
            vx < 0f -> from + 1
            vx > 0f -> from - 1
            else -> ((toWorldX(vw / 2f) - PAGE_W / 2f) / (PAGE_W + PAGE_GAP)).roundToInt()
        }
        val page = want.coerceIn(from - 1, from + 1).coerceIn(0, pageCount - 1)
        return (sideMargin - leftOf(page) * scale).coerceIn(minTx, maxTx)
    }

    private fun clamp() {
        tx = tx.coerceIn(minTx, maxTx)
        ty = ty.coerceIn(minTy, maxTy)
    }

    fun toWorldX(sx: Float) = (sx - tx) / scale
    fun toWorldY(sy: Float) = (sy - ty) / scale

    fun topOf(index: Int): Float = if (horizontal) 0f else tops.getOrElse(max(index, 0)) { contentH + PAGE_GAP }

    fun leftOf(index: Int): Float = (if (horizontal) index else index % columns) * (PAGE_W + PAGE_GAP)

    /** Dernière page dont le haut est au-dessus de [y] (l'interstice compte pour la page au-dessus), -1 si y < 0. */
    private fun indexAt(y: Float): Int {
        if (y < 0f || tops.isEmpty()) return -1
        var lo = 0; var hi = tops.size - 1
        while (lo < hi) {
            val m = (lo + hi + 1) / 2
            if (tops[m] <= y) lo = m else hi = m - 1
        }
        return lo
    }

    /** Index de la page contenant [worldY], -1 dans un interstice ou hors du contenu. */
    fun pageAt(worldY: Float): Int {
        val i = indexAt(worldY)
        return if (i >= 0 && worldY - tops[i] <= heights[i]) i else -1
    }

    /** Index de la page contenant le point monde, -1 hors page. */
    fun pageAt(worldX: Float, worldY: Float): Int {
        if (!horizontal && columns == 1) return if (worldX < 0f || worldX > PAGE_W) -1 else pageAt(worldY)
        if (!horizontal) {
            val row = indexAt(worldY)
            if (row < 0 || worldX < 0f) return -1
            val i = rowStart(row) + (worldX / (PAGE_W + PAGE_GAP)).toInt()
            return if (rowStart(i) == rowStart(row) && i < pageCount && worldX - leftOf(i) <= PAGE_W && worldY - tops[i] <= heights[i]) i else -1
        }
        val i = columnAt(worldX)
        return if (i >= 0 && worldX - leftOf(i) <= PAGE_W && worldY >= 0f && worldY <= heights[i]) i else -1
    }

    private fun rowStart(i: Int) = i - i % columns

    private fun columnAt(x: Float): Int =
        if (x < 0f || heights.isEmpty()) -1 else min((x / (PAGE_W + PAGE_GAP)).toInt(), heights.size - 1)

    /** Page au point écran donné le long du défilement (l'interstice compte pour la page d'avant). */
    private fun indexOnAxis(sx: Float, sy: Float) = if (horizontal) columnAt(toWorldX(sx)) else indexAt(toWorldY(sy))

    /** Page au centre de la vue. */
    fun centerIndex(): Int {
        val i = indexOnAxis(vw / 2f, vh / 2f).coerceIn(0, max(pageCount - 1, 0))
        if (columns == 1) return i
        val row = rowStart(i)
        return if (focus in row until min(row + columns, pageCount)) focus else row
    }

    fun firstVisible(): Int = indexOnAxis(0f, 0f).coerceIn(0, max(pageCount - 1, 0)).let { if (horizontal) it else rowStart(it) }
    fun lastVisible(): Int = indexOnAxis(vw, vh).coerceIn(-1, pageCount - 1)

    private companion object {
        const val MIN_REL = 0.5f
        const val MAX_REL = 8f
        const val SNAP_HOLD = 1.08f // pincement nécessaire pour décrocher de fit
        const val SNAP_RELEASE = 0.04f // au relâchement, écart à fit encore recalé
        const val SNAP_PAGE = 1.05f // zoom maximal où le défilement horizontal se cale sur une page
    }
}
