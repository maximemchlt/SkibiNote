package fr.plumier.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.model.PageTint

/** Réglages d'affichage de l'éditeur, dans le panneau sombre des outils. Chaque changement est aussitôt appliqué. */
@Composable
internal fun ViewSettingsPanel(s: Settings, onChange: (Settings) -> Unit, onAll: () -> Unit, onDismiss: () -> Unit) {
    ToolPanel(onDismiss) {
        Text(stringResource(R.string.display_title), style = MaterialTheme.typography.labelLarge)
        Text(stringResource(R.string.display_scroll), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !s.horizontal && !s.twoPages, onClick = { onChange(s.copy(horizontal = false, twoPages = false)) },
                label = { Text(stringResource(R.string.display_scroll_vertical)) },
                leadingIcon = { Icon(Icons.Filled.ArrowDownward, null, Modifier.size(18.dp)) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
            FilterChip(
                selected = s.horizontal, onClick = { onChange(s.copy(horizontal = true, twoPages = false)) },
                label = { Text(stringResource(R.string.display_scroll_horizontal)) },
                leadingIcon = { Icon(Icons.Filled.ArrowForward, null, Modifier.size(18.dp)) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
        }
        FilterChip(
            selected = s.twoPages, onClick = { onChange(s.copy(horizontal = false, twoPages = !s.twoPages)) },
            label = { Text(stringResource(R.string.display_two_pages)) },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, null, Modifier.size(18.dp)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        )
        Text(stringResource(R.string.display_tint), style = MaterialTheme.typography.labelLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(
                PageTint.NONE to (R.string.display_tint_none to Color(0xFFFFFFFF)),
                PageTint.DARK to (R.string.display_tint_dark to Color(0xFF202124)),
                PageTint.GREY to (R.string.display_tint_grey to Color(0xFFC8C8C8)),
                PageTint.SEPIA to (R.string.display_tint_sepia to Color(0xFFF4E8CC)),
            ).forEach { (tint, named) ->
                val (name, swatch) = named
                TintSwatch(Modifier.weight(1f), stringResource(name), swatch, s.tint == tint) { onChange(s.copy(tint = tint)) }
            }
        }
        DisplaySwitch(stringResource(R.string.display_annotations), s.showAnnotations) { onChange(s.copy(showAnnotations = it)) }
        DisplaySwitch(stringResource(R.string.display_closed), s.showClosed) { onChange(s.copy(showClosed = it)) }
        DisplaySwitch(stringResource(R.string.display_align), s.alignObjects) { onChange(s.copy(alignObjects = it)) }
        DisplaySwitch(stringResource(R.string.setting_finger), s.fingerDraws) { onChange(s.copy(fingerDraws = it)) }
        DisplaySwitch(stringResource(R.string.display_shapes), s.recognizeShapes) { onChange(s.copy(recognizeShapes = it)) }
        DisplaySwitch(stringResource(R.string.calc_setting), s.calc) { onChange(s.copy(calc = it)) }
        TextButton(onAll, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.display_all_settings))
        }
    }
}

/** Pastille de couleur du document ; l'active a un contour clair. */
@Composable
private fun TintSwatch(modifier: Modifier, label: String, color: Color, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(36.dp).background(color, CircleShape)
                .border(if (selected) 3.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant, CircleShape),
        )
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** Interrupteur sur une ligne de 48 dp ; même forme que les lignes du panneau des outils. */
@Composable
private fun DisplaySwitch(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, true, Role.Switch, onChecked),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, null)
    }
}
