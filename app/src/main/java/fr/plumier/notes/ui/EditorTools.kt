@file:OptIn(ExperimentalLayoutApi::class)
@file:Suppress("DEPRECATION")

package fr.plumier.notes.ui

import fr.plumier.notes.text.Calc
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.material3.SuggestionChip
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.FormatAlignRight
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import fr.plumier.notes.R
import fr.plumier.notes.editor.EditorViewModel
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.editor.TextSpec
import fr.plumier.notes.editor.ToolState
import fr.plumier.notes.model.AlignKind
import fr.plumier.notes.model.FontKind
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.geometry.isAxes
import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.model.isInk
import fr.plumier.notes.model.isPen
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

internal val inkPalette = listOf(
    0xFF1B1B1F, 0xFF6B7280, 0xFF1D4ED8, 0xFF0EA5E9, 0xFF15803D,
    0xFFFACC15, 0xFFEA580C, 0xFFDC2626, 0xFFDB2777, 0xFF7C3AED, 0xFFFFFFFF,
).map { it.toInt() }


private fun sameRgb(a: Int, b: Int) = (a xor b) and 0xFFFFFF == 0

private fun fontFamily(f: FontKind) = when (f) {
    FontKind.SANS -> FontFamily.SansSerif
    FontKind.SERIF -> FontFamily.Serif
    FontKind.MONO -> FontFamily.Monospace
    FontKind.HAND -> FontFamily.Cursive
}

private fun fontName(f: FontKind) = when (f) {
    FontKind.SANS -> R.string.editor_font_sans
    FontKind.SERIF -> R.string.editor_font_serif
    FontKind.MONO -> R.string.editor_font_mono
    FontKind.HAND -> R.string.editor_font_hand
}

internal fun shapeIcon(k: ShapeKind) = when (k) {
    ShapeKind.FREE -> R.drawable.ic_shape_free
    ShapeKind.ARC -> R.drawable.ic_shape_arc
    ShapeKind.PENTAGON -> R.drawable.ic_shape_pentagon
    ShapeKind.LINE -> R.drawable.ic_shape_line
    ShapeKind.ARROW -> R.drawable.ic_shape_arrow
    ShapeKind.RECT -> R.drawable.ic_shape_rect
    ShapeKind.ELLIPSE -> R.drawable.ic_shape_ellipse
    ShapeKind.TRIANGLE -> R.drawable.ic_shape_triangle
    ShapeKind.DIAMOND -> R.drawable.ic_shape_diamond
    ShapeKind.AXES_XY -> R.drawable.ic_shape_axes_xy
    ShapeKind.AXES_XYZ -> R.drawable.ic_shape_axes_xyz
}

internal fun shapeName(k: ShapeKind) = when (k) {
    ShapeKind.FREE -> R.string.panel_shape_free
    ShapeKind.ARC -> R.string.panel_shape_arc
    ShapeKind.PENTAGON -> R.string.panel_shape_pentagon
    ShapeKind.LINE -> R.string.shape_line
    ShapeKind.ARROW -> R.string.shape_arrow
    ShapeKind.RECT -> R.string.shape_rect
    ShapeKind.ELLIPSE -> R.string.shape_ellipse
    ShapeKind.TRIANGLE -> R.string.shape_triangle
    ShapeKind.DIAMOND -> R.string.shape_diamond
    ShapeKind.AXES_XY -> R.string.shape_axes_xy
    ShapeKind.AXES_XYZ -> R.string.shape_axes_xyz
}

private fun alignName(a: AlignKind) = when (a) {
    AlignKind.LEFT -> R.string.editor_align_left
    AlignKind.CENTER -> R.string.editor_align_center
    AlignKind.RIGHT -> R.string.editor_align_right
}

private fun alignIcon(a: AlignKind) = when (a) {
    AlignKind.LEFT -> Icons.Filled.FormatAlignLeft
    AlignKind.CENTER -> Icons.Filled.FormatAlignCenter
    AlignKind.RIGHT -> Icons.Filled.FormatAlignRight
}

