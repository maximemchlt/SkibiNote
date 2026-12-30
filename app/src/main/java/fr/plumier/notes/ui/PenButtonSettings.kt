package fr.plumier.notes.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.model.PenAction

private fun actionName(a: PenAction) = when (a) {
    PenAction.NONE -> R.string.pen_action_none
    PenAction.ERASER -> R.string.pen_action_eraser
    PenAction.LAST_TOOL -> R.string.pen_action_last_tool
    PenAction.HIGHLIGHTER -> R.string.pen_action_highlighter
    PenAction.LASSO -> R.string.pen_action_lasso
    PenAction.SHAPE -> R.string.pen_action_shape
    PenAction.NEXT_COLOR -> R.string.pen_action_next_color
    PenAction.UNDO -> R.string.undo
    PenAction.REDO -> R.string.redo
    PenAction.FLOATING_BAR -> R.string.pen_action_floating_bar
    PenAction.READ_ONLY -> R.string.pen_action_read_only
}

/** Les deux boutons du stylet : mêmes menus dans les réglages et dans le panneau du stylo. */
@Composable
internal fun PenButtonSettings(s: Settings, onChange: (Settings) -> Unit) {
    ActionMenu(R.string.pen_button_lower, s.lowerButton) { onChange(s.copy(lowerButton = it)) }
    ActionMenu(R.string.pen_button_upper, s.upperButton) { onChange(s.copy(upperButton = it)) }
}

@Composable
private fun ActionMenu(label: Int, value: PenAction, onPick: (PenAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
        Box {
            OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(actionName(value)), Modifier.weight(1f))
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }) {
                PenAction.entries.forEach { a ->
                    DropdownMenuItem(
                        text = { Text(stringResource(actionName(a))) },
                        trailingIcon = { RadioButton(a == value, null) },
                        onClick = { open = false; onPick(a) },
                    )
                }
            }
        }
    }
}
