package fr.plumier.notes.input

import kotlin.math.hypot

/**
 * Détecte un double tap à deux doigts. Kotlin pur, sans dépendance Android.
 * L'appelant relaie les événements tactiles (id de pointeur, coordonnées, temps en ms).
 */
class TwoFingerDoubleTapDetector(
    private val slopPx: Float,
    private val onDoubleTap: () -> Unit
) {
    private class Pt(val x: Float, val y: Float)

    private val down = HashMap<Int, Pt>()
    private var active = false        // une séquence tactile (au moins un doigt posé) est en cours
    private var valid = false         // la séquence en cours peut encore former un tap à deux doigts
    private var downCount = 0         // nombre total de poses dans la séquence
    private var upCount = 0
    private var firstDownMs = 0L
    private var firstTapDone = false  // un premier tap valide a eu lieu, on attend le second
    private var firstTapEndMs = 0L

    /**
     * true si la séquence en cours peut faire partie du geste : au moins 2 doigts posés
     * (valides), ou en attente du 2e tap. Sans horloge, l'attente n'expire qu'à la pose
     * suivante (qui compare l'écart à 300 ms) : à consulter pendant une séquence tactile.
     */
    val isCandidate: Boolean
        get() = valid && downCount >= 2 || firstTapDone && (!active || valid)

    fun pointerDown(id: Int, x: Float, y: Float, timeMs: Long) {
        if (down.containsKey(id)) return
        if (!active) {
            if (firstTapDone && timeMs - firstTapEndMs > DOUBLE_TAP_WINDOW_MS) firstTapDone = false
            active = true
            valid = true
            downCount = 0
            upCount = 0
            firstDownMs = timeMs
        }
        down[id] = Pt(x, y)
        downCount++
        if (!valid) return
        if (downCount > 2) invalidate()
        else if (downCount == 2 && timeMs - firstDownMs > MAX_DOWN_GAP_MS) invalidate()
    }

    fun pointerMove(id: Int, x: Float, y: Float, timeMs: Long) {
        val p = down[id] ?: return
        if (!valid) return
        if (hypot(x - p.x, y - p.y) >= slopPx) invalidate()
    }

    fun pointerUp(id: Int, timeMs: Long) {
        if (down.remove(id) == null) return
        if (valid) {
            upCount++
            if (downCount < 2 || timeMs - firstDownMs >= MAX_TAP_MS) {
                invalidate()
            } else if (upCount == 2) {
                // tap à deux doigts complet
                active = false
                if (firstTapDone) {
                    reset()
                    onDoubleTap()
                    return
                }
                firstTapDone = true
                firstTapEndMs = timeMs
            }
        }
        if (down.isEmpty() && active) {
            active = false
            valid = false
        }
    }

    fun cancel() = reset()

    private fun invalidate() {
        valid = false
        firstTapDone = false
    }

    private fun reset() {
        down.clear()
        active = false
        valid = false
        firstTapDone = false
        downCount = 0
        upCount = 0
    }

    private companion object {
        const val MAX_DOWN_GAP_MS = 100L
        const val MAX_TAP_MS = 250L
        const val DOUBLE_TAP_WINDOW_MS = 300L
    }
}
