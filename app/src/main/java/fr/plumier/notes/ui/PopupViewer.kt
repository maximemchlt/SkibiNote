package fr.plumier.notes.ui

import android.graphics.RectF
import fr.plumier.notes.canvas.Pressed
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.plumier.notes.R
import fr.plumier.notes.canvas.ImageCache
import fr.plumier.notes.canvas.NoteCanvasView
import fr.plumier.notes.canvas.ScrollPos
import fr.plumier.notes.canvas.PageBackgrounds
import fr.plumier.notes.data.NotesRepository
import fr.plumier.notes.editor.EditorViewModel
import fr.plumier.notes.editor.ScrollSide
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.editor.TextSpec
import fr.plumier.notes.editor.ToolState
import fr.plumier.notes.geometry.isClosed
import fr.plumier.notes.geometry.isPlottable
import fr.plumier.notes.model.DEFAULT_PAPER_COLOR
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.PenAction
import fr.plumier.notes.model.ToolKind
import kotlinx.coroutines.launch
import kotlin.math.min
import kotlin.math.roundToInt

private const val POPUP_MIN_W = 320f // cinq boutons de 48 dp et un bout de titre
private const val POPUP_MIN_H = 240f
private const val RESIZE_STEP = 64f

/** En dp, dans la zone disponible. */
internal data class PopupRect(val x: Float, val y: Float, val w: Float, val h: Float)

/** NaN : valeur de départ (en bas à droite). Sur téléphone, toute la largeur. La fenêtre reste dans la zone. */
internal fun popupRect(x: Float, y: Float, w: Float, h: Float, areaW: Float, areaH: Float, phone: Boolean): PopupRect {
    val width = if (phone) areaW else (if (w.isNaN()) areaW * 0.55f else w).coerceIn(min(POPUP_MIN_W, areaW), areaW)
    val height = (if (h.isNaN()) areaH * (if (phone) 0.5f else 0.55f) else h).coerceIn(min(POPUP_MIN_H, areaH), areaH)
    return PopupRect(
        (if (x.isNaN()) areaW - width else x).coerceIn(0f, areaW - width),
        (if (y.isNaN()) areaH - height else y).coerceIn(0f, areaH - height),
        width, height,
    )
}

