@file:OptIn(ExperimentalLayoutApi::class)

package fr.plumier.notes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import fr.plumier.notes.R
import fr.plumier.notes.editor.PenPreset
import fr.plumier.notes.geometry.isAxes
import fr.plumier.notes.model.ItemKind
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.ToolKind
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val PanelColor = Color(0xFF2A2A2A) // sombre comme la barre, dans les deux thèmes

/** Vrai si le panneau doit s'ouvrir au-dessus : moins de [wanted] px dessous et plus de place au-dessus. */
internal fun panelOpensAbove(spaceBelow: Int, spaceAbove: Int, wanted: Int, preferAbove: Boolean = false) =
    if (preferAbove) spaceAbove >= wanted || spaceAbove > spaceBelow else spaceBelow < wanted && spaceAbove > spaceBelow

/**
 * Panneau avec flèche sous son ancre (au-dessus si la place manque) : à placer dans le même Box que le bouton de l'outil.
 * Fermé en touchant dehors ou par retour.
 */
@Composable
internal fun ToolPanel(onDismiss: () -> Unit, preferAbove: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val margin = with(density) { 8.dp.roundToPx() }
    val arrowW = with(density) { 16.dp.roundToPx() }
    val arrowH = with(density) { 8.dp.roundToPx() }
    var arrowX by remember { mutableIntStateOf(0) }
    var room by remember { mutableIntStateOf(0) }
    var above by remember { mutableStateOf(false) }
    val wanted = with(density) { 240.dp.roundToPx() }
    val statusBar = WindowInsets.statusBars.getTop(density) // le panneau ne peut pas monter dessous
    val position = remember(margin, arrowW, arrowH, wanted, statusBar, preferAbove) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
            ): IntOffset {
                val center = (anchorBounds.left + anchorBounds.right) / 2
                val last = max(margin, windowSize.width - popupContentSize.width - margin)
                val x = (center - popupContentSize.width / 2).coerceIn(margin, last)
                arrowX = center - x - arrowW / 2
                val below = windowSize.height - anchorBounds.bottom - arrowH - margin
                val over = anchorBounds.top - arrowH - margin - statusBar
                above = panelOpensAbove(below, over, wanted, preferAbove)
                room = if (above) over else below
                return IntOffset(x, if (above) max(statusBar, anchorBounds.top - popupContentSize.height) else anchorBounds.bottom)
            }
        }
    }
    Popup(position, onDismiss, PopupProperties(focusable = true)) {
        MaterialTheme(colorScheme = colorsFor(dark = true).copy(surface = PanelColor)) {
            Column(Modifier.width(min(320, uiWidthDp() - 16).dp)) {
                if (!above) PanelArrow(arrowX, down = false)
                val maxHeight = if (room > 0) with(density) { room.toDp() }.coerceAtLeast(160.dp) else 480.dp
                Surface(
                    Modifier.fillMaxWidth().heightIn(max = maxHeight), shape = MaterialTheme.shapes.large,
                    color = PanelColor, contentColor = MaterialTheme.colorScheme.onSurface, shadowElevation = 8.dp,
                ) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
                    )
                }
                if (above) PanelArrow(arrowX, down = true)
            }
        }
    }
}

@Composable
private fun PanelArrow(x: Int, down: Boolean) {
    Canvas(Modifier.absoluteOffset { IntOffset(x, 0) }.size(16.dp, 8.dp)) {
        val base = if (down) 0f else size.height
        drawPath(Path().apply { moveTo(0f, base); lineTo(size.width / 2, size.height - base); lineTo(size.width, base); close() }, PanelColor)
    }
}

