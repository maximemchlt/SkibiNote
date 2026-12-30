package fr.plumier.notes.ui

import android.graphics.RectF
import androidx.compose.runtime.*
import fr.plumier.notes.editor.EditorViewModel
import fr.plumier.notes.editor.ToolState
import fr.plumier.notes.model.Stroke

/** Boîtes LaTeX ouvertes par l'éditeur pour une nouvelle formule : saisie libre, ou conversion de [ink]. */
internal class LatexUi {
    var typing by mutableStateOf(false)
    var ink by mutableStateOf<List<Stroke>?>(null)
}

@Composable
internal fun LatexHost(ui: LatexUi, vm: EditorViewModel, tool: ToolState, paperColor: Int, page: Int, area: () -> RectF) {
    if (ui.typing) LatexDialog(
        "", tool.textSize, tool.textColor, paperColor,
        onSave = { code, size, _ -> vm.addLatex(page, area(), code, size, tool.textColor) },
        onDismiss = { ui.typing = false },
    )
    val ink = ui.ink ?: return
    var code by remember(ink) { mutableStateOf<String?>(null) }
    val color = ink.first().color or 0xFF000000.toInt()
    val result = code
    if (result == null) LatexConversion(ink, onResult = { code = it }, onDismiss = { ui.ink = null })
    else LatexDialog(
        result, tool.textSize, color, paperColor,
        onSave = { c, size, replace -> vm.convertLatex(ink.mapTo(HashSet()) { it.id }, c, size, color, replace) },
        onDismiss = { ui.ink = null }, canReplace = true,
    )
}
