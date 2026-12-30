package fr.plumier.notes.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.canvas.ScrollPos
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/**
 * Poignée de défilement, à droite ou à gauche ([left]), sur toute la place donnée par [modifier]. Seule la poignée capte
 * les touches. Elle est large et écartée du bord : là, certaines tablettes gardent les touches pour le geste retour.
 * [state] est lu à la mise en page : pas de recomposition pendant le défilement. [page] compte à partir de 0.
 */
@Composable
internal fun VerticalScrollBar(
    state: () -> ScrollPos?, onScroll: (Float) -> Unit, page: Int, count: Int, modifier: Modifier = Modifier, left: Boolean = false,
) {
    val read by rememberUpdatedState(state)
    val scroll by rememberUpdatedState(onScroll)
    var dragging by remember { mutableStateOf(false) }
    var awake by remember { mutableStateOf(false) }
    var settled by remember { mutableFloatStateOf(0f) } // position à l'arrêt, pour l'accessibilité
    val travel = remember { IntArray(1) } // course du pouce en pixels
    LaunchedEffect(Unit) {
        snapshotFlow { read() }.collectLatest {
            awake = true
            delay(1500)
            settled = it?.position ?: 0f
            awake = false
        }
    }
    val alpha = animateFloatAsState(if (awake || dragging) 1f else 0.75f, label = "défilement")
    val grip = MaterialTheme.colorScheme.onPrimary
    val color = MaterialTheme.colorScheme.primary
    val edge = MaterialTheme.colorScheme.surface // liseré : lisible sur page claire comme sur fond sombre
    val name = stringResource(R.string.scrollbar_name)
    val label = "${page + 1} / $count"
    Layout(
        content = {
            Box(
                Modifier
                    .systemGestureExclusion()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val start = read()?.position ?: return@awaitEachGesture
                            down.consume()
                            dragging = true
                            var dy = 0f // cumul depuis le départ : le décalage doigt-pouce est gardé
                            try {
                                drag(down.id) {
                                    dy += it.positionChange().y
                                    it.consume()
                                    if (travel[0] > 0) scroll((start + dy / travel[0]).coerceIn(0f, 1f))
                                }
                            } finally {
                                dragging = false
                            }
                        }
                    }
                    .semantics {
                        contentDescription = name
                        stateDescription = label
                        progressBarRangeInfo = ProgressBarRangeInfo(settled, 0f..1f)
                        setProgress { v -> scroll(v.coerceIn(0f, 1f)); true }
                    }
                    .graphicsLayer { this.alpha = alpha.value }
                    .drawBehind {
                        val w = 28.dp.toPx()
                        val m = 4.dp.toPx()
                        val b = 1.dp.toPx()
                        val x = if (left) EDGE.toPx() else size.width - EDGE.toPx() - w
                        drawRoundRect(edge, Offset(x - b, m - b), Size(w + 2 * b, size.height - 2 * m + 2 * b), CornerRadius(w))
                        drawRoundRect(color, Offset(x, m), Size(w, size.height - 2 * m), CornerRadius(w))
                        for (i in -1..1) { // trois traits : on voit que ça se tire
                            val y = size.height / 2 + i * 6.dp.toPx()
                            drawLine(grip, Offset(x + w * 0.28f, y), Offset(x + w * 0.72f, y), 2.dp.toPx(), StrokeCap.Round)
                        }
                    },
            )
            if (dragging) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = 4.dp) {
                    Text(label, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val s = state() ?: return@Layout layout(w, h) {}
        val thumbW = 60.dp.roundToPx()
        val thumbH = (s.visible * h).roundToInt().coerceIn(72.dp.roundToPx(), 120.dp.roundToPx()).coerceAtMost(h)
        travel[0] = h - thumbH
        val thumb = measurables[0].measure(Constraints.fixed(thumbW, thumbH))
        val bubble = measurables.getOrNull(1)?.measure(Constraints())
        layout(w, h) {
            val y = (travel[0] * s.position).roundToInt()
            thumb.place(if (left) 0 else w - thumbW, y)
            bubble?.place(if (left) thumbW else w - thumbW - bubble.width, (y + (thumbH - bubble.height) / 2).coerceIn(0, (h - bubble.height).coerceAtLeast(0)))
        }
    }
}

private val EDGE = 16.dp // écart entre la poignée et le bord de l'écran
