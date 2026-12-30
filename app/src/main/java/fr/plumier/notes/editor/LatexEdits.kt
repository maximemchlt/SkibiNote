package fr.plumier.notes.editor

import fr.plumier.notes.canvas.LatexPainter
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.TextItem

/** Formule prête à poser, centrée sur ([cx], [cy]) de [page]. */
internal fun latexItem(id: Long, page: Page, cx: Float, cy: Float, code: String, size: Float, color: Int): TextItem {
    val (w, h) = LatexPainter.measure(code, size, color)
    val p = placeLatex(cx, cy, w, h, page.style.h)
    return TextItem(id, code, p.x, p.y, w * p.scale, size * p.scale, color, latex = true)
}
