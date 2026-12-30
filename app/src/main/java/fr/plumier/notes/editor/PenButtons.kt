package fr.plumier.notes.editor

import fr.plumier.notes.model.ToolKind
import kotlin.math.abs

/** LOWER : le bouton le plus près de la pointe. */
enum class PenButton { LOWER, UPPER }

private const val DEDUP_MS = 200L

/** Relie les boutons du stylet (activité ou canevas) à l'éditeur actif. */
object PenButtons {
    var handler: ((PenButton) -> Unit)? = null
    private val last = LongArray(PenButton.entries.size) { -DEDUP_MS }

    /** [time] : instant de l'appui. Certains stylets envoient à la fois une touche et un bouton de mouvement. */
    fun press(button: PenButton, time: Long) {
        if (abs(time - last[button.ordinal]) < DEDUP_MS) return
        last[button.ordinal] = time
        handler?.invoke(button)
    }
}

/** Bascule vers [target] ; s'il est déjà actif, revient à [previous], à défaut au stylo [pen], sinon à la gomme. */
fun toggledTool(current: ToolKind, target: ToolKind, previous: ToolKind, pen: ToolKind): ToolKind = when {
    current != target -> target
    previous != current -> previous
    pen != current -> pen
    else -> ToolKind.ERASER
}

/** Couleur qui suit [current] dans [palette] (transparence ignorée) ; la première si elle n'y est pas. */
fun nextColor(palette: List<Int>, current: Int): Int =
    palette[(palette.indexOfFirst { (it xor current) and 0xFFFFFF == 0 } + 1) % palette.size]