/** Fenêtre flottante : un second carnet, dans lequel on écrit avec l'outil de l'écran principal. */
@Composable
internal fun PopupViewer(
    noteId: Long, // carnet affiché dans la fenêtre
    mainNoteId: Long, // carnet de l'écran principal : jamais proposé ni ouvert ici (deux éditeurs sur un carnet s'écraseraient)
    tool: ToolState, settings: Settings, dark: Boolean,
    onErased: () -> Unit,
    onNote: (Long) -> Unit,
    onExpand: (Long) -> Unit,
    onClose: () -> Unit,
) {
    if (noteId == mainNoteId) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    // un par écran principal : pendant une transition, l'écran sortant ne ferme pas le carnet du suivant
    val vm: EditorViewModel = viewModel(key = "popup-$mainNoteId")
    LaunchedEffect(noteId, tool, settings) {
        vm.open(noteId) // sans effet si le carnet est déjà ouvert
        vm.mirror(tool, settings)
    }
    // les traits finis sont déjà en file d'écriture dans le dépôt : fermer n'en perd aucun
    DisposableEffect(Unit) { onDispose { vm.close() } }

    val state by vm.state.collectAsStateWithLifecycle()
    val readOnly by vm.readOnly.collectAsStateWithLifecycle()
    val pages = state.pages
    LaunchedEffect(state.missing) { if (state.missing) onClose() }

    var x by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var y by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var w by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var h by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var current by rememberSaveable(noteId) { mutableIntStateOf(0) }
    var grid by remember(noteId) { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var canvas by remember(noteId) { mutableStateOf<NoteCanvasView?>(null) }
    val scope = rememberCoroutineScope()
    val images = remember { ImageCache(vm.imagesDir, scope) { canvas?.imagesChanged() } }
    val backgrounds = remember { PageBackgrounds(vm.imagesDir) }
    DisposableEffect(backgrounds) { onDispose { backgrounds.close() } }
    val cur = current.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val locked = readOnly || !settings.showAnnotations
    BackHandler(enabled = grid) { grid = false }

    val phone = uiWidthDp() < 600
    val density = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val areaW = maxWidth.value
        val areaH = maxHeight.value
        fun rect() = popupRect(x, y, w, h, areaW, areaH, phone)
        // le coin bas gauche bouge, le bord droit et le haut restent en place
        fun resize(dx: Float, dy: Float) {
            val r = rect()
            val right = r.x + r.w
            val next = popupRect(r.x, r.y, (r.w - dx).coerceAtMost(right), (r.h + dy).coerceAtMost(areaH - r.y), areaW, areaH, phone)
            w = next.w; h = next.h; x = (right - next.w).coerceAtLeast(0f); y = r.y
        }
        val r = rect()
        Surface(
            Modifier.offset { IntOffset(rect().x.dp.roundToPx(), rect().y.dp.roundToPx()) }
                .size(r.w.dp, r.h.dp)
                // empêche les touches de traverser la fenêtre jusqu'au canevas principal
                .pointerInput(Unit) {},
            shape = RoundedCornerShape(12.dp), shadowElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column {
                Surface(color = SimpleBarColor, contentColor = Color.White) {
                    Row(
                        Modifier.fillMaxWidth().height(48.dp).pointerInput(areaW, areaH, phone) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                val now = popupRect(x, y, w, h, areaW, areaH, phone)
                                val moved = popupRect(now.x + drag.x / density, now.y + drag.y / density, w, h, areaW, areaH, phone)
                                x = moved.x; y = moved.y
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { onExpand(noteId) }) { Icon(Icons.Filled.OpenInFull, stringResource(R.string.popup_expand)) }
                        IconButton(onClick = { grid = !grid }, enabled = pages.isNotEmpty()) {
                            Icon(Icons.Filled.GridView, stringResource(R.string.editor_pages))
                        }
                        val choose = stringResource(R.string.popup_choose)
                        Row(
                            Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = choose) { picking = true },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(state.title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Filled.ArrowDropDown, choose)
                        }
                        val white = IconButtonDefaults.iconButtonColors(
                            contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = 0.38f),
                        )
                        IconButton(onClick = { vm.undo() }, enabled = state.canUndo && !locked, colors = white) {
                            Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo))
                        }
                        IconButton(onClick = { vm.redo() }, enabled = state.canRedo && !locked, colors = white) {
                            Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo))
                        }
                        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    // un canevas par carnet : ni caméra ni geste de l'ancien ne passent au suivant
                    key(noteId) {
                        PopupCanvas(
                            vm, tool, settings, dark, locked, images, backgrounds, current = cur,
                            onCanvas = { canvas = it }, onPage = { current = it }, onErased = onErased,
                        )
                    }
                    if (state.loading) CircularProgressIndicator(Modifier.align(Alignment.Center))
                    if (!locked && tool.tool == ToolKind.LASSO && state.canPaste) Box(Modifier.align(Alignment.TopCenter).padding(4.dp)) {
                        Pill {
                            TextButton(
                                onClick = {
                                    vm.paste(cur, canvas?.visibleRect(cur) ?: RectF())
                                },
                                Modifier.heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.popup_paste)) }
                        }
                    }
                    if (grid) PageGrid(pages, cur, images, backgrounds) { i ->
                        grid = false; current = i; canvas?.scrollToPage(i)
                    }
                    if (!phone || areaH > POPUP_MIN_H) ResizeHandle(Modifier.align(Alignment.BottomStart), ::resize, density)
                }
            }
        }
    }
    if (picking) PopupNotePicker(mainNoteId, onPick = { picking = false; onNote(it) }) { picking = false }
}