@Composable
internal fun EraserPanel(
    partial: Boolean, radius: Float, kinds: Set<ItemKind>, autoReturn: Boolean,
    onPartial: (Boolean) -> Unit, onRadius: (Float) -> Unit, onKinds: (Set<ItemKind>) -> Unit,
    onAutoReturn: (Boolean) -> Unit, onClearPage: () -> Unit,
) {
    val label = stringResource(R.string.panel_width)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Title(R.string.panel_width, Modifier.weight(1f))
        Text(stringResource(R.string.panel_px, radius.roundToInt()), style = MaterialTheme.typography.labelLarge.tnum)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(radius, onRadius, Modifier.weight(1f).semantics { contentDescription = label }, valueRange = 4f..40f)
        // témoin : grandit avec la gomme, dans une place fixe pour que la jauge ne bouge pas
        Box(Modifier.padding(start = 12.dp).size(56.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size((radius * 1.4f).dp).border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false to R.string.panel_erase_stroke, true to R.string.panel_erase_partial).forEach { (value, name) ->
            FilterChip(
                selected = partial == value, onClick = { onPartial(value) },
                label = { Text(stringResource(name), maxLines = 2) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
        }
    }
    OutlinedButton(onClearPage, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.panel_clear_page), color = MaterialTheme.colorScheme.error)
    }
    KindSwitches(listOf(ItemKind.INK, ItemKind.HIGHLIGHTER, ItemKind.SHAPE), kinds, onKinds)
    SwitchLine(R.string.panel_auto_return, autoReturn, onChecked = onAutoReturn)
}

@Composable
internal fun LassoPanel(kinds: Set<ItemKind>, onKinds: (Set<ItemKind>) -> Unit) =
    KindSwitches(ItemKind.entries, kinds, onKinds)

/** [onColor] reçoit la couleur avec son opacité ; [onCustomColor] demande à l'appelant d'ouvrir le sélecteur. */
@Composable
internal fun PenPanel(
    preset: PenPreset, straight: Boolean, recent: List<Int>, custom: List<Int>, canDelete: Boolean,
    onTool: (ToolKind) -> Unit, onWidth: (Float) -> Unit, onColor: (Int) -> Unit, onStraight: (Boolean) -> Unit,
    onLine: (LineStyle) -> Unit, dash: Dash, onDash: (Dash) -> Unit, onCustomColor: () -> Unit, onDelete: () -> Unit,
    pressure: Float, smoothing: Float, onPressure: (Float) -> Unit, onSmoothing: (Float) -> Unit,
) {
    val highlighter = preset.tool == ToolKind.HIGHLIGHTER
    Row(Modifier.fillMaxWidth()) {
        listOf(
            ToolKind.PEN to R.string.editor_pen_pen, ToolKind.BALLPOINT to R.string.editor_pen_ballpoint,
            ToolKind.PENCIL to R.string.editor_pen_pencil, ToolKind.HIGHLIGHTER to R.string.tool_highlighter,
        ).forEach { (kind, name) ->
            val selected = preset.tool == kind
            val label = stringResource(name)
            Box(
                Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton) { onTool(kind) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.TopCenter,
            ) {
                PenShape(kind, Color(preset.color or OPAQUE_ALPHA), MaterialTheme.colorScheme.onSurface, Modifier.size(32.dp, if (selected) 68.dp else 54.dp))
            }
        }
    }
    WidthControl(preset.widthDp, if (highlighter) 4f..40f else 0.5f..16f, if (highlighter) 1f else 0.5f, onWidth)
    if (highlighter) OpacityControl(preset.color, onColor)
    else PercentControl(R.string.editor_pressure, pressure, onPressure)
    PercentControl(R.string.editor_smoothing, smoothing, onSmoothing)
    SwitchLine(R.string.panel_straight, straight, onChecked = onStraight)
    if (!highlighter) LineChoice(preset.line, onLine, dash, onDash)
    ColorGrid(R.string.panel_colors, preset.color, recent, custom, onColor, onCustomColor)
    Button(
        onDelete, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = canDelete,
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
    ) {
        Icon(Icons.Filled.Delete, null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.panel_delete))
    }
}

