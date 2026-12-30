package fr.plumier.notes.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.editor.Profiles
import fr.plumier.notes.editor.ToolState
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.model.isPen
import kotlin.math.roundToInt

/** Position en pixels d'une barre de taille [bar] dans une zone [area] : toujours entièrement dedans. */
internal fun floatPosition(fraction: Float, area: Int, bar: Int): Int = (fraction.coerceIn(0f, 1f) * (area - bar).coerceAtLeast(0)).roundToInt()

/** Fraction 0..1 pour la position [position] ; [old] est gardée quand la barre n'a aucune marge. */
internal fun floatFraction(position: Float, area: Int, bar: Int, old: Float): Float =
    if (area <= bar) old else (position / (area - bar)).coerceIn(0f, 1f)

/** Barre d'outils déplaçable au-dessus du canevas ; occupe toute la zone mais seuls ses boutons prennent les touches. */
@Composable
internal fun FloatingBar(
    tool: ToolState, canUndo: Boolean, canRedo: Boolean, onTool: (ToolKind) -> Unit, onColor: (Int) -> Unit,
    onUndo: () -> Unit, onRedo: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var fx by remember { mutableFloatStateOf(prefs.getFloat("floatX", 0.5f)) }
    var fy by remember { mutableFloatStateOf(prefs.getFloat("floatY", 0.85f)) }
    var vertical by remember { mutableStateOf(prefs.getBoolean("floatVertical", false)) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var bar by remember { mutableStateOf(IntSize.Zero) }
    val save = { prefs.edit().putFloat("floatX", fx).putFloat("floatY", fy).putBoolean("floatVertical", vertical).apply() }
    val t = tool.tool
    val version by Profiles.version.collectAsState()
    LaunchedEffect(version) {
        fx = prefs.getFloat("floatX", 0.5f)
        fy = prefs.getFloat("floatY", 0.85f)
        vertical = prefs.getBoolean("floatVertical", false)
    }

    Box(modifier.fillMaxSize().onSizeChanged { area = it }) {
        Surface(
            Modifier
                .offset { IntOffset(floatPosition(fx, area.width, bar.width), floatPosition(fy, area.height, bar.height)) }
                .onSizeChanged { bar = it }
                // l'écouteur vide empêche les touches de traverser la barre jusqu'au canevas
                .pointerInput(Unit) {},
            shape = RoundedCornerShape(24.dp), color = ToolbarColor, contentColor = OnToolbarColor, shadowElevation = 6.dp,
        ) {
            val handle: @Composable () -> Unit = {
                Box(
                    Modifier.size(48.dp).pointerInput(Unit) {
                        var x = 0f
                        var y = 0f
                        detectDragGestures(
                            onDragStart = {
                                x = floatPosition(fx, area.width, bar.width).toFloat()
                                y = floatPosition(fy, area.height, bar.height).toFloat()
                            },
                            onDragEnd = { save() }, onDragCancel = { save() },
                        ) { change, drag ->
                            change.consume()
                            // la poignée se déplace avec la barre : [drag] reste exprimé par rapport à elle
                            x = (x + drag.x).coerceIn(0f, (area.width - bar.width).coerceAtLeast(0).toFloat())
                            y = (y + drag.y).coerceIn(0f, (area.height - bar.height).coerceAtLeast(0).toFloat())
                            fx = floatFraction(x, area.width, bar.width, fx)
                            fy = floatFraction(y, area.height, bar.height, fy)
                        }
                    },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.DragIndicator, stringResource(R.string.float_move)) }
            }
            val items: @Composable () -> Unit = {
                BarTool(rememberVectorPainter(Icons.Filled.Edit), stringResource(R.string.tool_pen), t.isPen) { onTool(tool.pen) }
                BarTool(rememberVectorPainter(Icons.Filled.BorderColor), stringResource(R.string.tool_highlighter), t == ToolKind.HIGHLIGHTER) { onTool(ToolKind.HIGHLIGHTER) }
                BarTool(painterResource(R.drawable.ic_eraser), stringResource(R.string.tool_eraser), t == ToolKind.ERASER) { onTool(ToolKind.ERASER) }
                BarTool(rememberVectorPainter(Icons.Filled.Gesture), stringResource(R.string.tool_lasso), t == ToolKind.LASSO) { onTool(ToolKind.LASSO) }
                BarTool(rememberVectorPainter(Icons.Filled.TextFields), stringResource(R.string.tool_text), t == ToolKind.TEXT) { onTool(ToolKind.TEXT) }
                BarTool(rememberVectorPainter(Icons.Filled.Category), stringResource(R.string.tool_shape), t == ToolKind.SHAPE) { onTool(ToolKind.SHAPE) }
                IconButton(onUndo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
                IconButton(onRedo, enabled = canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo)) }
                inkPalette.take(4).forEachIndexed { i, c ->
                    val selected = (tool.color xor c) and 0xFFFFFF == 0
                    // le contour de la pastille ne se voit pas sur le vert : même fond clair que l'outil actif
                    Box(Modifier.background(if (selected) Color.White.copy(alpha = 0.85f) else Color.Transparent, RoundedCornerShape(12.dp))) {
                        Swatch(c, stringResource(R.string.editor_color, i + 1), selected) { onColor(c) }
                    }
                }
            }
            // hors du défilement : toujours atteignables, même sur un écran bas
            val ends: @Composable () -> Unit = {
                IconButton({ vertical = !vertical; save() }) {
                    Icon(Icons.Filled.ScreenRotation, stringResource(if (vertical) R.string.float_horizontal else R.string.float_vertical))
                }
                IconButton(onClose) { Icon(Icons.Filled.Close, stringResource(R.string.float_close)) }
            }
            if (vertical) Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                handle()
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { items() }
                ends()
            } else Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                handle()
                Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) { items() }
                ends()
            }
        }
    }
}