@Composable
private fun PopupCanvas(
    vm: EditorViewModel, tool: ToolState, settings: Settings, dark: Boolean, locked: Boolean,
    images: ImageCache, backgrounds: PageBackgrounds, current: Int,
    onCanvas: (NoteCanvasView) -> Unit, onPage: (Int) -> Unit, onErased: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val readOnly by vm.readOnly.collectAsStateWithLifecycle()
    val pages = state.pages
    var canvas by remember { mutableStateOf<NoteCanvasView?>(null) }
    var textTarget by remember { mutableStateOf<TextTarget?>(null) }
    var selectionBox by remember { mutableStateOf<RectF?>(null) }
    var scrollPos by remember { mutableStateOf<ScrollPos?>(null) }
    var pressed by remember { mutableStateOf<Pressed?>(null) }
    var pressedBox by remember { mutableStateOf<RectF?>(null) }
    val pdfWords = rememberPdfWords(vm.imagesDir)
    LaunchedEffect(current, pages.size) { pages.getOrNull(current)?.let { pdfWords.of(it.style) } }
    var pickingColor by remember { mutableStateOf(false) }
    var pickingFill by remember { mutableStateOf(false) }
    var plotting by remember { mutableStateOf<Long?>(null) }
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    fun paper(pageId: Long) = pages.firstOrNull { it.id == pageId }?.style?.color ?: DEFAULT_PAPER_COLOR

    // après une rotation, retour à la page quittée
    val start = remember { current }
    LaunchedEffect(canvas, state.loading) { if (!state.loading && start > 0) canvas?.scrollToPage(start) }

    if (!state.loading && !state.missing) AndroidView(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        factory = { ctx -> NoteCanvasView(ctx).also { canvas = it; onCanvas(it) } },
        update = { v ->
            v.horizontal = settings.horizontal
            v.wordsOf = pdfWords::of
            v.onPressed = { pressed = it }
            v.onPressedBox = { r -> pressedBox = r?.let { RectF(it) } }
            v.zoomLocked = settings.zoomLocked
            v.tint = settings.tint
            v.showAnnotations = settings.showAnnotations
            v.pages = pages
            v.images = images
            v.backgrounds = backgrounds
            v.selection = state.selection
            v.tool = tool.tool
            v.color = tool.color
            v.widthDp = tool.widthDp
            v.shapeKind = tool.shapeKind
            v.shapePen = tool.pen
            v.partialErase = tool.partialErase
            v.eraseKinds = tool.eraseKinds
            v.lassoKinds = tool.lassoKinds
            v.fill = tool.shapeFill
            v.straight = tool.straight
            v.onErased = onErased
            v.alignObjects = settings.alignObjects
            v.showClosed = settings.showClosed
            v.eraserRadius = tool.eraserRadius
            v.fingerDraws = settings.fingerDraws
            v.twoFingerUndo = settings.twoFingerUndo
            v.lowerErases = settings.lowerButton == PenAction.ERASER
            v.upperErases = settings.upperButton == PenAction.ERASER
            v.readOnly = locked
            v.recognizeShapes = settings.recognizeShapes
            v.line = tool.line
            v.dash = tool.dash
            v.pressureSens = tool.pressureSens
            v.smoothing = tool.smoothing
            v.dark = dark
            v.accent = accent
            v.onScrollBar = { scrollPos = it }
            v.onSelectionBox = { r -> selectionBox = r?.let { RectF(it) } }
            v.newId = vm::newId
            v.onStrokeFinished = { pid, t, c, w, l, pts -> vm.addStroke(pid, t, c, w, l, pts) }
            v.onShapeFinished = { pid, t, c, w, l, pts, fill ->
                vm.addShape(pid, t, c, w, l, pts, fill)
            }
            v.onEdit = { pid, removed, added -> vm.edit(pid, removed, added) }
            v.onSelect = { vm.select(it) }
            v.onTextTap = { pid, x, y, existing -> textTarget = TextTarget(pid, x, y, existing) }
            v.onTwoFingerDoubleTap = { vm.undo() }
            v.onPageVisible = onPage
        },
    )

    if (!state.loading && !state.missing && settings.scrollBar != ScrollSide.OFF) VerticalScrollBar(
        { scrollPos }, { canvas?.scrollToFraction(it) }, current, pages.size, left = settings.scrollBar == ScrollSide.LEFT,
    )

    pressed?.let { p ->
        SelectionBarHost({ pressedBox }) {
            PressBar(
                p, pages, vm, tool, state.canPaste, readOnly = locked,
                onText = { textTarget = TextTarget(p.pageId, p.x, p.y, null) }, onPhoto = null, onWrite = null,
            ) { canvas?.clearPressed() }
        }
    }
    if (state.selection.isNotEmpty() && !locked && pressed == null) {
        val selected = remember(state.selection, pages) {
            Items(
                pages.flatMap { p -> p.strokes.filter { it.id in state.selection } },
                pages.flatMap { p -> p.images.filter { it.id in state.selection } },
                pages.flatMap { p -> p.texts.filter { it.id in state.selection } },
            )
        }
        val closedShapes = selected.strokes.isNotEmpty() && selected.images.isEmpty() && selected.texts.isEmpty() &&
            selected.strokes.all { it.shape && isClosed(it.points) }
        val text = selected.texts.singleOrNull()?.takeIf { state.selection.size == 1 }
        SelectionBarHost({ selectionBox }) { above ->
            SelectionTools(
                custom = tool.customColors, panelAbove = above,
                color = selected.strokes.firstOrNull()?.color ?: selected.texts.firstOrNull()?.color,
                fill = selected.strokes.firstOrNull()?.fill,
                width = selected.strokes.firstOrNull()?.widthDp,
                highlighter = selected.strokes.firstOrNull()?.tool == ToolKind.HIGHLIGHTER,
                onColor = if (selected.strokes.isEmpty() && selected.texts.isEmpty()) null
                else { c -> vm.recolorSelection(c) },
                onFill = if (closedShapes) { f -> vm.setSelectionFill(f) } else null,
                onWidth = vm::setSelectionWidth,
                onCustomColor = { pickingColor = true }, onCustomFill = { pickingFill = true },
                onCopy = vm::copySelection,
                onCut = { vm.copySelection(); vm.deleteSelection() },
                onDuplicate = vm::duplicateSelection, onDelete = vm::deleteSelection,
                onDrag = { phase, dx, dy -> canvas?.dragSelection(phase, dx, dy) },
                onEditText = text?.let { t ->
                    pages.firstOrNull { p -> p.texts.any { it.id == t.id } }?.let { p -> { textTarget = TextTarget(p.id, t.x, t.y, t) } }
                },
                onPlot = selected.strokes.singleOrNull()?.takeIf { it.isPlottable() }?.let { axes -> { plotting = axes.id } },
            )
        }
    }

    plotting?.takeIf { !locked }?.let { id ->
        val home = pages.firstOrNull { p -> p.strokes.any { it.id == id } }
        val axes = home?.strokes?.firstOrNull { it.id == id }
        if (axes == null) LaunchedEffect(id) { plotting = null } // annulés entre-temps
        else PlotDialog(axes, home.style.color, vm.hasAxisNames(id), onSave = { p, names -> vm.setPlot(id, p, names); plotting = null }) { plotting = null }
    }
    // lecture seule : le canevas n'envoie que les commentaires
    if (readOnly) textTarget?.existing?.takeIf { it.comment }?.let { c -> CommentReadDialog(c.text) { textTarget = null } }
    textTarget?.takeIf { !locked }?.let { target ->
        val ex = target.existing
        val delete = ex?.let { { vm.updateText(it.id, TextSpec("", it.size, it.color, it.font, it.align)) } }
        if (ex?.latex == true) LatexDialog(
            ex.text, ex.size, ex.color, paper(target.pageId),
            onSave = { code, size, _ -> vm.updateLatex(ex.id, code, size) },
            onDismiss = { textTarget = null }, editing = true, onDelete = { vm.updateLatex(ex.id, "", ex.size) },
        ) else if (ex?.comment ?: tool.comment) CommentDialog(
            ex,
            onSave = { body ->
                if (ex == null) vm.addComment(target.pageId, target.x, target.y, body)
                else vm.updateText(ex.id, TextSpec(body, ex.size, ex.color, ex.font, ex.align))
            },
            onDelete = delete, onDismiss = { textTarget = null },
            onClosed = ex?.let { { closed: Boolean, body: String -> vm.setClosed(it.id, closed, body) } },
        ) else TextDialog(
            target, paper(target.pageId), tool,
            onSave = { spec ->
                if (ex == null) vm.addText(target.pageId, target.x, target.y, spec) else vm.updateText(ex.id, spec)
            },
            onDelete = delete, onDismiss = { textTarget = null }, calc = false,
        )
    }
    if (pickingColor) ColorPickerDialog(tool.color, { vm.recolorSelection(it) }) { pickingColor = false }
    if (pickingFill) ColorPickerDialog(tool.color, { vm.setSelectionFill((it and 0xFFFFFF) or 0x55000000) }) { pickingFill = false }
}

