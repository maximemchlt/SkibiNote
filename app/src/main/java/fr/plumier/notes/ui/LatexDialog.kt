package fr.plumier.notes.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import fr.plumier.notes.R
import fr.plumier.notes.ai.AiClient
import fr.plumier.notes.ai.AiError
import fr.plumier.notes.ai.AiException
import fr.plumier.notes.ai.AiKey
import fr.plumier.notes.ai.LatexAnswer
import fr.plumier.notes.canvas.LatexPainter
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.geometry.boxOf
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.ToolKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private class QuickKey(val face: String, val name: Int, val snippet: String)

private val quickKeys = listOf(
    QuickKey("a/b", R.string.latex_key_fraction, "\\frac{§}{}"),
    QuickKey("xⁿ", R.string.latex_key_power, "^{§}"),
    QuickKey("xₙ", R.string.latex_key_index, "_{§}"),
    QuickKey("√", R.string.latex_key_root, "\\sqrt{§}"),
    QuickKey("∫", R.string.latex_key_integral, "\\int_{§}^{} "),
    QuickKey("∑", R.string.latex_key_sum, "\\sum_{§}^{} "),
    QuickKey("lim", R.string.latex_key_limit, "\\lim_{x \\to §} "),
    QuickKey("v⃗", R.string.latex_key_vector, "\\vec{§}"),
    QuickKey("[2×2]", R.string.latex_key_matrix, "\\begin{pmatrix} § &  \\\\  &  \\end{pmatrix}"),
    QuickKey("{ …", R.string.latex_key_system, "\\begin{cases} § \\\\  \\end{cases}"),
    QuickKey("≤", R.string.latex_key_le, "\\leq "),
    QuickKey("≥", R.string.latex_key_ge, "\\geq "),
    QuickKey("≠", R.string.latex_key_ne, "\\neq "),
    QuickKey("×", R.string.latex_key_times, "\\times "),
    QuickKey("π", R.string.latex_key_pi, "\\pi "),
    QuickKey("α", R.string.latex_key_alpha, "\\alpha "),
    QuickKey("β", R.string.latex_key_beta, "\\beta "),
    QuickKey("θ", R.string.latex_key_theta, "\\theta "),
    QuickKey("∞", R.string.latex_key_infinity, "\\infty "),
    QuickKey("→", R.string.latex_key_arrow, "\\to "),
)

/**
 * Saisie d'une formule avec aperçu. [editing] : formule existante (code vide = supprimer).
 * [canReplace] : vient d'une conversion, propose de remplacer l'écriture ; [onSave] reçoit ce choix.
 */
