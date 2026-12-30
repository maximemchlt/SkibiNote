package fr.plumier.notes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.data.PageTemplate
import fr.plumier.notes.model.PAGE_H
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import kotlin.math.abs
import kotlin.math.roundToInt

/** Format en points PDF, en portrait. [ratio] = hauteur / largeur ; celui de l'A4 vaut PAGE_H / PAGE_W pour retrouver exactement les anciennes pages. */
enum class PageFormat(val wPt: Float, val hPt: Float, val ratio: Float = hPt / wPt) {
    A4(595f, 842f, PAGE_H / PAGE_W),
    A5(420f, 595f),
    LETTER(612f, 792f),
    SQUARE(595f, 595f),
    SCREEN(595f, 595f * 16f / 9f),
}

fun PageFormat.heightFor(landscape: Boolean): Float = when {
    landscape -> PAGE_W / ratio
    this == PageFormat.A4 -> PAGE_H
    else -> PAGE_W * ratio
}

fun PageFormat.styleFor(base: PageStyle, landscape: Boolean): PageStyle =
    base.copy(h = heightFor(landscape), wPt = if (landscape) hPt else wPt)

/** Format et orientation (true = paysage) d'un style ; null si le format n'est pas l'un de la liste (PDF importé, par exemple). */
fun detectFormat(s: PageStyle): Pair<PageFormat, Boolean>? {
    fun near(a: Float, b: Float) = abs(a - b) < 2f
    for (f in PageFormat.entries) {
        if (near(s.h, f.heightFor(false)) && near(s.wPt, f.wPt)) return f to false
        if (near(s.h, f.heightFor(true)) && near(s.wPt, f.hPt)) return f to true
    }
    return null
}

/** Échange portrait et paysage d'un format quelconque. */
fun flipOrientation(s: PageStyle): PageStyle = s.copy(h = PAGE_W * PAGE_W / s.h, wPt = s.wPt * s.h / PAGE_W)

@StringRes
fun formatLabel(f: PageFormat?): Int = when (f) {
    PageFormat.A4 -> R.string.style_format_a4
    PageFormat.A5 -> R.string.style_format_a5
    PageFormat.LETTER -> R.string.style_format_letter
    PageFormat.SQUARE -> R.string.style_format_square
    PageFormat.SCREEN -> R.string.style_format_screen
    null -> R.string.style_format_custom
}

@StringRes
fun paperLabel(p: Paper): Int = when (p) {
    Paper.BLANK -> R.string.library_paper_blank
    Paper.LINED -> R.string.library_paper_lined
    Paper.GRID -> R.string.library_paper_grid
    Paper.DOTS -> R.string.library_paper_dots
    Paper.CORNELL -> R.string.library_paper_cornell
    Paper.MUSIC -> R.string.library_paper_music
    Paper.PLANNER -> R.string.library_paper_planner
}

/** Dans l'ordre de style_color_names. */
private val paperColors = listOf(0xFFFFFDF7, 0xFFFFFFFF, 0xFFF1F3F4, 0xFFFFF8DC, 0xFFEAF5EA, 0xFFEAF2FB, 0xFFFCEEF0, 0xFF1F2423).map { it.toInt() }

private val spacedPapers = setOf(Paper.LINED, Paper.GRID, Paper.DOTS, Paper.CORNELL)

