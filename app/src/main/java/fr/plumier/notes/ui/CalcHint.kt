package fr.plumier.notes.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.plumier.notes.R
import fr.plumier.notes.canvas.NoteCanvasView
import fr.plumier.notes.editor.CalcHint
import fr.plumier.notes.editor.EditorViewModel
import kotlin.math.roundToInt

/** Pastille posée à droite du « = » écrit à la main ; à superposer exactement au canevas. */
@Composable
internal fun CalcOverlay(vm: EditorViewModel, canvas: NoteCanvasView?) {
    val calc by vm.calc.collectAsStateWithLifecycle()
    var moved by remember { mutableIntStateOf(0) }
    DisposableEffect(canvas) {
        canvas?.onCameraMoved = { if (vm.calc.value != null) moved++ }
        onDispose { canvas?.onCameraMoved = {} }
    }
    val hint = calc ?: return
    val view = canvas ?: return
    Layout(content = { CalcPill(hint, vm) }, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        moved // lu ici : un défilement replace la pastille sans rien recomposer
        val pill = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val at = view.toScreen(hint.pageId, hint.x, hint.y) ?: return@layout
            val under = view.toScreen(hint.pageId, hint.x, hint.bottom) ?: return@layout
            val gap = 8.dp.toPx()
            val fits = at.x + gap + pill.width <= constraints.maxWidth
            val x = if (fits) at.x + gap else (constraints.maxWidth - pill.width).toFloat()
            val y = if (fits) at.y - pill.height / 2 else under.y + gap
            val top = view.topInset.roundToInt() // sous les pastilles d'outils
            pill.place(
                x.roundToInt().coerceAtLeast(0),
                y.roundToInt().coerceIn(top, (constraints.maxHeight - pill.height).coerceAtLeast(top)),
            )
        }
    }
}

@Composable
private fun CalcPill(hint: CalcHint, vm: EditorViewModel) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            val button = Modifier.weight(1f, fill = false).heightIn(min = 48.dp)
            val answer = hint.answer
            when {
                hint.downloading -> {
                    CircularProgressIndicator(Modifier.padding(start = 12.dp).size(20.dp), strokeWidth = 2.dp)
                    Text(stringResource(R.string.library_ink_downloading), live.weight(1f, fill = false).padding(12.dp))
                }
                answer == null -> TextButton(onClick = vm::downloadForCalc, modifier = button) {
                    Text(stringResource(R.string.calc_download), live)
                }
                else -> {
                    val label = stringResource(R.string.calc_add, answer)
                    // TalkBack lit le calcul, puis « toucher deux fois pour ajouter 47 à la page »
                    TextButton(onClick = vm::acceptCalc, modifier = button.semantics { onClick(label = label, action = null) }) {
                        Text(
                            buildAnnotatedString {
                                append(hint.expression + " ")
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(answer) }
                            },
                            live, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
            IconButton(onClick = vm::dismissCalc) { Icon(Icons.Filled.Close, stringResource(R.string.calc_dismiss)) }
        }
    }
}
