package fr.plumier.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import fr.plumier.notes.R
import fr.plumier.notes.geometry.Instrument

private fun Instrument.icon() = when (this) {
    Instrument.RULER -> R.drawable.ic_ruler
    Instrument.SQUARE -> R.drawable.ic_set_square
    Instrument.PROTRACTOR -> R.drawable.ic_protractor
}

private fun Instrument.label() = when (this) {
    Instrument.RULER -> R.string.instrument_ruler
    Instrument.SQUARE -> R.string.instrument_square
    Instrument.PROTRACTOR -> R.string.instrument_protractor
}

/** Bouton de la barre : choisir ou ranger un instrument de géométrie. */
@Composable
internal fun InstrumentButton(current: Instrument?, onPick: (Instrument?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { open = true },
            modifier = (if (current != null) Modifier.background(LocalContentColor.current.copy(alpha = 0.2f), CircleShape) else Modifier)
                .semantics { selected = current != null },
        ) {
            Icon(painterResource((current ?: Instrument.RULER).icon()), stringResource(R.string.instrument_button))
        }
        DropdownMenu(open, { open = false }) {
            Instrument.entries.forEach { i ->
                DropdownMenuItem(
                    text = { Text(stringResource(i.label())) },
                    leadingIcon = { Icon(painterResource(i.icon()), null) },
                    trailingIcon = if (i == current) ({ Icon(Icons.Filled.Check, stringResource(R.string.instrument_active)) }) else null,
                    onClick = { open = false; onPick(i) },
                )
            }
            if (current != null) DropdownMenuItem(
                text = { Text(stringResource(R.string.instrument_remove)) },
                leadingIcon = { Icon(Icons.Filled.Close, null) },
                onClick = { open = false; onPick(null) },
            )
        }
    }
}
