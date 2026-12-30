package fr.plumier.notes.ui

import android.graphics.RectF
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Barre courte de la sélection : déplacer, couleur, une action du contenu, copier, dupliquer, supprimer, plus.
 * [color] et [onColor] null : rien à recolorer (photos seules). [width] et [highlighter] : premier trait, [width] null sans trait.
 * [onFill] non null : la sélection ne contient que des formes fermées.
 * [onDrag] : 0 début, 1 déplacement cumulé en px, 2 fin, 3 annulé.
 */
@Composable
internal fun SelectionTools(
    custom: List<Int>,
    color: Int?,
    fill: Int?,
    width: Float?,
    highlighter: Boolean,
    onColor: ((Int) -> Unit)?,
    onFill: ((Int?) -> Unit)?,
    onWidth: (Float) -> Unit,
    onCustomColor: () -> Unit,
    onCustomFill: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onDrag: (phase: Int, dx: Float, dy: Float) -> Unit,
    modifier: Modifier = Modifier,
    panelAbove: Boolean = false, // panneau du côté opposé à la sélection
    onEditText: (() -> Unit)? = null,
    onLatex: (() -> Unit)? = null,
    onPlot: (() -> Unit)? = null,
) {
    var styling by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    MaterialTheme(colorScheme = colorsFor(dark = true)) {
        Surface(
            // l'écouteur vide empêche les touches de traverser la barre jusqu'au canevas
            modifier.pointerInput(Unit) {},
            shape = RoundedCornerShape(28.dp), color = Color(0xFF2A2A2A), contentColor = Color(0xFFE8E8E8), shadowElevation = 6.dp,
        ) {
            // 7 boutons au plus (336dp) ; le défilement n'est qu'un filet de sécurité
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 2.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DragHandle(onDrag)
                if (color != null && onColor != null) Box {
                    Swatch(color, stringResource(R.string.selection_style), false) { styling = true }
                    if (styling) ToolPanel({ styling = false }, panelAbove) {
                        SelectionStylePanel(
                            color, fill, width, highlighter, custom, onColor, onFill, onWidth,
                            onCustomColor = { styling = false; onCustomColor() },
                            onCustomFill = { styling = false; onCustomFill() },
                        )
                    }
                }
                val plotIcon = ImageVector.vectorResource(R.drawable.ic_plot)
                if (onEditText != null) SelectionAction(Icons.Filled.Edit, R.string.editor_edit_text, onEditText)
                else if (onPlot != null) SelectionAction(plotIcon, R.string.plot_action, onPlot)
                SelectionAction(Icons.Filled.ContentCopy, R.string.editor_copy, onCopy)
                SelectionAction(Icons.Filled.ControlPointDuplicate, R.string.editor_duplicate, onDuplicate)
                SelectionAction(Icons.Filled.Delete, R.string.editor_delete, onDelete, Color(0xFFFF5A52))
                Box {
                    SelectionAction(Icons.Filled.MoreVert, R.string.selection_more, { more = true })
                    DropdownMenu(more, { more = false }) {
                        @Composable
                        fun entry(icon: ImageVector, label: Int, onClick: () -> Unit) = DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            leadingIcon = { Icon(icon, null) },
                            onClick = { more = false; onClick() },
                        )
                        entry(Icons.Filled.ContentCut, R.string.panel_cut, onCut)
                        if (onLatex != null) entry(Icons.Filled.Functions, R.string.latex_convert, onLatex)
                        if (onEditText != null && onPlot != null) entry(plotIcon, R.string.plot_action, onPlot)
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionAction(icon: ImageVector, label: Int, onClick: () -> Unit, tint: Color = LocalContentColor.current) {
    IconButton(onClick = onClick) { Icon(icon, stringResource(label), tint = tint) }
}

/** La barre suit la sélection pendant le geste : positionChange reste exact même quand le bouton se déplace sous le doigt. */
@Composable
private fun DragHandle(onDrag: (Int, Float, Float) -> Unit) {
    val send by rememberUpdatedState(onDrag)
    val label = stringResource(R.string.panel_move)
    Box(
        Modifier.size(48.dp).semantics { contentDescription = label }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var total = Offset.Zero
                var done = false
                send(0, 0f, 0f)
                try {
                    done = drag(down.id) {
                        total += it.positionChange()
                        it.consume()
                        send(1, total.x, total.y)
                    }
                } finally {
                    // la barre peut disparaître en plein geste : le canevas doit quand même le clore
                    send(if (done) 2 else 3, total.x, total.y)
                }
            }
        },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Filled.OpenWith, null) }
}

/** Au-dessus du cadre s'il y a la place sous [minTop], sinon dessous ; toujours dans la zone. */
internal fun selectionBarPosition(
    left: Float, top: Float, right: Float, bottom: Float,
    barWidth: Int, barHeight: Int, areaWidth: Int, areaHeight: Int, gap: Int, minTop: Int, margin: Int,
): IntOffset {
    val x = ((left + right) / 2 - barWidth / 2f).roundToInt().coerceIn(margin, max(margin, areaWidth - barWidth - margin))
    val above = top.roundToInt() - gap - barHeight
    val y = if (above >= minTop) above else bottom.roundToInt() + gap
    return IntOffset(x, y.coerceIn(minTop, max(minTop, areaHeight - barHeight - margin)))
}

/**
 * Pose [content] près du cadre rendu par [box], en pixels dans le repère de cet hôte (à superposer exactement au canevas).
 * [box] doit lire un état Compose : il n'est lu qu'au placement, donc un défilement ne recompose rien.
 * [topInset] : hauteur occupée en haut par la barre d'outils.
 */
@Composable
internal fun SelectionBarHost(box: () -> RectF?, modifier: Modifier = Modifier, topInset: Dp = 0.dp, content: @Composable (above: Boolean) -> Unit) {
    var above by remember { mutableStateOf(false) } // barre au-dessus de la sélection
    Box(
        modifier.fillMaxSize().layout { measurable, constraints ->
            val margin = 8.dp.roundToPx()
            val bar = measurable.measure(
                constraints.copy(minWidth = 0, minHeight = 0, maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(0)),
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                val r = box() ?: return@layout
                val at = selectionBarPosition(
                    r.left, r.top, r.right, r.bottom, bar.width, bar.height, constraints.maxWidth, constraints.maxHeight,
                    12.dp.roundToPx(), topInset.roundToPx() + margin, margin,
                )
                above = at.y < r.top
                bar.place(at)
            }
        },
        propagateMinConstraints = false,
    ) { content(above) }
}
