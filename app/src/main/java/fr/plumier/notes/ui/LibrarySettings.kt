package fr.plumier.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import kotlin.math.roundToInt

/** Curseur et tailles : la valeur reste locale pendant le glissement, l'activité n'est recréée qu'au relâchement. */
@Composable
internal fun UiScaleSetting() {
    val activity = LocalContext.current.findActivity()
    // suit l'échelle : une configuration appliquée déplace aussi le curseur
    var shown by remember(UiScale.percent) { mutableIntStateOf(UiScale.percent) }
    Text(stringResource(R.string.ui_scale_label, shown), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
    Slider(
        value = shown.toFloat(),
        onValueChange = { shown = cleanScale(it.roundToInt()) },
        onValueChangeFinished = { if (activity != null && shown != UiScale.percent) UiScale.set(activity, shown) },
        valueRange = 80f..140f,
        steps = 11,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(85 to R.string.ui_size_compact, 100 to R.string.ui_size_normal, 115 to R.string.ui_size_large, 130 to R.string.ui_size_xlarge)
            .forEach { (value, label) ->
                FilterChip(shown == value, {
                    shown = value
                    if (activity != null && value != UiScale.percent) UiScale.set(activity, value)
                }, { Text(stringResource(label)) })
            }
    }
    Text(
        stringResource(R.string.ui_scale_help),
        Modifier.padding(top = 4.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Thème clair, sombre ou du système ; même choix que dans les réglages de l'éditeur. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeChoice() {
    val context = LocalContext.current
    Text(stringResource(R.string.setting_theme), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeMode.entries.forEach { m ->
            FilterChip(ThemeSetting.mode == m, { ThemeSetting.set(context, m) }, {
                Text(stringResource(when (m) {
                    ThemeMode.SYSTEM -> R.string.theme_system
                    ThemeMode.LIGHT -> R.string.theme_light
                    ThemeMode.DARK -> R.string.theme_dark
                }))
            })
        }
    }
    Text(stringResource(R.string.setting_accent), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
    var picking by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(AccentColor.GREEN, AccentColor.VIOLET).forEach { a ->
            FilterChip(ThemeSetting.accent == a, { ThemeSetting.setAccent(context, a) }, {
                Text(stringResource(if (a == AccentColor.GREEN) R.string.accent_green else R.string.accent_violet))
            })
        }
        // la pastille montre la couleur choisie ; toucher la puce rouvre le choix
        FilterChip(
            selected = ThemeSetting.accent == AccentColor.CUSTOM,
            onClick = { picking = true },
            label = { Text(stringResource(R.string.accent_custom)) },
            leadingIcon = {
                Box(Modifier.size(16.dp).clip(CircleShape).background(Color(ThemeSetting.custom)))
            },
        )
    }
    if (picking) ColorPickerDialog(ThemeSetting.custom, { ThemeSetting.setCustom(context, it) }) { picking = false }
    Text(stringResource(R.string.accent_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun LibrarySettingsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.settings)) },
        text = {
            // les groupes se séparent par l'espace
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                ProfilesSection()
                Column { UiScaleSetting() }
                Column { ThemeChoice() }
            }
        },
    )
}

@Composable
internal fun LibraryHelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.help_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                listOf(
                    R.string.help_folder, R.string.help_drag, R.string.help_select, R.string.help_favorite, R.string.help_sort,
                    R.string.help_search, R.string.help_trash, R.string.help_backup, R.string.help_size,
                ).forEach {
                    Text(stringResource(it))
                }
            }
        },
    )
}