@Composable
internal fun ShapePanel(
    kind: ShapeKind, width: Float, color: Int, fill: Int?, line: LineStyle, recent: List<Int>, custom: List<Int>,
    onKind: (ShapeKind) -> Unit, onWidth: (Float) -> Unit, onColor: (Int) -> Unit, onFill: (Int?) -> Unit,
    onLine: (LineStyle) -> Unit, dash: Dash, onDash: (Dash) -> Unit, onCustomColor: () -> Unit, onCustomFill: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val closed = kind !in listOf(ShapeKind.LINE, ShapeKind.ARROW, ShapeKind.ARC) && !kind.isAxes
    FlowRow {
        ShapeKind.entries.forEach { k ->
            val label = stringResource(shapeName(k))
            val selected = k == kind
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(if (selected) scheme.primary else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton) { onKind(k) },
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(shapeIcon(k)), label, tint = if (selected) scheme.onPrimary else scheme.onSurface) }
        }
    }
    WidthControl(width, 0.5f..16f, 0.5f, onWidth)
    OpacityControl(color, onColor)
    // fond clair : le trait noir, couleur par défaut, doit rester visible
    Canvas(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)) {
        val w = width.dp.toPx()
        val topLeft = Offset(size.width * 0.2f, 12.dp.toPx())
        val box = Size(size.width * 0.6f, size.height - 24.dp.toPx())
        if (closed && fill != null) drawRoundRect(Color(fill), topLeft, box, CornerRadius(8.dp.toPx()))
        val pattern = if (kind.isAxes) null else dashes(line, w, 0f)
        if (closed) drawRoundRect(Color(color), topLeft, box, CornerRadius(8.dp.toPx()), Stroke(w, cap = StrokeCap.Round, pathEffect = pattern))
        else drawLine(Color(color), Offset(topLeft.x, size.height / 2), Offset(topLeft.x + box.width, size.height / 2), w, StrokeCap.Round, pattern)
    }
    if (!kind.isAxes) LineChoice(line, onLine, dash, onDash) // repères toujours en continu
    ColorGrid(R.string.panel_stroke_color, color, recent, custom, onColor, onCustomColor)
    if (closed) FillChoice(fill, onFill, onCustomFill)
    Title(R.string.panel_presets, Modifier.padding(top = 8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        colorPresets.forEachIndexed { i, (stroke, soft) ->
            val label = stringResource(R.string.panel_preset_n, i + 1)
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .selectable(color == stroke && fill == soft, role = Role.RadioButton) { onColor(stroke); onFill(soft) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(34.dp).clip(CircleShape).background(if (soft == null) Color.White else Color(soft or OPAQUE_ALPHA).copy(alpha = 0.6f))
                        .border(BorderStroke(4.dp, Color(stroke)), CircleShape),
                )
            }
        }
    }
}

/** Fond d'une forme fermée : aucun, palette translucide ou couleur au choix. */
@Composable
private fun FillChoice(fill: Int?, onFill: (Int?) -> Unit, onCustomFill: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Title(R.string.panel_fill_color, Modifier.padding(top = 8.dp))
    FlowRow {
        val none = stringResource(R.string.panel_fill_none)
        Box(
            Modifier.size(48.dp).clip(CircleShape).selectable(fill == null, role = Role.RadioButton) { onFill(null) },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Block, none, tint = if (fill == null) scheme.primary else scheme.onSurface) }
        inkPalette.forEachIndexed { i, c ->
            val soft = (c and RGB) or FILL_ALPHA
            Swatch(c, stringResource(R.string.panel_fill_n, i + 1), fill == soft) { onFill(soft) }
        }
        WheelButton(R.string.panel_fill_custom, onCustomFill)
    }
}

/** Contenu du panneau de la pastille de sélection. L'épaisseur n'est envoyée qu'au relâchement : une seule étape à annuler. */
@Composable
internal fun SelectionStylePanel(
    color: Int, fill: Int?, width: Float?, highlighter: Boolean, custom: List<Int>,
    onColor: (Int) -> Unit, onFill: ((Int?) -> Unit)?, onWidth: (Float) -> Unit,
    onCustomColor: () -> Unit, onCustomFill: () -> Unit,
) {
    ColorGrid(if (onFill != null) R.string.panel_stroke_color else R.string.panel_colors, color, emptyList(), custom, onColor, onCustomColor)
    if (width != null) {
        var w by remember(width) { mutableFloatStateOf(width) }
        WidthControl(w, if (highlighter) 4f..40f else 0.5f..16f, if (highlighter) 1f else 0.5f, { w = it }) { onWidth(w) }
    }
    if (onFill != null) FillChoice(fill, onFill, onCustomFill)
}

