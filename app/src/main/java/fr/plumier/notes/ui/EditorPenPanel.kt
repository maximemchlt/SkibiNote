package fr.plumier.notes.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.plumier.notes.R
import fr.plumier.notes.editor.EditorViewModel
import fr.plumier.notes.editor.MAX_PENS
import fr.plumier.notes.editor.PenPreset
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.editor.ToolState
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.ToolKind
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun lineName(l: LineStyle) = when (l) {
    LineStyle.SOLID -> R.string.editor_line_solid
    LineStyle.DASHED -> R.string.editor_line_dashed
    LineStyle.DOTTED -> R.string.editor_line_dotted
    LineStyle.AXIS -> R.string.editor_line_axis
}

/** Motif de tirets pour un trait de [w] pixels ; les bouts ronds ajoutent [w] à chaque tiret et le retirent aux vides. */
internal fun DrawScope.dashes(line: LineStyle, w: Float, phase: Float, set: Dash = Dash()): PathEffect? {
    val dash = max(7.dp.toPx(), w * 2f) * set.len
    val gap = max(3.dp.toPx(), w) * set.gap + w
    return when (line) {
        LineStyle.SOLID -> null
        LineStyle.DASHED -> PathEffect.dashPathEffect(floatArrayOf(dash, gap), phase)
        // tiret presque nul : le bout rond en fait un point
        LineStyle.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(1f, gap), phase)
        LineStyle.AXIS -> PathEffect.dashPathEffect(floatArrayOf(dash * 1.8f, gap, 1f, gap), phase)
    }
}

@Composable
internal fun LinePreview(line: LineStyle, color: Color, modifier: Modifier, dash: Dash = Dash()) {
    Canvas(modifier) {
        val w = 2.dp.toPx()
        drawLine(color, Offset(w, center.y), Offset(size.width - w, center.y), w, StrokeCap.Round, dashes(line, w, 0f, dash))
    }
}

/** Longueur des traits et espacement du style [line], avec aperçu. Rien pour un trait continu ; un point n'a pas de longueur. */
@Composable
internal fun DashOptions(line: LineStyle, dash: Dash, onDash: (Dash) -> Unit) {
    if (line == LineStyle.SOLID) return
    LinePreview(line, MaterialTheme.colorScheme.onSurface, Modifier.fillMaxWidth().padding(top = 8.dp).height(24.dp), dash)
    if (line != LineStyle.DOTTED) LabeledSlider(R.string.line_dash_length, percent(dash.len), dash.len, Dash.RANGE) { onDash(dash.copy(len = it)) }
    LabeledSlider(R.string.line_dash_gap, percent(dash.gap), dash.gap, Dash.RANGE) { onDash(dash.copy(gap = it)) }
    if (dash != Dash()) TextButton({ onDash(Dash()) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.line_dash_reset)) }
}

/** Trait d'exemple en vague : type, couleur, épaisseur, sensibilité à la pression et style de ligne. */
@Composable
private fun StrokePreview(tool: ToolState, paperColor: Int) {
    val paper = Color(paperColor)
    Canvas(Modifier.fillMaxWidth().height(88.dp).clip(RoundedCornerShape(16.dp)).background(paper)) {
        val n = 90
        val pad = 24.dp.toPx()
        val base = tool.widthDp.dp.toPx()
        fun at(i: Int): Offset {
            val t = i / n.toFloat()
            return Offset(pad + (size.width - 2 * pad) * t, center.y + sin(t * 3f * PI.toFloat()) * size.height * 0.2f)
        }
        if (tool.tool == ToolKind.HIGHLIGHTER) {
            // un seul chemin : des segments transparents superposés feraient des pastilles
            val path = Path().apply {
                moveTo(at(0).x, at(0).y)
                for (i in 1..n) lineTo(at(i).x, at(i).y)
            }
            drawPath(path, Color(tool.color), style = Stroke(min(base, size.height * 0.5f), cap = StrokeCap.Round))
            return@Canvas
        }
        val ink = Color(tool.color)
        val color = if (tool.tool == ToolKind.PENCIL) lerp(ink, paper, 0.25f) else ink
        var done = 0f
        for (i in 1..n) {
            val a = at(i - 1)
            val b = at(i)
            // pression simulée : légère aux bouts, forte au milieu
            val raw = 0.15f + 0.85f * sin(PI.toFloat() * (i - 0.5f) / n)
            val p = (0.6f + (raw - 0.6f) * 2f * tool.pressureSens).coerceIn(0f, 1f)
            val w = base * when (tool.tool) {
                ToolKind.PEN -> 0.35f + 0.65f * p
                ToolKind.PENCIL -> 0.55f + 0.6f * p
                else -> 0.8f + 0.2f * p
            }
            drawLine(color, a, b, w, StrokeCap.Round, dashes(tool.line, base, done, tool.dash))
            done += hypot(b.x - a.x, b.y - a.y)
        }
    }
}

