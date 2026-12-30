package fr.plumier.notes.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.plumier.notes.R
import fr.plumier.notes.ai.Expr
import fr.plumier.notes.ai.ExprException
import fr.plumier.notes.ai.autoRange
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.geometry.axesFrame
import fr.plumier.notes.geometry.isPlottable
import fr.plumier.notes.geometry.plotCorners
import fr.plumier.notes.geometry.plotted
import fr.plumier.notes.model.Plot
import fr.plumier.notes.model.PlotCurve
import fr.plumier.notes.model.Stroke
import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.min

private const val MAX_FUNCTIONS = 8
private val curveColors = listOf(0xFF1E5AA8, 0xFFC0392B, 0xFF1E8449, 0xFF8E44AD, 0xFFD35400, 0xFF117A8B, 0xFFB8336A, 0xFF7D6608)
    .map { it.toInt() }

/** Touches rapides : libellé, texte avant le curseur (ou la sélection), texte après. */
private val quickKeys = listOf(
    Triple("x", "x", ""), Triple("x²", "x²", ""), Triple("√", "√(", ")"), Triple("sin", "sin(", ")"), Triple("cos", "cos(", ")"),
    Triple("tan", "tan(", ")"), Triple("ln", "ln(", ")"), Triple("eˣ", "e^(", ")"), Triple("|x|", "|", "|"),
    Triple("π", "π", ""), Triple("÷", "÷", ""),
)

private class FunctionRow(val key: Int, text: String, color: Int) {
    var value by mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    var color by mutableIntStateOf(color)

    fun insert(before: String, after: String) {
        val v = value
        val from = v.selection.min; val to = v.selection.max
        val kept = v.text.substring(from, to)
        value = TextFieldValue(v.text.substring(0, from) + before + kept + after + v.text.substring(to), TextRange(from + before.length + kept.length))
    }
}

private fun number(s: String) = s.trim().replace(',', '.').replace('−', '-').toDoubleOrNull()?.takeIf { it.isFinite() }

private fun shown(v: Double) = BigDecimal(v).round(MathContext(6)).stripTrailingZeros().toPlainString().replace('.', ',')

private fun errorOf(expr: String): String? =
    if (expr.isBlank()) null else try { Expr.parse(expr); null } catch (e: ExprException) { e.message }