@Composable
private fun PageGrid(pages: List<Page>, current: Int, images: ImageCache, backgrounds: PageBackgrounds, onPick: (Int) -> Unit) {
    Surface(Modifier.fillMaxSize().pointerInput(Unit) {}, color = MaterialTheme.colorScheme.surfaceContainer) {
        LazyVerticalGrid(
            GridCells.Adaptive(96.dp), state = rememberLazyGridState(current), contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(pages, key = { _, p -> p.id }) { i, page ->
                val label = stringResource(R.string.editor_page_n, i + 1)
                Column(
                    Modifier.clickable { onPick(i) }.semantics { contentDescription = label },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PageThumb(
                        page, images, backgrounds,
                        Modifier.fillMaxWidth().border(
                            if (i == current) 3.dp else 1.dp,
                            if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    )
                    Text("${i + 1}", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ResizeHandle(modifier: Modifier, onResize: (dx: Float, dy: Float) -> Unit, density: Float) {
    val send by rememberUpdatedState(onResize)
    val label = stringResource(R.string.popup_resize)
    val bigger = stringResource(R.string.popup_bigger)
    val smaller = stringResource(R.string.popup_smaller)
    val line = MaterialTheme.colorScheme.primary
    Box(
        modifier.size(48.dp)
            .semantics {
                contentDescription = label
                customActions = listOf(
                    CustomAccessibilityAction(bigger) { send(-RESIZE_STEP, RESIZE_STEP); true },
                    CustomAccessibilityAction(smaller) { send(RESIZE_STEP, -RESIZE_STEP); true },
                )
            }
            .pointerInput(density) {
                detectDragGestures { change, drag ->
                    change.consume()
                    send(drag.x / density, drag.y / density)
                }
            }
            .drawBehind {
                val s = size.width
                for (k in listOf(0.2f, 0.4f)) drawLine(line, Offset(s * 0.1f, s * (1f - k - 0.1f)), Offset(s * (k + 0.1f), s * 0.9f), 2.dp.toPx())
            },
    )
}

/** Choix du carnet de la fenêtre, sans celui de l'écran principal. */
@Composable
internal fun PopupNotePicker(mainNoteId: Long, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { NotesRepository.get(context) }
    val notes by repo.notes.collectAsStateWithLifecycle(emptyList())
    val others = notes.filter { it.note.id != mainNoteId }
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    val untitled = stringResource(R.string.library_untitled)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.popup_pick_title)) },
        text = {
            if (others.isEmpty()) Text(stringResource(R.string.editor_no_other_notes))
            else LazyColumn {
                items(others, key = { it.note.id }) { n ->
                    Text(
                        listOf(n.note.title, n.note.folder, pluralStringResource(R.plurals.library_pages, n.pageCount, n.pageCount))
                            .filter { it.isNotEmpty() }.joinToString(" · "),
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(n.note.id) }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    creating = true
                    scope.launch { onPick(repo.createNote(untitled, "", coverColors.first(), listOf(Page(0, PageStyle())))) }
                },
                enabled = !creating,
            ) { Text(stringResource(R.string.library_new_note)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}