private fun textAlign(a: AlignKind) = when (a) {
    AlignKind.LEFT -> TextAlign.Start
    AlignKind.CENTER -> TextAlign.Center
    AlignKind.RIGHT -> TextAlign.End
}

/** Pastille flottante au-dessus du canevas ; son contenu défile s'il ne tient pas. */
@Composable
internal fun Pill(content: @Composable RowScope.() -> Unit) {
    Surface(
        // l'écouteur vide empêche les touches de traverser la pastille jusqu'au canevas
        Modifier.pointerInput(Unit) {},
        shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically, content = content,
        )
    }
}

/** Réglages rapides de l'outil courant. */
@Composable
internal fun ToolPill(
    tool: ToolState, settings: Settings, paperColor: Int,
    vm: EditorViewModel, onLatex: () -> Unit, onClearPage: () -> Unit,
) {
    var picker by remember { mutableStateOf(false) }
    // sélecteur ouvert depuis le panneau des formes : null fermé, vrai pour le fond
    var picking by remember { mutableStateOf<Boolean?>(null) }
    val t = tool.tool
    val colors: @Composable () -> Unit = {
        inkPalette.forEachIndexed { i, c ->
            Swatch(c, stringResource(R.string.editor_color, i + 1), sameRgb(tool.color, c)) { vm.selectColor(c) }
        }
        tool.customColors.forEachIndexed { i, c ->
            Swatch(c, stringResource(R.string.editor_custom_color_n, i + 1), sameRgb(tool.color, c)) { vm.selectColor(c) }
        }
        CustomColorButton { picker = true }
    }
    // clé : chaque outil repart du début de sa pastille (les stylos la partagent, le panneau reste ouvert)
    key(if (t.isInk) null else t) {
        Pill {
            when {
                t.isInk -> {
                    PenKinds(tool, settings, paperColor, vm)
                    BarDivider()
                    WidthPresets(tool, vm::setWidth)
                    if (t != ToolKind.HIGHLIGHTER) LineStyleButton(tool.line, vm::setLine, tool.dash, vm::setDash)
                    BarDivider()
                    colors()
                }
                t == ToolKind.SHAPE -> {
                    ShapeKind.entries.forEach { k ->
                        PillChoice(tool.shapeKind == k, stringResource(shapeName(k)), { vm.setShape(k) }) {
                            Icon(painterResource(shapeIcon(k)), null)
                        }
                    }
                    BarDivider()
                    WidthPresets(tool, vm::setWidth)
                    if (!tool.shapeKind.isAxes) LineStyleButton(tool.line, vm::setLine, tool.dash, vm::setDash) // repères toujours en continu
                    PanelButton(R.string.panel_shape_settings) { close ->
                        ShapePanel(
                            tool.shapeKind, tool.widthDp, tool.color, tool.shapeFill, tool.line, tool.recentColors, tool.customColors,
                            onKind = vm::setShape, onWidth = vm::setWidth, onColor = vm::setInkColor, onFill = vm::setShapeFill,
                            onLine = vm::setLine, dash = tool.dash, onDash = vm::setDash, onCustomColor = { close(); picking = false }, onCustomFill = { close(); picking = true },
                        )
                    }
                    BarDivider()
                    colors()
                }
                t == ToolKind.ERASER -> EraserOptions(
                    tool.partialErase, tool.eraserRadius, tool.eraseKinds, tool.eraserAutoReturn,
                    onPartial = { vm.setEraser(partial = it) }, onRadius = { vm.setEraser(radius = it) },
                    onKinds = { vm.setEraser(kinds = it) },
                    onAutoReturn = { vm.setEraser(autoReturn = it) }, onClearPage = onClearPage,
                )
                t == ToolKind.TEXT -> {
                    FilterChip(!tool.comment, { vm.setTextDefaults(comment = false) }, { Text(stringResource(R.string.editor_mode_box)) })
                    Spacer(Modifier.width(8.dp))
                    FilterChip(tool.comment, { vm.setTextDefaults(comment = true) }, { Text(stringResource(R.string.editor_mode_comment)) })
                    IconButton(onClick = onLatex) { Icon(Icons.Filled.Functions, stringResource(R.string.latex_equation)) }
                    if (!tool.comment) {
                        TextSettingsButton(tool, vm)
                        BarDivider()
                        colors()
                    }
                }
            }
        }
    }
    if (picker) ColorPickerDialog(tool.color, { vm.addCustomColor(it); vm.selectColor(it) }) { picker = false }
    picking?.let { forFill -> PanelColorPicker(forFill, tool, vm) { picking = null } }
}

