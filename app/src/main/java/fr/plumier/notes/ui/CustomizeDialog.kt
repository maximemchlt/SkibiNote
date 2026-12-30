@file:OptIn(ExperimentalLayoutApi::class)

package fr.plumier.notes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import fr.plumier.notes.R
import fr.plumier.notes.editor.BarButton
import fr.plumier.notes.editor.ScrollSide
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.editor.centreTools
import fr.plumier.notes.editor.moved

@get:StringRes
internal val BarButton.label: Int
    get() = when (this) {
        BarButton.ERASER -> R.string.tool_eraser
        BarButton.LASSO -> R.string.tool_lasso
        BarButton.SHAPE -> R.string.tool_shape
        BarButton.PHOTO -> R.string.editor_insert_photo
        BarButton.TEXT -> R.string.tool_text
        BarButton.INSTRUMENT -> R.string.instrument_button
        BarButton.REDO -> R.string.redo
        BarButton.ASSISTANT -> R.string.ai_title
        BarButton.SEARCH -> R.string.view_search
        BarButton.PAGES -> R.string.view_pages
        BarButton.POPUP -> R.string.view_popup
        BarButton.UI -> R.string.view_ui_mode
        BarButton.DISPLAY -> R.string.view_display
        BarButton.SIDE -> R.string.view_side
        BarButton.ADD_PAGE -> R.string.editor_add_page
        BarButton.EXPORT -> R.string.export_title
    }

/** Tout ce qui change l'allure de l'éditeur : barres, boutons, défilement, apparence. */
@Composable
internal fun CustomizeDialog(s: Settings, onChange: (Settings) -> Unit, onDismiss: () -> Unit) {
    fun visible(b: BarButton, on: Boolean) = onChange(s.copy(hiddenButtons = if (on) s.hiddenButtons - b else s.hiddenButtons + b))
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(16.dp).widthIn(max = 640.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.customize_title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfilesSection(s)

                Section(R.string.customize_bars)
                Choice(R.string.customize_position, listOf(false to R.string.customize_top, true to R.string.customize_bottom), s.barBottom) {
                    onChange(s.copy(barBottom = it))
                }
                SwitchRow(stringResource(R.string.simplebar_setting), s.simpleBar) { onChange(s.copy(simpleBar = it)) }
                if (s.simpleBar) Choice(R.string.customize_color, listOf(false to R.string.customize_black, true to R.string.customize_themed), s.barThemed) {
                    onChange(s.copy(barThemed = it))
                }

                Section(R.string.customize_buttons)
                Text(stringResource(R.string.customize_hidden_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                s.toolOrder.forEachIndexed { i, b ->
                    key(b) {
                        val name = stringResource(b.label)
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f))
                            IconButton(onClick = { onChange(s.copy(toolOrder = s.toolOrder.moved(i, i - 1))) }, enabled = i > 0) {
                                Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.customize_up, name))
                            }
                            IconButton(onClick = { onChange(s.copy(toolOrder = s.toolOrder.moved(i, i + 1))) }, enabled = i < s.toolOrder.lastIndex) {
                                Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.customize_down, name))
                            }
                            Switch(b !in s.hiddenButtons, { visible(b, it) }, Modifier.semantics { contentDescription = name })
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // seulement les boutons que la barre choisie peut montrer ; les autres sont déjà dans son menu
                val absent = if (s.simpleBar) setOf(BarButton.EXPORT) else setOf(BarButton.POPUP, BarButton.UI, BarButton.DISPLAY)
                (BarButton.entries - centreTools.toSet() - absent).forEach { b ->
                    SwitchRow(stringResource(b.label), b !in s.hiddenButtons) { visible(b, it) }
                }

                Section(R.string.customize_scroll)
                Choice(
                    R.string.customize_handle,
                    listOf(ScrollSide.RIGHT to R.string.customize_right, ScrollSide.LEFT to R.string.customize_left, ScrollSide.OFF to R.string.customize_none),
                    s.scrollBar,
                ) { onChange(s.copy(scrollBar = it)) }
                SwitchRow(stringResource(R.string.customize_page_pill), s.pagePill) { onChange(s.copy(pagePill = it)) }
                SwitchRow(stringResource(R.string.customize_zoom_lock), s.zoomLocked) { onChange(s.copy(zoomLocked = it)) }

                Section(R.string.customize_look)
                ThemeChoice()
                UiScaleSetting()
            }
        },
    )
}

@Composable
private fun Section(@StringRes title: Int) {
    Text(stringResource(title), Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
}

/** Un choix parmi quelques puces. */
@Composable
private fun <T> Choice(@StringRes title: Int, options: List<Pair<T, Int>>, current: T, onPick: (T) -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) -> FilterChip(current == value, { onPick(value) }, { Text(stringResource(label)) }) }
    }
}