@Composable
internal fun LatexDialog(
    initial: String, initialSize: Float, color: Int, paperColor: Int,
    onSave: (code: String, size: Float, replace: Boolean) -> Unit, onDismiss: () -> Unit,
    editing: Boolean = false, onDelete: (() -> Unit)? = null, canReplace: Boolean = false,
) {
    var field by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    var size by remember { mutableFloatStateOf(initialSize) }
    var replace by remember { mutableStateOf(false) }
    val code = field.text.trim()
    val valid = remember(code) { code.isEmpty() || LatexPainter.valid(code) }
    val clipboard = LocalClipboardManager.current
    val preview = stringResource(R.string.latex_preview)
    val shape = RoundedCornerShape(12.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        // sans cela, le clavier recouvre les boutons du bas
        modifier = Modifier.imePadding(), properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.latex_equation)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    field, { field = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 6,
                    placeholder = { Text(stringResource(R.string.latex_hint)) },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii,
                    ),
                    isError = !valid,
                )
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    quickKeys.forEach { k ->
                        val name = stringResource(k.name)
                        TextButton(
                            onClick = {
                                val (t, c) = insertSnippet(field.text, field.selection.start, field.selection.end, k.snippet)
                                field = TextFieldValue(t, TextRange(c))
                            },
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = name },
                        ) { Text(k.face) }
                    }
                }
                ComposeCanvas(
                    Modifier.fillMaxWidth().height(120.dp).clip(shape).background(Color(paperColor))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).semantics { contentDescription = preview },
                ) {
                    val (w, h) = LatexPainter.measure(code, size, color)
                    val pad = 8.dp.toPx()
                    // une unité page = un dp, réduit pour tenir dans le cadre
                    val s = min(density, min((this.size.width - 2 * pad) / w, (this.size.height - 2 * pad) / h))
                    if (code.isNotEmpty()) drawIntoCanvas {
                        val c = it.nativeCanvas
                        val save = c.save()
                        c.translate((this.size.width - w * s) / 2f, (this.size.height - h * s) / 2f)
                        c.scale(s, s)
                        LatexPainter.draw(c, code, size, color)
                        c.restoreToCount(save)
                    }
                }
                if (!valid) Text(stringResource(R.string.latex_invalid), color = MaterialTheme.colorScheme.error)
                val sizeText = stringResource(R.string.latex_size, size.roundToInt())
                Text(sizeText, style = MaterialTheme.typography.labelLarge)
                // une formule redimensionnée au lasso peut sortir de 10..96 : la plage la suit
                Slider(size, { size = it }, Modifier.semantics { contentDescription = sizeText }, valueRange = min(10f, initialSize)..max(96f, initialSize))
                if (canReplace) Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(replace, role = Role.Checkbox) { replace = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(replace, null)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.latex_replace))
                }
                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(code)) }, enabled = code.isNotEmpty(),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.latex_copy)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(code, size, replace); onDismiss() }, enabled = valid && (editing || code.isNotEmpty())) {
                Text(stringResource(if (editing) R.string.latex_save else R.string.latex_insert))
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(
                    onClick = { onDelete(); onDismiss() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.latex_delete)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.latex_cancel)) }
            }
        },
    )
}

/** Image JPEG des seuls traits donnés : fond blanc, encre noire (une encre claire disparaîtrait), environ 1000 px de large au plus. */
private fun inkJpeg(strokes: List<Stroke>): ByteArray {
    val box = strokes.map { boxOf(it) }.reduce { a, b -> a.union(b) }
    val margin = 24f
    val w = box.w + 2 * margin
    val h = box.h + 2 * margin
    val s = min(4f, min(1000f / w, 2000f / h))
    val bmp = Bitmap.createBitmap(ceil(w * s).toInt(), ceil(h * s).toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(AndroidColor.WHITE)
    c.scale(s, s)
    c.translate(margin - box.l, margin - box.t)
    val ink = strokes.map { if (it.tool == ToolKind.HIGHLIGHTER) it else it.copy(color = AndroidColor.BLACK) }
    PageRenderer.drawItems(c, Items(strokes = ink), { null })
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
    bmp.recycle()
    return out.toByteArray()
}

/** Envoie l'écriture sélectionnée à l'assistant ; quitter la boîte annule la demande. Sans clé, rien ne part. */
@Composable
internal fun LatexConversion(strokes: List<Stroke>, onResult: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val hasKey = remember { AiKey.has(context) }
    var problem by remember { mutableStateOf<Int?>(if (hasKey) null else R.string.latex_no_key) }
    var detail by remember { mutableStateOf<String?>(null) }
    if (hasKey) LaunchedEffect(Unit) {
        try {
            val jpeg = withContext(Dispatchers.Default) { inkJpeg(strokes) }
            val code = LatexAnswer.clean(AiClient(context).latex(jpeg))
            if (code.isEmpty()) problem = R.string.ai_err_empty else onResult(code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiException) {
            detail = e.detail
            problem = errorText(e.kind)
        } catch (e: Exception) {
            problem = errorText(AiError.SERVER)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.latex_convert)) },
        text = {
            val p = problem
            if (p != null) Column {
                Text(stringResource(p))
                detail?.let { Text(stringResource(R.string.ai_err_detail, it), style = MaterialTheme.typography.bodySmall) }
            }
            else Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.latex_converting))
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(if (problem == null) R.string.latex_cancel else R.string.latex_close)) }
        },
    )
}