/** Sélecteur ouvert depuis un panneau : le fond reste translucide, le trait garde son opacité. */
@Composable
internal fun PanelColorPicker(forFill: Boolean, tool: ToolState, vm: EditorViewModel, onDismiss: () -> Unit) =
    ColorPickerDialog(
        (if (forFill) tool.shapeFill else null) ?: tool.color,
        { c ->
            vm.addCustomColor(c)
            if (forFill) vm.setShapeFill((c and 0xFFFFFF) or 0x55000000) else vm.setInkColor((c and 0xFFFFFF) or (tool.color and 0xFF000000.toInt()))
        },
        onDismiss,
    )

/** Bouton réglages d'une pastille : ouvre [content] dans un panneau sombre, le même que celui de la barre simple. */
@Composable
private fun PanelButton(label: Int, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.Tune, stringResource(label)) }
        if (open) ToolPanel({ open = false }) { content { open = false } }
    }
}

@Composable
private fun BarDivider() = VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))

/** Choix d'une pastille : l'actif sur fond primaryContainer. */
@Composable
private fun PillChoice(selected: Boolean, label: String, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .background(if (selected) scheme.primaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant) { content() }
    }
}

/** Plume, bille, crayon, surligneur. Toucher à nouveau l'actif ouvre le panneau du stylo. */
@Composable
private fun PenKinds(tool: ToolState, settings: Settings, paperColor: Int, vm: EditorViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row {
            listOf(
                ToolKind.PEN to R.string.editor_pen_pen, ToolKind.BALLPOINT to R.string.editor_pen_ballpoint,
                ToolKind.PENCIL to R.string.editor_pen_pencil, ToolKind.HIGHLIGHTER to R.string.tool_highlighter,
            ).forEach { (kind, name) ->
                val selected = tool.tool == kind
                PillChoice(selected, stringResource(name), { if (selected) open = true else vm.selectTool(kind) }) {
                    Icon(penIcon(kind), null)
                    if (selected) Icon(Icons.Filled.ArrowDropDown, null, Modifier.align(Alignment.BottomCenter).size(16.dp))
                }
            }
        }
        PenPanel(open, { open = false }, tool, settings, paperColor, vm)
    }
}

@Composable
internal fun penIcon(kind: ToolKind): Painter = when (kind) {
    ToolKind.PEN -> painterResource(R.drawable.ic_pen_nib)
    ToolKind.BALLPOINT -> painterResource(R.drawable.ic_pen_ball)
    ToolKind.HIGHLIGHTER -> rememberVectorPainter(Icons.Filled.BorderColor)
    else -> rememberVectorPainter(Icons.Filled.Edit)
}

/** Trois épaisseurs toutes prêtes ; la valeur exacte se règle dans le panneau du stylo. */
@Composable
private fun WidthPresets(tool: ToolState, onWidth: (Float) -> Unit) {
    val highlighter = tool.tool == ToolKind.HIGHLIGHTER
    val values = if (highlighter) listOf(10f, 16f, 26f) else listOf(1.5f, 3f, 6f)
    values.forEachIndexed { i, w ->
        PillChoice(abs(tool.widthDp - w) < 0.05f, stringResource(R.string.editor_width_preset, "%.1f".format(w)), { onWidth(w) }) {
            Box(Modifier.width(24.dp).height(listOf(2.dp, 4.dp, 7.dp)[i]).background(LocalContentColor.current, CircleShape))
        }
    }
}

