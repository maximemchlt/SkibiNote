package fr.plumier.notes.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Page visée après un glissement de [dx] pixels depuis la page [start], à [step] pixels par page. */
internal fun draggedPage(start: Int, dx: Float, step: Float, count: Int): Int =
    (start + (dx / step).roundToInt()).coerceIn(0, (count - 1).coerceAtLeast(0))

/** Pastille « 3 / 12 ». [current] et l'argument de [onGo] comptent à partir de 0. */
@Composable
internal fun PageSlider(current: Int, count: Int, onGo: (Int) -> Unit, onAskPage: () -> Unit, modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf(false) }
    var awake by remember { mutableStateOf(true) }
    var start by remember { mutableIntStateOf(0) }
    var dx by remember { mutableFloatStateOf(0f) }
    var target by remember { mutableIntStateOf(0) }
    LaunchedEffect(current, dragging) {
        awake = true
        if (!dragging) { delay(2500); awake = false }
    }
    // plus il y a de pages, plus le pas est court, sans devenir impossible à viser
    val step = with(LocalDensity.current) { (320f / count.coerceAtLeast(1)).coerceIn(6f, 32f).dp.toPx() }
    val drag = rememberDraggableState { delta ->
        dx += delta
        val page = draggedPage(start, dx, step, count)
        if (page != target) { target = page; onGo(page) }
    }
    val shown = if (dragging) target else current
    val text = "${shown + 1} / $count"
    val position = stringResource(R.string.pages_position, shown + 1, count)
    val name = stringResource(R.string.nav_slider)
    val ask = stringResource(R.string.pages_go_to)
    val alpha by animateFloatAsState(if (awake) 1f else 0.6f, label = "pastille")
    val active = if (count > 1) {
        Modifier
            .draggable(
                drag, Orientation.Horizontal,
                onDragStarted = { start = current; target = current; dx = 0f; dragging = true },
                onDragStopped = { dragging = false },
            )
            .clickable(onClickLabel = ask, onClick = onAskPage)
            .clearAndSetSemantics {
                contentDescription = name
                stateDescription = position
                progressBarRangeInfo = ProgressBarRangeInfo(shown + 1f, 1f..count.toFloat(), (count - 2).coerceAtLeast(0))
                setProgress { v ->
                    val page = v.roundToInt().coerceIn(1, count) - 1
                    if (page == current) false else { onGo(page); true }
                }
                onClick(ask) { onAskPage(); true }
            }
    } else {
        Modifier.semantics(mergeDescendants = true) { contentDescription = position }
    }
    Box(modifier.sizeIn(minWidth = 64.dp, minHeight = 48.dp).then(active), contentAlignment = Alignment.Center) {
        Surface(
            Modifier.alpha(alpha).animateContentSize(), shape = CircleShape,
            color = MaterialTheme.colorScheme.inverseSurface, shadowElevation = if (awake) 4.dp else 0.dp,
        ) {
            Text(
                text, Modifier.padding(horizontal = if (awake) 20.dp else 10.dp, vertical = if (awake) 8.dp else 3.dp),
                style = if (awake) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelSmall,
            )
        }
    }
}