/** Choix des fonctions d'un repère, avec aperçu en direct. [onSave] null retire les courbes. */
@Composable
internal fun PlotDialog(axes: Stroke, paper: Int, named: Boolean, onSave: (Plot?, names: Boolean) -> Unit, onDismiss: () -> Unit) {
    if (!axes.isPlottable()) return
    val old = axes.plot
    val rows = remember {
        mutableStateListOf<FunctionRow>().apply {
            old?.curves?.take(MAX_FUNCTIONS)?.forEachIndexed { i, c -> add(FunctionRow(i, c.expr, c.color)) }
            if (isEmpty()) add(FunctionRow(0, "", curveColors[0]))
        }
    }
    // même unité sur les deux axes, selon les proportions de la boîte
    val halfY = remember { axesFrame(axes.points).let { 10.0 * it.height / it.width } }
    var xMin by remember { mutableStateOf(shown(old?.xMin ?: -10.0)) }
    var xMax by remember { mutableStateOf(shown(old?.xMax ?: 10.0)) }
    var yMin by remember { mutableStateOf(shown(old?.yMin ?: -halfY)) }
    var yMax by remember { mutableStateOf(shown(old?.yMax ?: halfY)) }
    var grid by remember { mutableStateOf(old?.grid ?: true) }
    var names by remember { mutableStateOf(named) }
    var focused by remember { mutableIntStateOf(rows[0].key) }
    var picking by remember { mutableStateOf<FunctionRow?>(null) }

    val curves = rows.filter { it.value.text.isNotBlank() }.map { PlotCurve(it.value.text, it.color) }
    val x0 = number(xMin); val x1 = number(xMax); val y0 = number(yMin); val y1 = number(yMax)
    val plot = if (x0 == null || x1 == null || y0 == null || y1 == null) null
    else Plot(curves, x0, x1, y0, y1, grid).takeIf { it.isDrawable }
    val preview = remember(axes, plot) { plotted(axes, plot) }

    fun fitY() {
        if (x0 == null || x1 == null || x0 >= x1) return
        val values = ArrayList<Double>()
        for (c in curves) {
            if (errorOf(c.expr) != null) continue
            val e = Expr.parse(c.expr)
            for (i in 0..400) values.add(e.eval(x0 + (x1 - x0) * i / 400))
        }
        if (values.none { it.isFinite() }) return
        val (lo, hi) = autoRange(values)
        yMin = shown(lo); yMax = shown(hi)
    }
    val canFit = x0 != null && x1 != null && x0 < x1 && curves.any { errorOf(it.expr) == null }

    val controls: @Composable ColumnScope.() -> Unit = {
        rows.forEachIndexed { i, row ->
            key(row.key) {
                val error = errorOf(row.value.text)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val colorLabel = stringResource(R.string.plot_color, i + 1)
                    IconButton(onClick = { picking = row }, Modifier.semantics { contentDescription = colorLabel }) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(row.color)))
                    }
                    OutlinedTextField(
                        row.value, { row.value = it },
                        Modifier.weight(1f).onFocusChanged { if (it.isFocused) focused = row.key },
                        label = { Text(stringResource(R.string.plot_function, i + 1)) },
                        singleLine = true, isError = error != null,
                        supportingText = error?.let { message -> { Text(message) } },
                    )
                    IconButton(onClick = {
                        rows.remove(row)
                        if (rows.isEmpty()) rows.add(FunctionRow(row.key + 1, "", curveColors[0]))
                        if (rows.none { it.key == focused }) focused = rows.last().key
                    }) { Icon(Icons.Filled.Delete, stringResource(R.string.plot_remove_function, i + 1)) }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            quickKeys.forEach { (label, before, after) ->
                OutlinedButton(
                    onClick = { (rows.firstOrNull { it.key == focused } ?: rows.last()).insert(before, after) },
                    Modifier.height(48.dp).widthIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text(label) }
            }
        }
        TextButton(
            onClick = {
                val row = FunctionRow(
                    rows.maxOf { it.key } + 1, "",
                    curveColors.firstOrNull { c -> rows.none { it.color == c } } ?: curveColors[0],
                )
                rows.add(row); focused = row.key
            },
            enabled = rows.size < MAX_FUNCTIONS,
        ) { Text(stringResource(R.string.plot_add)) }

        @Composable
        fun RowScope.bound(label: Int, value: String, onChange: (String) -> Unit) = OutlinedTextField(
            value, onChange, Modifier.weight(1f), label = { Text(stringResource(label)) }, singleLine = true, isError = plot == null,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            bound(R.string.plot_x_min, xMin) { xMin = it }
            bound(R.string.plot_x_max, xMax) { xMax = it }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            bound(R.string.plot_y_min, yMin) { yMin = it }
            bound(R.string.plot_y_max, yMax) { yMax = it }
        }
        if (plot == null) Text(stringResource(R.string.plot_bad_bounds), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = ::fitY, enabled = canFit) { Text(stringResource(R.string.plot_fit_y)) }
        listOf(Triple(R.string.plot_grid, grid) { on: Boolean -> grid = on }, Triple(R.string.plot_names, names) { on: Boolean -> names = on })
            .forEach { (label, on, change) ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Switch, onValueChange = change),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(label), Modifier.weight(1f))
                    Switch(on, null)
                }
            }
        if (old != null) TextButton(onClick = { onSave(null, names); onDismiss() }) {
            Text(stringResource(R.string.plot_remove_all), color = MaterialTheme.colorScheme.error)
        }
    }

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 1100.dp).fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.plot_title), style = MaterialTheme.typography.titleLarge)
                    BoxWithConstraints(Modifier.weight(1f, fill = false).padding(top = 8.dp)) {
                        if (maxWidth >= 640.dp) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            PlotPreview(preview, paper, Modifier.weight(1f).height(minOf(this@BoxWithConstraints.maxHeight, 520.dp)))
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), content = controls)
                        } else Column(Modifier.verticalScroll(rememberScrollState())) {
                            PlotPreview(preview, paper, Modifier.fillMaxWidth().height(240.dp))
                            controls()
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) }
                        // sans fonction, on peut quand même ne changer que les noms
                        TextButton(
                            onClick = { onSave(if (curves.isEmpty()) old else plot, names); onDismiss() },
                            enabled = plot != null && curves.isNotEmpty() || curves.isEmpty() && names != named,
                        ) {
                            Text(stringResource(R.string.plot_draw))
                        }
                    }
                }
            }
        }
    }
    picking?.let { row -> ColorPickerDialog(row.color, { row.color = it }) { picking = null } }
}

/** Le même rendu que la page, cadré sur la boîte du repère. */
@Composable
private fun PlotPreview(axes: Stroke, paper: Int, modifier: Modifier) {
    val label = stringResource(R.string.plot_preview)
    Canvas(modifier.clipToBounds().semantics { contentDescription = label }) {
        drawRect(Color(paper))
        val box = plotCorners(axes) ?: return@Canvas
        val scale = 0.92f * min(size.width / box.w, size.height / box.h)
        drawIntoCanvas {
            val c = it.nativeCanvas
            c.save()
            c.translate(size.width / 2f, size.height / 2f)
            c.scale(scale, scale)
            c.translate(-box.cx, -box.cy)
            PageRenderer.drawStroke(c, axes)
            c.restore()
        }
    }
}