@Composable
private fun LineStyleButton(line: LineStyle, onLine: (LineStyle) -> Unit, dash: Dash, onDash: (Dash) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(R.string.editor_line_style_value, stringResource(lineName(line)))
    Box {
        IconButton(onClick = { open = true }) { Icon(painterResource(R.drawable.ic_line_styles), label) }
        DropdownMenu(open, { open = false }) {
            LineStyle.entries.forEach { l ->
                DropdownMenuItem(
                    text = { Text(stringResource(lineName(l))) },
                    leadingIcon = { LinePreview(l, LocalContentColor.current, Modifier.size(48.dp, 24.dp)) },
                    trailingIcon = { RadioButton(line == l, null) },
                    // le menu reste ouvert quand le style a des réglages
                    onClick = { open = l != LineStyle.SOLID; onLine(l) },
                )
            }
            Column(Modifier.width(280.dp).padding(horizontal = 16.dp)) { DashOptions(line, dash, onDash) }
        }
    }
}

@Composable
private fun TextSettingsButton(tool: ToolState, vm: EditorViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.Tune, stringResource(R.string.editor_text_settings)) }
        DropdownMenu(open, { open = false }) {
            Column(Modifier.width(260.dp).padding(horizontal = 16.dp, vertical = 8.dp)) {
                TextControls(
                    tool.textSize, tool.textFont, tool.textAlign,
                    { vm.setTextDefaults(size = it) }, { vm.setTextDefaults(font = it) }, { vm.setTextDefaults(align = it) },
                )
            }
        }
    }
}

@Composable
internal fun Swatch(color: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(if (selected) 34.dp else 26.dp).clip(CircleShape).background(Color(color or 0xFF000000.toInt()))
                .border(
                    if (selected) 3.dp else 1.dp,
                    // outline et non outlineVariant : le blanc doit se détacher d'un fond clair
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    CircleShape,
                )
        )
    }
}

@Composable
private fun CustomColorButton(onClick: () -> Unit) {
    val label = stringResource(R.string.editor_custom_color)
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(
                Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))
            ),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Add, null, Modifier.size(16.dp), tint = Color.White) }
    }
}