private const val OPAQUE_ALPHA = 0xFF000000.toInt()
private const val RGB = 0x00FFFFFF
private const val FILL_ALPHA = 0x55000000

/** Trait et fond assortis. */
private val colorPresets: List<Pair<Int, Int?>> = listOf(
    0xFF1B1B1F.toInt() to null,
    0xFF1D4ED8.toInt() to 0x551D4ED8,
    0xFFDC2626.toInt() to 0x55DC2626,
    0xFF15803D.toInt() to 0x5515803D,
)

private fun kindName(k: ItemKind) = when (k) {
    ItemKind.INK -> R.string.panel_kind_ink
    ItemKind.HIGHLIGHTER -> R.string.panel_kind_highlighter
    ItemKind.SHAPE -> R.string.panel_kind_shape
    ItemKind.IMAGE -> R.string.panel_kind_image
    ItemKind.TEXT -> R.string.panel_kind_text
    ItemKind.COMMENT -> R.string.panel_kind_comment
}

@Composable
internal fun KindSwitches(shown: List<ItemKind>, kinds: Set<ItemKind>, onKinds: (Set<ItemKind>) -> Unit) {
    Column {
        shown.forEach { k ->
            val on = k in kinds
            // la dernière sorte affichée reste active : un filtre vide rendrait l'outil muet
            SwitchLine(kindName(k), on, enabled = !on || shown.count { it in kinds } > 1) { onKinds(if (it) kinds + k else kinds - k) }
        }
    }
}

@Composable
private fun SwitchLine(@StringRes label: Int, checked: Boolean, enabled: Boolean = true, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled, Role.Switch, onChecked),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, null, enabled = enabled)
    }
}

@Composable
private fun Title(@StringRes id: Int, modifier: Modifier = Modifier) =
    Text(stringResource(id), modifier, style = MaterialTheme.typography.titleSmall)

@Composable
private fun WidthControl(
    width: Float, range: ClosedFloatingPointRange<Float>, step: Float, onWidth: (Float) -> Unit, onRelease: () -> Unit = {},
) {
    val label = stringResource(R.string.panel_width)
    val w = width.coerceIn(range)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Title(R.string.panel_width, Modifier.weight(1f))
        IconButton(onClick = { onWidth((w - step).coerceIn(range)); onRelease() }, enabled = w > range.start) {
            Icon(Icons.Filled.Remove, stringResource(R.string.panel_width_less))
        }
        Text("%.1f".format(w), style = MaterialTheme.typography.labelLarge.tnum)
        IconButton(onClick = { onWidth((w + step).coerceIn(range)); onRelease() }, enabled = w < range.endInclusive) {
            Icon(Icons.Filled.Add, stringResource(R.string.panel_width_more))
        }
    }
    Slider(
        w, { onWidth((it * 10).roundToInt() / 10f) }, Modifier.semantics { contentDescription = label },
        valueRange = range, onValueChangeFinished = onRelease,
    )
}

@Composable
private fun PercentControl(@StringRes name: Int, value: Float, onValue: (Float) -> Unit) {
    val label = stringResource(name)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Title(name, Modifier.weight(1f))
        Text(stringResource(R.string.panel_percent, (value * 100).roundToInt()), style = MaterialTheme.typography.labelLarge.tnum)
    }
    Slider(value, onValue, Modifier.semantics { contentDescription = label }, valueRange = 0f..1f)
}

@Composable
private fun OpacityControl(color: Int, onColor: (Int) -> Unit) {
    val label = stringResource(R.string.panel_opacity)
    val alpha = ((color ushr 24) / 255f).coerceIn(0.1f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Title(R.string.panel_opacity, Modifier.weight(1f))
        Text(stringResource(R.string.panel_percent, (alpha * 100).roundToInt()), style = MaterialTheme.typography.labelLarge.tnum)
    }
    Slider(
        alpha, { onColor((color and RGB) or ((it * 255).roundToInt() shl 24)) },
        Modifier.semantics { contentDescription = label }, valueRange = 0.1f..1f,
    )
}