/** Panneau complet du stylo ou du surligneur, sous la pastille. Le menu défile sur un écran bas. */
@Composable
internal fun PenPanel(
    open: Boolean, onDismiss: () -> Unit, tool: ToolState, settings: Settings, paperColor: Int, vm: EditorViewModel,
) {
    DropdownMenu(open, onDismiss, shape = RoundedCornerShape(24.dp)) {
        val width = min(360, uiWidthDp() - 32).dp
        val highlighter = tool.tool == ToolKind.HIGHLIGHTER
        Column(Modifier.width(width).padding(horizontal = 16.dp, vertical = 8.dp)) {
            StrokePreview(tool, paperColor)
            if (!highlighter) Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    ToolKind.PEN to R.string.editor_pen_pen, ToolKind.BALLPOINT to R.string.editor_pen_ballpoint,
                    ToolKind.PENCIL to R.string.editor_pen_pencil,
                ).forEach { (kind, name) ->
                    PickCard(tool.tool == kind, { vm.selectTool(kind) }, Modifier.weight(1f)) {
                        Icon(penIcon(kind), null)
                        CardLabel(stringResource(name))
                    }
                }
            }
            val range = if (highlighter) 4f..40f else 0.5f..16f
            val w = tool.widthDp.coerceIn(range)
            LabeledSlider(R.string.editor_width, stringResource(R.string.editor_points, "%.1f".format(w)), w, range, vm::setWidth)
            if (highlighter) {
                val transparency = (1f - (tool.hlColor ushr 24) / 255f).coerceIn(0.1f, 0.9f)
                LabeledSlider(R.string.editor_transparency, percent(transparency), transparency, 0.1f..0.9f) { vm.setHighlighterAlpha(1f - it) }
            } else {
                LabeledSlider(R.string.editor_pressure, percent(tool.pressureSens), tool.pressureSens, 0f..1f, vm::setPressureSens)
            }
            LabeledSlider(R.string.editor_smoothing, percent(tool.smoothing), tool.smoothing, 0f..1f, vm::setSmoothing)
            if (!highlighter) {
                Section(R.string.editor_line_style)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LineStyle.entries.forEach { l ->
                        PickCard(tool.line == l, { vm.setLine(l) }, Modifier.weight(1f).fillMaxHeight()) {
                            LinePreview(l, LocalContentColor.current, Modifier.fillMaxWidth().height(24.dp))
                            CardLabel(stringResource(lineName(l)))
                        }
                    }
                }
                DashOptions(tool.line, tool.dash, vm::setDash)
            }
            Section(R.string.panel_colors)
            if (tool.recentColors.isNotEmpty()) {
                Text(stringResource(R.string.panel_recent), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    tool.recentColors.forEachIndexed { i, c ->
                        Swatch(c, stringResource(R.string.panel_recent_n, i + 1), (tool.color xor c) and 0xFFFFFF == 0) { vm.selectColor(c) }
                    }
                }
            }
            MyPens(tool, vm)
            Section(R.string.editor_settings_section)
            SwitchRow(stringResource(R.string.panel_straight), tool.straight, vm::setStraight)
            SwitchRow(stringResource(R.string.editor_hold_shape), settings.recognizeShapes) { vm.updateSettings(settings.copy(recognizeShapes = it)) }
            PenButtonSettings(settings, vm::updateSettings)
            SwitchRow(stringResource(R.string.editor_finger_draws), settings.fingerDraws) { vm.updateSettings(settings.copy(fingerDraws = it)) }
        }
    }
}

/** Les stylos préréglés, les mêmes que ceux de la barre simple : choisir, ajouter celui en main, supprimer. */
@Composable
private fun MyPens(tool: ToolState, vm: EditorViewModel) {
    val box by vm.pens.collectAsStateWithLifecycle()
    val inHand = box.current.matches(tool)
    Section(R.string.panel_my_pens)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        box.pens.forEachIndexed { i, p ->
            PenSlot(
                i, p, active = inHand && i == box.active, onClick = { vm.selectPen(i) }, onLongClick = null,
                body = MaterialTheme.colorScheme.onSurface, accent = MaterialTheme.colorScheme.primary,
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            { vm.addPen(PenPreset(tool.tool, tool.color, tool.widthDp, tool.line)) },
            Modifier.weight(1f).heightIn(min = 48.dp), enabled = box.pens.size < MAX_PENS,
        ) { Text(stringResource(R.string.panel_add_current), textAlign = TextAlign.Center) }
        TextButton(
            { vm.removePen(box.active) }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = inHand && box.pens.size > 1,
        ) { Text(stringResource(R.string.panel_delete_pen), textAlign = TextAlign.Center) }
    }
}

@Composable
private fun percent(v: Float) = stringResource(R.string.editor_percent, (v * 100).roundToInt())

@Composable
private fun Section(title: Int) = Text(
    stringResource(title).uppercase(), Modifier.padding(top = 12.dp, bottom = 6.dp),
    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun LabeledSlider(label: Int, value: String, v: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val name = stringResource(label)
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            name.uppercase(), Modifier.weight(1f),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.labelLarge)
    }
    Slider(v, onChange, Modifier.semantics { contentDescription = name }, valueRange = range)
}

@Composable
private fun PickCard(selected: Boolean, onClick: () -> Unit, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier.clip(RoundedCornerShape(16.dp)).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerLowest,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant),
    ) {
        Column(
            Modifier.heightIn(min = 64.dp).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, content = content,
        )
    }
}

@Composable
private fun CardLabel(text: String) =
    Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