/**
 * Choix du papier, de sa couleur, du format, des lignes, du fond et des modèles. Ne défile pas : à placer dans un parent qui défile.
 * [onStyle] reçoit un style complet ; un curseur ne l'appelle qu'au relâchement.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageStylePicker(
    style: PageStyle,
    onStyle: (PageStyle) -> Unit,
    templates: List<PageTemplate>,
    onSaveTemplate: (String) -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onPickBackground: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val detected = detectFormat(style)
    val landscape = detected?.second ?: (style.h < PAGE_W)
    var saving by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<String?>(null) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(R.string.style_paper)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Paper.entries.forEach { p ->
                FilterChip(selected = p == style.paper, onClick = { onStyle(style.copy(paper = p)) }, label = { Text(stringResource(paperLabel(p))) })
            }
        }

        Label(R.string.style_color)
        val names = stringArrayResource(R.array.style_color_names)
        FlowRow {
            paperColors.forEachIndexed { i, c ->
                val selected = c == style.color
                Box(
                    Modifier.size(48.dp)
                        .semantics { contentDescription = names[i] }
                        .selectable(selected = selected, onClick = { onStyle(style.copy(color = c)) }, role = Role.RadioButton),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(Color(c))
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Filled.Check, null, tint = if (Color(c).luminance() > 0.5f) Color.Black else Color.White)
                    }
                }
            }
        }

        // Changer le format d'une page de PDF déformerait le PDF
        if (!style.isPdf) {
            Label(R.string.style_format)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PageFormat.entries.forEach { f ->
                    FilterChip(
                        selected = detected?.first == f,
                        onClick = { onStyle(f.styleFor(style, landscape)) },
                        label = { Text(stringResource(formatLabel(f))) },
                    )
                }
                if (detected == null) FilterChip(selected = true, onClick = {}, label = { Text(stringResource(formatLabel(null))) })
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to R.string.style_portrait, true to R.string.style_landscape).forEach { (l, label) ->
                    FilterChip(
                        selected = landscape == l,
                        onClick = { if (landscape != l) onStyle(detected?.let { (f, ls) -> f.styleFor(style, !ls) } ?: flipOrientation(style)) },
                        label = { Text(stringResource(label)) },
                    )
                }
            }
        }

        if (style.paper in spacedPapers) {
            StyleSlider(R.string.style_spacing, style.spacing.coerceIn(16f, 64f), 16f..64f) { onStyle(style.copy(spacing = it)) }
        }

        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.style_margin_switch), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Switch(checked = style.margin > 0f, onCheckedChange = { onStyle(style.copy(margin = if (it) 120f else 0f)) })
        }
        if (style.margin > 0f) {
            StyleSlider(R.string.style_margin, style.margin.coerceIn(40f, 240f), 40f..240f) { onStyle(style.copy(margin = it)) }
        }

        Label(R.string.style_background)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onPickBackground) { Text(stringResource(R.string.style_pick_image)) }
            if (style.bg != null && !style.isPdf) {
                TextButton(onClick = { onStyle(style.copy(bg = null, bgIndex = -1)) }) { Text(stringResource(R.string.style_remove_image)) }
            }
        }

        Label(R.string.style_templates)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            templates.forEach { t ->
                // bouton séparé de la pastille : une vraie cible de 48 dp, annoncée comme un bouton
                Row(verticalAlignment = Alignment.CenterVertically) {
                    InputChip(selected = false, onClick = { onStyle(t.style) }, label = { Text(t.name) })
                    IconButton(onClick = { toDelete = t.name }) {
                        Icon(Icons.Filled.Close, stringResource(R.string.style_delete_template, t.name), Modifier.size(InputChipDefaults.IconSize))
                    }
                }
            }
        }
        OutlinedButton(onClick = { saving = true }) { Text(stringResource(R.string.style_save_template)) }
    }

    if (saving) {
        SaveTemplateDialog(templates.map { it.name }.toSet(), onDismiss = { saving = false }) { onSaveTemplate(it); saving = false }
    }
    toDelete?.let { name ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(R.string.style_delete_title, name)) },
            confirmButton = {
                TextButton(onClick = { onDeleteTemplate(name); toDelete = null }) { Text(stringResource(R.string.library_delete)) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(stringResource(R.string.library_cancel)) } },
        )
    }
}

@Composable
private fun Label(@StringRes id: Int) = Text(stringResource(id), style = MaterialTheme.typography.labelLarge)

/** Valeur affichée en direct ; le style n'est modifié (donc un seul pas d'annulation) qu'au relâchement. */
@Composable
private fun StyleSlider(@StringRes label: Int, value: Float, range: ClosedFloatingPointRange<Float>, onDone: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Column {
        Text(stringResource(label, v.roundToInt()), style = MaterialTheme.typography.labelLarge)
        Slider(value = v, onValueChange = { v = it }, valueRange = range, onValueChangeFinished = { onDone(v) })
    }
}

@Composable
private fun SaveTemplateDialog(existing: Set<String>, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var replace by remember { mutableStateOf(false) }
    val clean = name.trim()
    if (replace) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.style_replace_title, clean)) },
            confirmButton = { TextButton(onClick = { onSave(clean) }) { Text(stringResource(R.string.style_replace)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.style_save_template)) },
            text = {
                OutlinedTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    label = { Text(stringResource(R.string.style_template_name)) },
                )
            },
            confirmButton = {
                TextButton(enabled = clean.isNotEmpty(), onClick = { if (clean in existing) replace = true else onSave(clean) }) {
                    Text(stringResource(R.string.library_save))
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
        )
    }
}