@Composable
internal fun ColorPickerDialog(initial: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var h by remember { mutableFloatStateOf(start[0]) }
    var s by remember { mutableFloatStateOf(start[1]) }
    var v by remember { mutableFloatStateOf(start[2]) }
    val color = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))
    val shape = RoundedCornerShape(12.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_custom_color)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(48.dp).clip(shape).background(Color(color)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape))
                Text(stringResource(R.string.editor_hue), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
                Slider(h, { h = it }, valueRange = 0f..360f)
                Text(stringResource(R.string.editor_saturation), style = MaterialTheme.typography.labelMedium)
                Slider(s, { s = it })
                Text(stringResource(R.string.editor_brightness), style = MaterialTheme.typography.labelMedium)
                Slider(v, { v = it })
            }
        },
        confirmButton = { TextButton(onClick = { onPick(color); onDismiss() }) { Text(stringResource(R.string.editor_add)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

/** Police, taille et alignement : mêmes réglages dans les options de l'outil et dans la boîte de texte. */
@Composable
private fun TextControls(
    size: Float, font: FontKind, align: AlignKind,
    onSize: (Float) -> Unit, onFont: (FontKind) -> Unit, onAlign: (AlignKind) -> Unit,
) {
    Column {
        Text(stringResource(R.string.editor_font), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FontKind.entries.forEach { f ->
                FilterChip(font == f, { onFont(f) }, { Text(stringResource(fontName(f)), fontFamily = fontFamily(f)) })
            }
        }
        Text(stringResource(R.string.editor_text_size, size.roundToInt()), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
        Slider(size, onSize, valueRange = 10f..96f)
        Row {
            AlignKind.entries.forEach { a ->
                IconToggleButton(align == a, { onAlign(a) }) { Icon(alignIcon(a), stringResource(alignName(a))) }
            }
        }
    }
}

/** Où et quoi éditer : [existing] null = nouveau bloc posé en ([x], [y]). */
internal class TextTarget(val pageId: Long, val x: Float, val y: Float, val existing: TextItem?)

@Composable
internal fun TextDialog(
    target: TextTarget, paperColor: Int, defaults: ToolState, onSave: (TextSpec) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit,
    calc: Boolean = true,
) {
    val ex = target.existing
    var field by remember { mutableStateOf((ex?.text ?: "").let { TextFieldValue(it, TextRange(it.length)) }) }
    val text = field.text
    var size by remember { mutableFloatStateOf(ex?.size ?: defaults.textSize) }
    var color by remember { mutableIntStateOf(ex?.color ?: defaults.textColor) }
    var font by remember { mutableStateOf(ex?.font ?: defaults.textFont) }
    var align by remember { mutableStateOf(ex?.align ?: defaults.textAlign) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        delay(100) // le champ doit être posé avant de prendre le focus
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        // sans cela, le clavier recouvre les boutons du bas
        modifier = Modifier.imePadding(), properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.editor_text_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    field, { field = it }, Modifier.fillMaxWidth().focusRequester(focus), minLines = 3, maxLines = 8,
                    placeholder = { Text(stringResource(R.string.editor_text_hint)) },
                    textStyle = TextStyle(
                        fontSize = (size * 0.6f).coerceIn(14f, 32f).sp, fontFamily = fontFamily(font),
                        color = Color(color), textAlign = textAlign(align),
                    ),
                    // le champ prend la couleur de la page : l'encre y est aussi lisible que sur le papier, même en mode sombre
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color(paperColor), unfocusedContainerColor = Color(paperColor), cursorColor = Color(color),
                        focusedPlaceholderColor = Color.Gray, unfocusedPlaceholderColor = Color.Gray,
                    ),
                )
                // calcul sur la ligne du curseur, terminé par « = »
                val answer = remember(calc, field) {
                    if (calc && field.selection.collapsed) Calc.answer(text.substring(0, field.selection.start).substringAfterLast('\n')) else null
                }
                if (answer != null) SuggestionChip(
                    onClick = {
                        val result = answer.result
                        val at = field.selection.start
                        val add = if (text.substring(0, at).endsWith(' ')) result else " $result"
                        field = TextFieldValue(text.substring(0, at) + add + text.substring(at), TextRange(at + add.length))
                    },
                    // montre aussi ce qui a été compris
                    label = { Text("${answer.expression} ${answer.result}") },
                )
                TextControls(size, font, align, { size = it }, { font = it }, { align = it })
                Text(stringResource(R.string.editor_text_color), style = MaterialTheme.typography.labelLarge)
                FlowRow {
                    (inkPalette + defaults.customColors).forEachIndexed { i, c ->
                        Swatch(c, stringResource(R.string.editor_color, i + 1), sameRgb(color, c)) { color = c or 0xFF000000.toInt() }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(TextSpec(text, size, color, font, align)); onDismiss() }) { Text(stringResource(R.string.editor_save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(
                    onClick = { onDelete(); onDismiss() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.editor_delete)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
            }
        },
    )
}

/** Commentaire replié : un simple champ de texte. [existing] null = nouveau commentaire. */
@Composable
internal fun CommentDialog(
    existing: TextItem?, onSave: (String) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit,
    onClosed: ((Boolean, String) -> Unit)? = null,
) {
    var text by remember { mutableStateOf(existing?.text ?: "") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        delay(100) // le champ doit être posé avant de prendre le focus
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(), properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.editor_comment_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), minLines = 3, maxLines = 8,
                    placeholder = { Text(stringResource(R.string.editor_comment_hint)) },
                )
                if (existing != null && onClosed != null) TextButton(
                    onClick = { onClosed(!existing.closed, text); onDismiss() }, Modifier.heightIn(min = 48.dp), enabled = text.isNotBlank(),
                ) { Text(stringResource(if (existing.closed) R.string.editor_comment_reopen else R.string.editor_comment_close)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text); onDismiss() }, enabled = text.isNotBlank()) { Text(stringResource(R.string.editor_save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(
                    onClick = { onDelete(); onDismiss() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.editor_delete)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
            }
        },
    )
}
