package fr.plumier.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.model.ItemKind
import kotlin.math.roundToInt

/** Réglages de la gomme, à placer dans une [Pill] : type, options, jauge de taille. */
@Composable
internal fun EraserOptions(
    partial: Boolean, radius: Float, eraseKinds: Set<ItemKind>, autoReturn: Boolean,
    onPartial: (Boolean) -> Unit, onRadius: (Float) -> Unit, onKinds: (Set<ItemKind>) -> Unit, onAutoReturn: (Boolean) -> Unit,
    onClearPage: () -> Unit,
) {
    var kinds by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { kinds = true }, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Row(Modifier.heightIn(min = 44.dp).padding(start = 12.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(if (partial) R.drawable.ic_eraser else R.drawable.ic_eraser_stroke), null, Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (partial) R.string.eraser_standard_short else R.string.eraser_stroke_short), style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Filled.ArrowDropDown, stringResource(R.string.eraser_kind))
            }
        }
        DropdownMenu(kinds, { kinds = false }, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.width(300.dp).padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.eraser_kind), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
                Row(Modifier.padding(vertical = 12.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    KindCard(partial, R.drawable.ic_eraser, R.string.eraser_standard, Modifier.weight(1f)) { onPartial(true) }
                    KindCard(!partial, R.drawable.ic_eraser_stroke, R.string.eraser_stroke, Modifier.weight(1f)) { onPartial(false) }
                }
                Text(
                    stringResource(if (partial) R.string.eraser_standard_help else R.string.eraser_stroke_help),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                )
            }
        }
    }
    Box {
        IconButton(onClick = { options = true }) { Icon(Icons.Filled.Tune, stringResource(R.string.eraser_options)) }
        DropdownMenu(options, { options = false }, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.width(300.dp).padding(horizontal = 16.dp, vertical = 4.dp)) {
                KindSwitches(listOf(ItemKind.INK, ItemKind.HIGHLIGHTER, ItemKind.SHAPE), eraseKinds, onKinds)
                OptionSwitch(R.string.eraser_auto_return, autoReturn, onAutoReturn)
                TextButton(onClick = { options = false; onClearPage() }, Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.eraser_clear_page), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    val size = stringResource(R.string.editor_erase_size, radius.roundToInt())
    Slider(radius, onRadius, Modifier.width(160.dp).padding(horizontal = 8.dp).semantics { contentDescription = size }, valueRange = 4f..40f)
    // largeur fixe : la jauge ne bouge pas quand le nombre passe à deux chiffres
    Text(stringResource(R.string.eraser_px, radius.roundToInt()), Modifier.width(48.dp), style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun KindCard(selected: Boolean, icon: Int, label: Int, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp))
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val ink = if (selected) scheme.onPrimaryContainer else scheme.onSurface
        Icon(painterResource(icon), null, Modifier.size(32.dp), tint = ink)
        Text(stringResource(label), color = ink, textAlign = TextAlign.Center)
    }
}

@Composable
private fun OptionSwitch(label: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, null)
    }
}