@Composable
private fun LineChoice(line: LineStyle, onLine: (LineStyle) -> Unit, dash: Dash, onDash: (Dash) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Title(R.string.panel_line, Modifier.padding(top = 8.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        LineStyle.entries.forEach { l ->
            val label = stringResource(lineName(l))
            Box(
                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp))
                    .border(if (l == line) 2.dp else 1.dp, if (l == line) scheme.primary else scheme.outlineVariant, RoundedCornerShape(12.dp))
                    .selectable(l == line, role = Role.RadioButton) { onLine(l) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { LinePreview(l, scheme.onSurface, Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 6.dp)) }
        }
    }
    DashOptions(line, dash, onDash)
}

/** Couleurs de base, perso et récentes. Choisir une teinte conserve l'opacité en cours. */
@Composable
private fun ColorGrid(
    @StringRes title: Int, color: Int, recent: List<Int>, custom: List<Int>, onColor: (Int) -> Unit, onCustomColor: () -> Unit,
) {
    fun selected(c: Int) = (c and RGB) == (color and RGB)
    fun pick(c: Int) = onColor((c and RGB) or (color and OPAQUE_ALPHA))
    Title(title, Modifier.padding(top = 8.dp))
    FlowRow {
        inkPalette.forEachIndexed { i, c -> Swatch(c, stringResource(R.string.editor_color, i + 1), selected(c)) { pick(c) } }
        custom.forEachIndexed { i, c -> Swatch(c, stringResource(R.string.editor_custom_color_n, i + 1), selected(c)) { pick(c) } }
        WheelButton(R.string.editor_custom_color, onCustomColor)
    }
    if (recent.isNotEmpty()) {
        Title(R.string.panel_recent, Modifier.padding(top = 8.dp))
        FlowRow {
            recent.forEachIndexed { i, c -> Swatch(c, stringResource(R.string.editor_color, i + 1), selected(c)) { pick(c) } }
        }
    }
}

@Composable
private fun WheelButton(@StringRes label: Int, onClick: () -> Unit) {
    val name = stringResource(label)
    IconButton(onClick = onClick, Modifier.semantics { contentDescription = name }) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(
                Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))
            ),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Add, null, Modifier.size(16.dp), tint = Color.White) }
    }
}

/** Petit stylo pointe en bas, comme dans la barre simple. */
@Composable
internal fun PenShape(kind: ToolKind, ink: Color, body: Color, modifier: Modifier) {
    Canvas(modifier) {
        val marker = kind == ToolKind.HIGHLIGHTER
        val cx = size.width / 2
        val neck = size.height - 14.dp.toPx()
        val top = (if (marker) 11.dp else 8.dp).toPx()
        drawPath(Path().apply {
            moveTo(cx - top, 0f); lineTo(cx + top, 0f); lineTo(cx + top * 0.7f, neck); lineTo(cx - top * 0.7f, neck); close()
        }, body)
        // bague : distingue bille (une) et crayon (deux) de la plume
        val rings = when (kind) { ToolKind.BALLPOINT -> 1; ToolKind.PENCIL -> 2; else -> 0 }
        repeat(rings) { drawRect(ink, Offset(cx - top * 0.75f, neck - (8 + it * 7).dp.toPx()), Size(top * 1.5f, 3.dp.toPx())) }
        val tip = Path().apply {
            moveTo(cx - top * 0.7f, neck); lineTo(cx + top * 0.7f, neck)
            if (marker) { lineTo(cx + top * 0.7f, size.height - 6.dp.toPx()); lineTo(cx - top * 0.7f, size.height) }
            else lineTo(cx, size.height)
            close()
        }
        drawPath(tip, ink)
        drawPath(tip, body.copy(alpha = 0.7f), style = Stroke(1.dp.toPx()))
    }
}
