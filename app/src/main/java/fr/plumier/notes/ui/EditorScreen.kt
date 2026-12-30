@file:OptIn(ExperimentalLayoutApi::class)

package fr.plumier.notes.ui

import android.content.ActivityNotFoundException
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import fr.plumier.notes.geometry.Instrument
import fr.plumier.notes.geometry.isClosed
import fr.plumier.notes.geometry.isPlottable
import fr.plumier.notes.model.Items
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import fr.plumier.notes.editor.PenButton
import fr.plumier.notes.editor.PenButtons
import fr.plumier.notes.model.PenAction
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.plumier.notes.R
import fr.plumier.notes.canvas.ImageCache
import fr.plumier.notes.canvas.NoteCanvasView
import fr.plumier.notes.canvas.ScrollPos
import fr.plumier.notes.canvas.PageBackgrounds
import fr.plumier.notes.editor.BarButton
import fr.plumier.notes.editor.EditorViewModel
import fr.plumier.notes.editor.RECENT_SHOWN
import fr.plumier.notes.canvas.Pressed
import fr.plumier.notes.editor.ScrollSide
import fr.plumier.notes.editor.blankStyle
import java.io.File
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.editor.TextSpec
import fr.plumier.notes.editor.ToolState
import fr.plumier.notes.model.DEFAULT_PAPER_COLOR
import fr.plumier.notes.model.PAGE_H
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.ItemKind
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.model.isInk
import fr.plumier.notes.text.TextIndexer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@Composable
fun EditorScreen(
    noteId: Long, startPage: Int, onBack: () -> Unit,
    assistant: Boolean, onAssistant: (Boolean) -> Unit, onOpenNote: (noteId: Long, page: Int) -> Unit,
    // [active] faux : écran qui sort pendant la transition, il ne doit plus réagir (retour, indexation)
    active: Boolean = true,
    // onglets des carnets ouverts, tenus par MainActivity ; [openSeq] change à chaque ouverture demandée
    tabs: List<NoteTab>, openSeq: Int,
    onTab: (NoteTab) -> Unit, onCloseTab: (Long) -> Unit, onDropTab: (Long) -> Unit,
    // un ViewModel par carnet : l'écran sortant garde son carnet pendant que le suivant s'ouvre
    vm: EditorViewModel = viewModel(key = "editor-$noteId"),
) {
    LaunchedEffect(noteId) { vm.open(noteId) }
    // la remise à zéro attend la fin de la transition : l'écran sortant montre son carnet jusqu'au bout (les modifications sont déjà enregistrées une à une)
    DisposableEffect(Unit) { onDispose { vm.close() } }
    val leave = onBack
    val context = LocalContext.current
    // la reconnaissance d'écriture ne doit pas ralentir l'écriture tant que l'éditeur est ouvert
    DisposableEffect(active) {
        if (!active) return@DisposableEffect onDispose {}
        val indexer = TextIndexer.get(context)
        indexer.setPaused(true)
        onDispose { indexer.setPaused(false); indexer.start() }
    }
    val state by vm.state.collectAsStateWithLifecycle()
    val tool by vm.tool.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val readOnly by vm.readOnly.collectAsStateWithLifecycle()
    DisposableEffect(active) {
        if (!active) return@DisposableEffect onDispose {}
        val handler: (PenButton) -> Unit = { vm.penButton(it, inkPalette) }
        PenButtons.handler = handler
        onDispose { if (PenButtons.handler === handler) PenButtons.handler = null }
    }
    val pens by vm.pens.collectAsStateWithLifecycle()
    val simple = settings.simpleBar
    // barre simple : outil dont les options sont affichées (les stylos comptent pour un seul)
    var optionsFor by remember { mutableStateOf<ToolKind?>(null) }
    val optionsKey = if (tool.tool.isInk) ToolKind.PEN else tool.tool
    var showSettings by rememberSaveable { mutableStateOf(false) }
    // saveable : changer la taille de l'interface recrée l'activité, la boîte reste ouverte
    var showCustomize by rememberSaveable { mutableStateOf(false) }
    var showPages by rememberSaveable { mutableStateOf(false) } // gestionnaire de pages, plein écran
    var showSide by rememberSaveable { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var showDisplay by remember { mutableStateOf(false) }
    var uiMode by rememberSaveable { mutableStateOf(UiMode.FULL) }
    // carnet de la fenêtre flottante, -1 : fermée
    var popupNote by rememberSaveable { mutableLongStateOf(-1L) }
    var pickingPopup by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    // index de la page à déplacer vers un autre carnet
    var movingPages by remember { mutableStateOf<List<Long>?>(null) }
    var exportPages by remember { mutableStateOf<List<Long>?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var outlining by remember { mutableStateOf(false) }
    var goingTo by remember { mutableStateOf(false) }
    var changingStyle by remember { mutableStateOf(false) }
    var deletingKinds by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    // sélecteur de couleur demandé par un panneau ; vrai = pour le fond d'une forme
    var pickingFill by remember { mutableStateOf<Boolean?>(null) }
    // ajout en attente d'un sélecteur ou de l'appareil photo : survit à la recréation de l'activité
    var addAt by rememberSaveable { mutableStateOf(InsertAt.AFTER) }
    var addAnchor by rememberSaveable { mutableLongStateOf(0L) }
    var addPdf by rememberSaveable { mutableStateOf(false) }
    var addUris by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var photoUri by rememberSaveable { mutableStateOf("") }
    // page demandée à l'ouverture : atteinte une fois la note chargée, pas à nouveau après une rotation
    var doneSeq by rememberSaveable { mutableIntStateOf(-1) }
    // style en attente de confirmation (il cacherait du contenu) ; vrai = pour toutes les pages
    var pendingStyle by remember { mutableStateOf<Pair<PageStyle, Boolean>?>(null) }
    val templates by vm.templates.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val trashed by vm.trashed.collectAsStateWithLifecycle()
    var textTarget by remember { mutableStateOf<TextTarget?>(null) }
    val latex = remember { LatexUi() }
    var current by rememberSaveable { mutableIntStateOf(0) }
    // (page à montrer, nombre de pages à attendre avant de la montrer)
    var scrollTo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var toastTick by remember { mutableIntStateOf(0) }
    var toastVisible by remember { mutableStateOf(false) }
    var canvas by remember { mutableStateOf<NoteCanvasView?>(null) }
    val scope = rememberCoroutineScope()
    val images = remember { ImageCache(vm.imagesDir, scope) { canvas?.imagesChanged() } }
    val backgrounds = remember { PageBackgrounds(vm.imagesDir) }
    DisposableEffect(backgrounds) { onDispose { backgrounds.close() } }
    val snackbar = remember { SnackbarHostState() }
    val pages = state.pages
    val cur = current.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
    val dark = when (ThemeSetting.mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val selectedText = remember(state.selection, pages) {
        if (state.selection.size != 1) null
        else pages.firstNotNullOfOrNull { p -> p.texts.firstOrNull { it.id in state.selection }?.let { p.id to it } }
    }

    val selectedInk = remember(state.selection, pages) {
        if (state.selection.isEmpty()) null
        else pages.firstNotNullOfOrNull { p -> p.strokes.filter { it.id in state.selection }.takeIf { it.isNotEmpty() } }
    }

    LaunchedEffect(toastTick) {
        if (toastTick > 0) { toastVisible = true; delay(900); toastVisible = false }
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it, duration = androidx.compose.material3.SnackbarDuration.Long); vm.clearError() }
    }
    // l'écran sortant reçoit déjà la demande destinée au suivant : seul l'écran actif la suit
    LaunchedEffect(state.loading, openSeq, active) {
        if (active && !state.loading && doneSeq != openSeq) {
            doneSeq = openSeq
            if (startPage > 0) scrollTo = startPage to 0
        }
    }
    // l'onglet retient titre et page, une fois la page demandée atteinte
    if (active && !state.loading && !state.missing && doneSeq == openSeq && scrollTo == null) {
        LaunchedEffect(noteId, state.title, cur) { onTab(NoteTab(noteId, state.title, cur)) }
    }
    LaunchedEffect(state.missing) { if (state.missing) onDropTab(noteId) }
    // carnets supprimés ou renommés dans la bibliothèque pendant que leur onglet attendait ; une seule lecture suffit
    LaunchedEffect(Unit) {
        val titles = vm.notes.first().associate { it.note.id to it.note.title }
        tabs.forEach { t ->
            val title = titles[t.id]
            if (t.id == noteId) Unit else if (title == null) onDropTab(t.id) else if (title != t.title) onTab(t.copy(title = title))
        }
    }
    // la page ajoutée n'existe dans la vue qu'après la recomposition qui suit l'insertion
    LaunchedEffect(scrollTo, pages.size) {
        scrollTo?.let { (i, n) ->
            if (pages.size >= n) {
                if (i in pages.indices) { canvas?.scrollToPage(i); current = i }
                scrollTo = null
            }
        }
    }
    BackHandler(enabled = active) {
        when {
            assistant -> onAssistant(false)
            showPages -> showPages = false
            showSide -> showSide = false
            searching -> searching = false
            uiMode != UiMode.FULL -> uiMode = UiMode.FULL
            else -> leave()
        }
    }

    var photoAt by remember { mutableStateOf<Pressed?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        // demandée par l'appui long : la photo se pose là
        val at = photoAt?.let { p -> pages.indexOfFirst { it.id == p.pageId }.takeIf { it >= 0 }?.let { i -> i to pressArea(p) } }
        photoAt = null
        if (uri != null) vm.insertImage(uri, at?.first ?: cur, at?.second ?: canvas?.visibleRect(cur) ?: RectF(0f, 0f, PAGE_W, PAGE_H))
    }
    val pickPhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { addPdf = false; addUris = arrayListOf(uri.toString()) }
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) { addPdf = true; addUris = ArrayList(uris.map { it.toString() }) }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken && photoUri.isNotEmpty()) { addPdf = false; addUris = arrayListOf(photoUri) }
    }
    fun place(at: InsertAt) { addAt = at; addAnchor = pages.getOrNull(cur)?.id ?: 0L }
    fun takePhoto(at: InsertAt) {
        place(at)
        val dir = File(context.cacheDir, "photo").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() } // les photos précédentes sont déjà copiées dans l'appli
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", File(dir, "${System.currentTimeMillis()}.jpg"))
        photoUri = uri.toString()
        try {
            camera.launch(uri)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, R.string.editor_no_camera, Toast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            Toast.makeText(context, R.string.editor_no_camera, Toast.LENGTH_LONG).show()
        }
    }
    // après une recréation, le résultat arrive avant que le carnet soit chargé
    LaunchedEffect(addUris, state.loading) {
        if (addUris.isEmpty() || state.loading) return@LaunchedEffect
        val index = pages.indexOfFirst { it.id == addAnchor }.takeIf { it >= 0 } ?: cur
        val uris = addUris.map { Uri.parse(it) }
        addUris = arrayListOf()
        if (addPdf) vm.importPdfs(uris, index, { scrollTo = it to 0 }, addAt)
        else vm.addImagePage(uris.first(), addAt, index) { scrollTo = it to 0 }
    }
    fun trash(ids: List<Long>) {
        val before = pages.take(cur).count { it.id in ids }
        if (ids.size < pages.size) current = cur - before
        vm.trashPages(ids)
    }
    val trashedMessage = state.trashUndo?.let { pluralStringResource(R.plurals.editor_pages_trashed, it.ids.size, it.ids.size) }
    val undoLabel = stringResource(R.string.undo)
    LaunchedEffect(state.trashUndo) {
        val undo = state.trashUndo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(trashedMessage.orEmpty(), undoLabel, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) vm.undoTrash(undo)
        vm.clearTrashUndo()
    }

    // contenu de la sélection, pour la barre qui l'accompagne
    val selected = remember(state.selection, pages) {
        Items(
            pages.flatMap { p -> p.strokes.filter { it.id in state.selection } },
            pages.flatMap { p -> p.images.filter { it.id in state.selection } },
            pages.flatMap { p -> p.texts.filter { it.id in state.selection } },
        )
    }
    val onlyClosedShapes = selected.strokes.isNotEmpty() && selected.images.isEmpty() && selected.texts.isEmpty() &&
        selected.strokes.all { it.shape && isClosed(it.points) }
    var selectionBox by remember { mutableStateOf<RectF?>(null) }
    var scrollPos by remember { mutableStateOf<ScrollPos?>(null) }
    var pressed by remember { mutableStateOf<Pressed?>(null) }
    var pressedBox by remember { mutableStateOf<RectF?>(null) }
    val pdfWords = rememberPdfWords(vm.imagesDir)
    // lus d'avance : l'appui long doit trouver les mots tout de suite
    LaunchedEffect(cur, pages.size) { delay(400); for (i in cur - 1..cur + 1) pages.getOrNull(i)?.let { pdfWords.of(it.style) } }
    var pickingSelectionColor by remember { mutableStateOf(false) }
    var pickingSelectionFill by remember { mutableStateOf(false) }
    var plotting by rememberSaveable { mutableStateOf<Long?>(null) } // axes dont on règle les courbes
    var instrument by rememberSaveable { mutableStateOf<Instrument?>(null) }
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    val screenW = uiWidthDp()
    val hideBehind = hideBehindAssistant(assistant)
    val pillBand = with(LocalDensity.current) { PILL_BAND.toPx() }
    val toggleAssistant = { onAssistant(!assistant); showSide = false }
    // annotations masquées : écrire sans rien voir n'aurait pas de sens
    val locked = readOnly || !settings.showAnnotations
    val onView: (ViewAction) -> Unit = { a ->
        optionsFor = null
        when (a) {
            ViewAction.PAGES -> showPages = true
            ViewAction.POPUP -> if (popupNote >= 0) popupNote = -1L else pickingPopup = true
            ViewAction.UI -> uiMode = uiMode.next()
            ViewAction.SEARCH -> searching = !searching
            ViewAction.DISPLAY -> showDisplay = true
            ViewAction.SIDE -> { showSide = !showSide; onAssistant(false) }
        }
    }
    val displayPanel: (@Composable () -> Unit)? = if (!showDisplay) null else ({
        ViewSettingsPanel(settings, vm::updateSettings, onAll = { showDisplay = false; showSettings = true }) { showDisplay = false }
    })
    val addPage = { showAdd = true }
    val goTo: (Int) -> Unit = { i -> current = i; canvas?.scrollToPage(i) }
    val importPdf = { place(InsertAt.AFTER); pdfPicker.launch(arrayOf("application/pdf")) }
    val pageItems: @Composable ColumnScope.(() -> Unit) -> Unit = { close ->
        pages.getOrNull(cur)?.let { page ->
            PageMenuItems(
                page, cur, pages.size, readOnly, settings.alignObjects, settings.showClosed, close,
                onBookmark = { vm.setBookmark(page.id, it) },
                onCopy = { vm.copyPages(listOf(page.id)) },
                onDuplicate = { vm.duplicatePage(cur); scrollTo = (cur + 1) to (pages.size + 1) },
                onRotate = { vm.rotatePages(listOf(page.id), it) },
                onOutline = { outlining = true },
                onRemoveOutline = { vm.setOutline(page.id, null) },
                onTemplate = { changingStyle = true },
                onGoTo = { goingTo = true },
                onDeleteKinds = { deletingKinds = true },
                onClear = { clearing = true },
                onTrash = { trash(listOf(page.id)) },
                onAlignObjects = { vm.updateSettings(settings.copy(alignObjects = it)) },
                onShowClosed = { vm.updateSettings(settings.copy(showClosed = it)) },
            )
        }
    }
    val toggleFloating = { vm.updateSettings(settings.copy(floatingBar = !settings.floatingBar)) }
    val toggleSimple = { vm.updateSettings(settings.copy(simpleBar = !simple)) }
    val toolPill: @Composable () -> Unit = {
        // rien pour le lasso : ses réglages s'ouvrent en retouchant son bouton
        if (tool.tool != ToolKind.LASSO) ToolPill(
            tool, settings,
            pages.getOrNull(cur)?.style?.color ?: DEFAULT_PAPER_COLOR, vm, onLatex = { latex.typing = true },
            onClearPage = { clearing = true },
        )
    }
    // barre simple : seuls les réglages du texte restent dans une pastille
    val simplePill = tool.tool == ToolKind.TEXT && optionsFor == ToolKind.TEXT
    val simpleBar: @Composable (UiMode) -> Unit = { mode ->
        SimpleBar(
            settings = settings, mode = mode, onView = onView, displayPanel = displayPanel, instrument = instrument, onInstrument = { instrument = it },
            tabs = tabs, activeId = noteId, title = state.title, tool = tool, pens = pens,
            readOnly = readOnly, canUndo = state.canUndo, canRedo = state.canRedo, floating = settings.floatingBar,
            // le texte garde sa pastille ; le panneau du stylo suppose le préréglage en main
            openPanel = optionsFor.takeIf { it == optionsKey && it != ToolKind.TEXT && (it != ToolKind.PEN || pens.current.matches(tool)) },
            panel = {
                SimplePanel(
                    optionsKey, tool, pens, vm, onDismiss = { optionsFor = null },
                    onPickColor = { optionsFor = null; pickingFill = it }, onClearPage = { optionsFor = null; clearing = true },
                )
            },
            onHome = leave, onAddPage = addPage,
            // toucher l'outil déjà actif montre ou cache ses options ; les formes s'ouvrent d'emblée
            onTool = { k ->
                if (tool.tool == k) optionsFor = if (optionsFor == k) null else k
                else { vm.selectTool(k); optionsFor = k.takeIf { it == ToolKind.SHAPE } }
            },
            onToolLong = { k -> if (tool.tool != k) vm.selectTool(k); optionsFor = k },
            onPenLong = { i -> vm.selectPen(i); optionsFor = ToolKind.PEN },
            onPen = { i ->
                if (i == pens.active && pens.current.matches(tool)) optionsFor = if (optionsFor == ToolKind.PEN) null else ToolKind.PEN
                else { vm.selectPen(i); optionsFor = null }
            },
            onAddPen = { vm.addPen(); optionsFor = ToolKind.PEN }, onPhoto = { pickPhoto() },
            onUndo = { vm.undo() }, onRedo = { vm.redo() }, onAssistant = toggleAssistant, onReadOnly = vm::setReadOnly,
            onFloating = toggleFloating, onSimple = toggleSimple, onSettings = { showSettings = true }, onLatex = { latex.typing = true },
            onExport = { showExport = true }, onImportPdf = importPdf, onAddNote = { showNotes = true }, onCustomize = { showCustomize = true },
            onSelectTab = { onOpenNote(it, -1) }, onCloseTab = onCloseTab, onRename = { renaming = true },
            pageItems = pageItems,
        )
    }
    Column(
        // la zone de la barre d'état prend la couleur de la barre du haut
        Modifier.fillMaxSize().background(if (!simple) TabStripColor else if (settings.barThemed) ToolbarColor else SimpleBarColor)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        // la barre simple n'a de pastilles sous elle qu'en lecture seule
        val noBand = uiMode == UiMode.HIDDEN || simple && !locked && uiMode == UiMode.FULL
        // barres en haut ou en bas : deux emplacements autour du canevas, qui garde ainsi le sien (il n'est pas recréé)
        val bars: @Composable () -> Unit = { Column(hideBehind) {
            if (uiMode == UiMode.HIDDEN || simple && uiMode == UiMode.TOOLS) Unit
            else if (simple) simpleBar(UiMode.FULL)
            else {
                if (uiMode == UiMode.FULL) TabStrip(
                    tabs = tabs, activeId = noteId, title = state.title,
                    onHome = leave, onSelect = { onOpenNote(it, -1) }, onClose = onCloseTab, readOnly = readOnly,
                    onRename = { renaming = true }, onExport = { showExport = true },
                    onImportPdf = importPdf, onAddNote = { showNotes = true },
                )
                TopBar(
                    settings = settings, canRedo = state.canRedo, onRedo = { vm.redo() }, onCustomize = { showCustomize = true },
                    tool = tool, compact = screenW < 520, narrow = screenW < 400,
                    onTool = vm::selectTool, onLassoKinds = vm::setLassoKinds, onLatex = { latex.typing = true }, instrument = instrument, onInstrument = { instrument = it },
                    readOnly = readOnly, onReadOnly = { vm.setReadOnly(true) },
                    floating = settings.floatingBar, onFloating = toggleFloating, onSimple = toggleSimple,
                    onPhoto = { pickPhoto() }, onView = onView, displayPanel = displayPanel, onAssistant = toggleAssistant, onSettings = { showSettings = true },
                    onAddPage = addPage,
                    onExport = { showExport = true }, onImportPdf = importPdf, onAddNote = { showNotes = true },
                    pageItems = pageItems,
                )
            }
        } }
        if (!settings.barBottom) bars()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // tout ce qui est derrière les panneaux : masqué à TalkBack quand l'assistant couvre l'écran
            Box(Modifier.fillMaxSize().then(hideBehind)) {
                when {
                    state.missing -> MissingNote(leave)
                    state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else -> AndroidView(
                        // sans clipToBounds, le fond et les traits du canevas débordent sur la barre d'outils
                        modifier = Modifier.fillMaxSize().clipToBounds(),
                        factory = { ctx -> NoteCanvasView(ctx).also { canvas = it } },
                        update = { v ->
                            // le haut de la première page peut descendre sous les pastilles
                            v.topInset = if (noBand) 0f else pillBand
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
                            v.onErased = vm::afterErase
                            v.alignObjects = settings.alignObjects
                            v.showClosed = settings.showClosed
                            v.eraserRadius = tool.eraserRadius
                            v.fingerDraws = settings.fingerDraws
                            v.twoFingerUndo = settings.twoFingerUndo
                            v.lowerErases = settings.lowerButton == PenAction.ERASER
                            v.upperErases = settings.upperButton == PenAction.ERASER
                            v.readOnly = locked
                            v.instrument = instrument
                            v.onInstrument = { instrument = it }
                            v.horizontal = settings.horizontal
                            v.twoPages = settings.twoPages
                            v.wordsOf = pdfWords::of
                            v.onPressed = { pressed = it }
                            v.onPressedBox = { r -> pressedBox = r?.let { RectF(it) } }
                            v.zoomLocked = settings.zoomLocked
                            v.tint = settings.tint
                            v.showAnnotations = settings.showAnnotations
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
                            v.onShapeFinished = { pid, t, c, w, l, pts, fill -> vm.addShape(pid, t, c, w, l, pts, fill) }
                            v.onEdit = { pid, removed, added -> vm.edit(pid, removed, added) }
                            v.onSelect = { vm.select(it) }
                            v.onTextTap = { pid, x, y, existing -> textTarget = TextTarget(pid, x, y, existing) }
                            v.onTwoFingerDoubleTap = { if (vm.undo()) toastTick++ }
                            v.onPageVisible = { current = it }
                        },
                    )
                }
                // pastilles flottantes : annuler / rétablir, puis les réglages de l'outil ; elles ne se chevauchent jamais
                if (uiMode == UiMode.HIDDEN) UiModeButton(Modifier.align(Alignment.TopEnd).padding(8.dp), onView)
                else if (simple && uiMode == UiMode.TOOLS) Column(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
                ) {
                    simpleBar(UiMode.TOOLS)
                    if (simplePill && !locked) toolPill()
                }
                else if (!settings.showAnnotations) Box(Modifier.fillMaxWidth().height(PILL_BAND), contentAlignment = Alignment.Center) {
                    LockPill(R.string.view_notes_hidden, R.string.view_notes_show) { vm.updateSettings(settings.copy(showAnnotations = true)) }
                } else if (readOnly) Box(Modifier.fillMaxWidth().height(PILL_BAND), contentAlignment = Alignment.Center) {
                    LockPill(R.string.read_only, R.string.read_only_edit) { vm.setReadOnly(false) }
                } else if (simple) {
                    if (simplePill) Box(
                        Modifier.fillMaxWidth().height(PILL_BAND).padding(horizontal = 8.dp), contentAlignment = Alignment.Center,
                    ) { toolPill() }
                } else Row(
                    Modifier.fillMaxWidth().height(PILL_BAND).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Pill {
                        IconButton(onClick = { vm.undo() }, enabled = state.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
                        if (BarButton.REDO !in settings.hiddenButtons) IconButton(onClick = { vm.redo() }, enabled = state.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo)) }
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { toolPill() }
                    // contrepoids de la pastille de gauche : la pastille de l'outil reste centrée sur grand écran
                    if (screenW >= 960) Spacer(Modifier.width(if (BarButton.REDO in settings.hiddenButtons) 64.dp else 112.dp))
                }
                // à la sortie, on garde le dernier nombre de pages connu : le fondu ne montre pas « 0 »
                val pageCount = rememberLast(pages.size.takeIf { it > 0 }) ?: 0
                if (!state.loading && !state.missing && settings.scrollBar != ScrollSide.OFF) VerticalScrollBar(
                    { scrollPos }, { canvas?.scrollToFraction(it) }, cur, pageCount,
                    // sans barres, le bouton d'affichage occupe le coin
                    Modifier.padding(top = if (noBand && uiMode != UiMode.HIDDEN) 0.dp else PILL_BAND),
                    left = settings.scrollBar == ScrollSide.LEFT,
                )
                Fade(pages.isNotEmpty() && settings.pagePill, Modifier.align(Alignment.BottomCenter).padding(12.dp)) {
                    PageSlider(cur, pageCount, onGo = goTo, onAskPage = { goingTo = true })
                }
                pressed?.let { p ->
                    SelectionBarHost({ pressedBox }, topInset = PILL_BAND) {
                        PressBar(
                            p, pages, vm, tool, state.canPaste, readOnly = locked,
                            onText = { textTarget = TextTarget(p.pageId, p.x, p.y, null) },
                            onPhoto = { photoAt = p; pickPhoto() },
                            onWrite = { vm.setReadOnly(false); vm.updateSettings(settings.copy(showAnnotations = true)) },
                        ) { canvas?.clearPressed() }
                    }
                }
                if (state.selection.isNotEmpty() && !locked && pressed == null) SelectionBarHost({ selectionBox }, topInset = PILL_BAND) { above ->
                    SelectionTools(
                        custom = tool.customColors, panelAbove = above,
                        color = selected.strokes.firstOrNull()?.color ?: selected.texts.firstOrNull()?.color,
                        fill = selected.strokes.firstOrNull()?.fill,
                        width = selected.strokes.firstOrNull()?.widthDp,
                        highlighter = selected.strokes.firstOrNull()?.tool == ToolKind.HIGHLIGHTER,
                        onColor = if (selected.strokes.isEmpty() && selected.texts.isEmpty()) null else { c -> vm.recolorSelection(c) },
                        onFill = if (onlyClosedShapes) { f -> vm.setSelectionFill(f) } else null,
                        onWidth = vm::setSelectionWidth,
                        onCustomColor = { pickingSelectionColor = true }, onCustomFill = { pickingSelectionFill = true },
                        onCopy = vm::copySelection,
                        onCut = { vm.copySelection(); vm.deleteSelection() },
                        onDuplicate = vm::duplicateSelection, onDelete = vm::deleteSelection,
                        onDrag = { phase, dx, dy -> canvas?.dragSelection(phase, dx, dy) },
                        onEditText = selectedText?.let { (pid, t) -> { textTarget = TextTarget(pid, t.x, t.y, t) } },
                        onLatex = selectedInk?.let { ink -> { latex.ink = ink } },
                        onPlot = selected.strokes.singleOrNull()?.takeIf { it.isPlottable() }?.let { axes -> { plotting = axes.id } },
                    )
                }
                if (!locked && !state.loading && !state.missing) CalcOverlay(vm, canvas)
                if (settings.floatingBar && !locked && !state.loading && !state.missing) FloatingBar(
                    tool, state.canUndo, state.canRedo, onTool = vm::switchTool, onColor = vm::selectColor,
                    onUndo = { vm.undo() }, onRedo = { vm.redo() }, onClose = { vm.updateSettings(settings.copy(floatingBar = false)) },
                )
                Fade(state.busy, Modifier.align(Alignment.Center)) {
                    Surface(
                        Modifier.pointerInput(Unit) {},
                        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp,
                    ) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                            Spacer(Modifier.width(16.dp))
                            Text(stringResource(R.string.editor_importing))
                        }
                    }
                }
                UndoToast(toastVisible, Modifier.align(Alignment.TopCenter).padding(top = PILL_BAND + 8.dp))
            }
            // l'écran sortant d'une transition ne garde pas sa fenêtre
            if (popupNote >= 0 && active && !state.missing) PopupViewer(
                popupNote, noteId, tool, settings, dark, onErased = vm::afterErase,
                onNote = { popupNote = it }, onExpand = { popupNote = -1L; onOpenNote(it, -1) }, onClose = { popupNote = -1L },
            )
            if (searching) NoteSearchBar(noteId, goTo, { searching = false }, Modifier.align(Alignment.TopEnd).padding(8.dp))
            val drawer: @Composable (Boolean) -> Unit = { full ->
                PagesDrawer(
                    pages = pages, current = cur, trashed = trashed, images = images, backgrounds = backgrounds, readOnly = readOnly,
                    onSelect = goTo,
                    onClose = { if (full) showPages = false else showSide = false },
                    onAdd = addPage,
                    onBookmark = vm::setBookmark,
                    onMove = { i, d -> vm.movePage(i, d); if (i == cur) scrollTo = (cur + d) to 0 },
                    onDuplicate = { i -> vm.duplicatePage(i); scrollTo = (i + 1) to (pages.size + 1) },
                    onCopy = vm::copyPages,
                    onRotate = vm::rotatePages,
                    onMoveToNote = { movingPages = it },
                    onExport = { exportPages = it },
                    onTrash = { trash(it) },
                    onRestore = vm::restorePage,
                    onDeleteForever = vm::deleteTrashedPage,
                    onOutline = { outlining = true },
                    full = full,
                )
            }
            PanelHost(showSide, Modifier.align(Alignment.CenterEnd)) { drawer(false) }
            PanelHost(showPages, Modifier.align(Alignment.CenterStart), fromLeft = true) { drawer(true) }
            PanelHost(assistant, Modifier.align(Alignment.CenterEnd)) {
                AssistantPanel(
                    noteId = noteId, page = cur,
                    selectedText = selectedText?.second?.takeIf { !it.comment && !it.latex }?.let { it.id to it.text },
                    onOpenPage = { id, i -> if (id == noteId) scrollTo = i to 0 else onOpenNote(id, i) },
                    onInsert = if (readOnly) null else ({ made -> vm.insertMade(made, cur) { scrollTo = it to 0 } }), onNewNote = null,
                    onReplaceText = if (readOnly) null else vm::replaceText, onInsertBelow = if (readOnly) null else vm::insertBelow,
                    onClose = { onAssistant(false) }, modifier = assistantSize(),
                )
            }
            // au-dessus des volets : « Annuler » reste atteignable
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
        if (settings.barBottom) bars()
    }

    plotting?.takeIf { !locked }?.let { id ->
        val home = pages.firstOrNull { p -> p.strokes.any { it.id == id } }
        val axes = home?.strokes?.firstOrNull { it.id == id }
        if (axes == null) LaunchedEffect(id) { plotting = null } // annulés entre-temps
        else PlotDialog(axes, home.style.color, vm.hasAxisNames(id), onSave = { p, names -> vm.setPlot(id, p, names); plotting = null }) { plotting = null }
    }
    // lecture seule : le canevas n'envoie que les commentaires, et la boîte d'édition ne s'ouvre jamais
    if (readOnly) textTarget?.existing?.takeIf { it.comment }?.let { c -> CommentReadDialog(c.text) { textTarget = null } }
    textTarget?.takeIf { !readOnly }?.let { target ->
        val ex = target.existing
        val delete = ex?.let { { vm.updateText(it.id, TextSpec("", it.size, it.color, it.font, it.align)) } }
        if (ex?.latex == true) LatexDialog(
            ex.text, ex.size, ex.color, pages.firstOrNull { it.id == target.pageId }?.style?.color ?: DEFAULT_PAPER_COLOR,
            onSave = { code, size, _ -> vm.updateLatex(ex.id, code, size) },
            onDismiss = { textTarget = null }, editing = true, onDelete = { vm.updateLatex(ex.id, "", ex.size) },
        ) else if (ex?.comment ?: tool.comment) CommentDialog(
            ex,
            onSave = { text ->
                if (ex == null) vm.addComment(target.pageId, target.x, target.y, text)
                else vm.updateText(ex.id, TextSpec(text, ex.size, ex.color, ex.font, ex.align))
            },
            onDelete = delete, onDismiss = { textTarget = null },
            onClosed = ex?.let { { closed: Boolean, text: String -> vm.setClosed(it.id, closed, text) } },
        ) else TextDialog(
            target, pages.firstOrNull { it.id == target.pageId }?.style?.color ?: DEFAULT_PAPER_COLOR, tool,
            onSave = { spec -> if (ex == null) vm.addText(target.pageId, target.x, target.y, spec) else vm.updateText(ex.id, spec) },
            onDelete = delete,
            onDismiss = { textTarget = null },
            calc = settings.calc,
        )
    }
    if (!readOnly) LatexHost(latex, vm, tool, pages.getOrNull(cur)?.style?.color ?: DEFAULT_PAPER_COLOR, cur) {
        canvas?.visibleRect(cur) ?: RectF(0f, 0f, PAGE_W, PAGE_H)
    }
    pendingStyle?.let { (st, all) ->
        AlertDialog(
            onDismissRequest = { pendingStyle = null },
            title = { Text(stringResource(R.string.editor_shrink_title)) },
            text = { Text(stringResource(R.string.editor_shrink_message)) },
            confirmButton = {
                TextButton(onClick = { if (all) vm.applyStyleToAll(cur, st) else vm.setStyle(cur, st); pendingStyle = null }) {
                    Text(stringResource(R.string.editor_shrink))
                }
            },
            dismissButton = { TextButton(onClick = { pendingStyle = null }) { Text(stringResource(R.string.editor_cancel)) } },
        )
    }
    if (pickingPopup) PopupNotePicker(noteId, { popupNote = it; pickingPopup = false }) { pickingPopup = false }
    if (showExport) ExportDialog(state.title, pages, cur) { showExport = false }
    if (showNotes) NotePickDialog(vm, noteId, stringResource(R.string.editor_pick_note_title), onPick = { id, _ -> vm.importNote(id, cur) { scrollTo = it to 0 } }) { showNotes = false }
    movingPages?.let { ids ->
        NotePickDialog(vm, noteId, stringResource(R.string.editor_move_page_title), onPick = { id, title ->
            current = cur - pages.take(cur).count { it.id in ids }
            vm.movePagesTo(ids, id, title)
        }) { movingPages = null }
    }
    exportPages?.let { ids -> ExportDialog(state.title, pages.filter { it.id in ids }, null) { exportPages = null } }
    val shown = pages.getOrNull(cur)
    if (showAdd && !readOnly && shown != null) {
        val base = shown.style.blankStyle()
        AddPagePanel(
            current = base, recents = recents.filter { it != base }.take(RECENT_SHOWN),
            templates = templates, images = images, backgrounds = backgrounds,
            onAdd = { at, style -> vm.addPage(at, cur, style) { scrollTo = it to 0 } },
            onImage = { at -> place(at); imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onPhoto = { takePhoto(it) },
            onImportPdf = { at -> place(at); pdfPicker.launch(arrayOf("application/pdf")) },
            onPaste = if (state.canPastePages) ({ at -> vm.pastePages(at, cur) { scrollTo = it to 0 } }) else null,
            onSaveTemplate = vm::saveTemplate, onDeleteTemplate = vm::deleteTemplate, onImportBackground = vm::importBackground,
            onDismiss = { showAdd = false },
        )
    }
    if (outlining && shown != null) OutlineDialog(shown.outline.orEmpty(), { vm.setOutline(shown.id, it) }) { outlining = false }
    if (goingTo) GoToPageDialog(pages.size, { current = it; canvas?.scrollToPage(it) }) { goingTo = false }
    if (changingStyle && !readOnly && shown != null) TemplateDialog(
        shown.style, templates, vm::saveTemplate, vm::deleteTemplate, vm::importBackground,
        onConfirm = { st -> if (vm.hidesContent(cur, st, false)) pendingStyle = st to false else vm.setStyle(cur, st) },
        onDismiss = { changingStyle = false },
        onApplyToAll = { st -> if (vm.hidesContent(cur, st, true)) pendingStyle = st to true else vm.applyStyleToAll(cur, st) },
    )
    if (deletingKinds && !readOnly) DeleteKindsDialog({ vm.deleteKinds(cur, it) }) { deletingKinds = false }
    if (clearing && !readOnly) ClearPageDialog({ vm.clearPage(cur) }) { clearing = false }
    pickingFill?.let { forFill -> PanelColorPicker(forFill, tool, vm) { pickingFill = null } }
    if (pickingSelectionColor) ColorPickerDialog(tool.color, { vm.addCustomColor(it); vm.recolorSelection(it) }) { pickingSelectionColor = false }
    if (pickingSelectionFill) ColorPickerDialog(tool.color, { vm.addCustomColor(it); vm.setSelectionFill((it and 0xFFFFFF) or 0x55000000) }) { pickingSelectionFill = false }
    if (showSettings) SettingsDialog(settings, vm::updateSettings, onCustomize = { showSettings = false; showCustomize = true }) { showSettings = false }
    if (showCustomize) CustomizeDialog(settings, vm::updateSettings) { showCustomize = false }
    if (renaming) RenameDialog(state.title, vm::rename) { renaming = false }
}

private val PILL_BAND = 64.dp

@Composable
private fun TopBar(
    settings: Settings, canRedo: Boolean, onRedo: () -> Unit, onCustomize: () -> Unit,
    tool: ToolState, compact: Boolean, narrow: Boolean, onTool: (ToolKind) -> Unit, onLassoKinds: (Set<ItemKind>) -> Unit,
    instrument: Instrument?, onInstrument: (Instrument?) -> Unit,
    onPhoto: () -> Unit, onView: (ViewAction) -> Unit, displayPanel: (@Composable () -> Unit)?, onAssistant: () -> Unit, onSettings: () -> Unit, onAddPage: () -> Unit,
    onExport: () -> Unit, onImportPdf: () -> Unit, onAddNote: () -> Unit,
    readOnly: Boolean, onReadOnly: () -> Unit, floating: Boolean, onFloating: () -> Unit,
    onLatex: () -> Unit, onSimple: () -> Unit, pageItems: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var lassoPanel by remember { mutableStateOf(false) }
    val t = tool.tool
    val hidden = settings.hiddenButtons
    val tools = settings.barTools(t, instrument)
    // très étroit : l'assistant passe dans le menu
    val showAssistant = !narrow && BarButton.ASSISTANT !in hidden
    val showAddPage = !compact && !readOnly && BarButton.ADD_PAGE !in hidden
    val showExport = !compact && BarButton.EXPORT !in hidden
    val shown = (if (compact) listOf(ViewAction.PAGES) else listOf(ViewAction.PAGES, ViewAction.SEARCH, ViewAction.SIDE)).filter { it.button !in hidden }
    Surface(color = ToolbarColor, contentColor = OnToolbarColor) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (ViewAction.PAGES in shown) ViewButton(ViewAction.PAGES, onView)
            if (showAssistant) IconButton(onClick = onAssistant) { Icon(Icons.Filled.AutoAwesome, stringResource(R.string.ai_title)) }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (!readOnly) Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    BarTool(rememberVectorPainter(Icons.Filled.Edit), stringResource(R.string.tool_pen), t.isInk) { if (!t.isInk) onTool(tool.pen) }
                    VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp), color = OnToolbarColor.copy(alpha = 0.4f))
                    tools.forEach { b ->
                        key<Unit>(b) {
                            when (b) {
                                BarButton.ERASER -> BarTool(painterResource(R.drawable.ic_eraser), stringResource(R.string.tool_eraser), t == ToolKind.ERASER) { onTool(ToolKind.ERASER) }
                                BarButton.LASSO -> Box {
                                    BarTool(rememberVectorPainter(Icons.Filled.Gesture), stringResource(R.string.tool_lasso), t == ToolKind.LASSO) {
                                        if (t == ToolKind.LASSO) lassoPanel = true else onTool(ToolKind.LASSO)
                                    }
                                    if (lassoPanel) ToolPanel({ lassoPanel = false }) { LassoPanel(tool.lassoKinds, onLassoKinds) }
                                }
                                BarButton.SHAPE -> BarTool(rememberVectorPainter(Icons.Filled.Category), stringResource(R.string.tool_shape), t == ToolKind.SHAPE) { onTool(ToolKind.SHAPE) }
                                // écran étroit : la photo passe dans le menu
                                BarButton.PHOTO -> if (!compact) IconButton(onClick = onPhoto) { Icon(Icons.Filled.AddPhotoAlternate, stringResource(R.string.editor_insert_photo)) }
                                BarButton.TEXT -> BarTool(rememberVectorPainter(Icons.Filled.TextFields), stringResource(R.string.tool_text), t == ToolKind.TEXT) { onTool(ToolKind.TEXT) }
                                BarButton.INSTRUMENT -> InstrumentButton(instrument, onInstrument)
                                else -> {}
                            }
                        }
                    }
                }
            }
            if (!narrow && !readOnly) IconButton(onClick = onReadOnly) { Icon(Icons.Filled.Visibility, stringResource(R.string.read_only_enter)) }
            if (showAddPage) IconButton(onClick = onAddPage) { Icon(Icons.AutoMirrored.Filled.NoteAdd, stringResource(R.string.editor_add_page)) }
            if (showExport) IconButton(onClick = onExport) { Icon(Icons.Filled.Share, stringResource(R.string.export_title)) }
            (shown - ViewAction.PAGES).forEach { ViewButton(it, onView) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.editor_more)) }
                displayPanel?.invoke()
                EditorMenu(
                    menu, { menu = false }, readOnly, floating, onFloating, simple = false, onSimple = onSimple,
                    views = ViewAction.entries - shown.toSet(), onView = onView,
                    onLatex = onLatex, onImportPdf = onImportPdf, onAddNote = onAddNote, onSettings = onSettings,
                    onAssistant = onAssistant.takeUnless { showAssistant },
                    onReadOnly = onReadOnly.takeIf { narrow && !readOnly },
                    onPhoto = onPhoto.takeIf { (compact || BarButton.PHOTO !in tools) && !readOnly },
                    onAddPage = onAddPage.takeUnless { showAddPage || readOnly },
                    onExport = onExport.takeUnless { showExport },
                    // sans son bouton dans la pastille, rétablir se fait d'ici
                    onRedo = onRedo.takeIf { BarButton.REDO in hidden && !readOnly }, canRedo = canRedo,
                    tools = if (readOnly) emptyList() else settings.toolOrder - tools.toSet(),
                    onTool = onTool, onInstrument = onInstrument, onCustomize = onCustomize,
                    pageItems = pageItems,
                )
            }
        }
    }
}

/** Outil de la barre : l'actif est sur un fond clair arrondi, icône vert foncé. Cible de 48 dp. */
@Composable
internal fun BarTool(icon: Painter, label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).background(if (selected) Color.White.copy(alpha = 0.85f) else Color.Transparent, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, tint = if (selected) TabStripColor else OnToolbarColor) }
    }
}

// Fonction séparée : dans le Column, l'AnimatedVisibility de ColumnScope serait choisi à tort (receveur implicite interdit).
@Composable
private fun UndoToast(visible: Boolean, modifier: Modifier) {
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
            Text(stringResource(R.string.undo_toast), Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
        }
    }
}

/** Dernière valeur non nulle : le contenu d'un élément qui disparaît ne doit pas changer pendant le fondu. */
@Composable
private fun <T : Any> rememberLast(value: T?): T? {
    val holder = remember { arrayOfNulls<Any>(1) }
    if (value != null) holder[0] = value
    @Suppress("UNCHECKED_CAST")
    return holder[0] as T?
}

/** Apparition et disparition courtes ; fonction séparée pour la même raison que [UndoToast]. */
@Composable
private fun Fade(visible: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    AnimatedVisibility(visible = visible, modifier = modifier, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) { content() }
}

/** Téléphone : l'assistant couvre tout l'écran, ce qui est dessous ne doit plus être lu par TalkBack. */
@Composable
fun hideBehindAssistant(assistant: Boolean): Modifier =
    if (assistant && uiWidthDp() < 700) Modifier.clearAndSetSemantics {} else Modifier

/** Panneau à droite sur tablette, tout l'écran sur un écran étroit. */
@Composable
fun assistantSize(): Modifier =
    if (uiWidthDp() >= 700) Modifier.width(420.dp).fillMaxHeight() else Modifier.fillMaxSize()

@Composable
fun PanelHost(visible: Boolean, modifier: Modifier, fromLeft: Boolean = false, content: @Composable () -> Unit) {
    val side = if (fromLeft) -1 else 1
    AnimatedVisibility(
        visible = visible, modifier = modifier,
        enter = slideInHorizontally(tween(220)) { it * side } + fadeIn(tween(220)),
        exit = slideOutHorizontally(tween(180)) { it * side } + fadeOut(tween(180)),
    ) { content() }
}

/** Autres carnets de la bibliothèque : le choix copie leurs pages après la page courante. */
@Composable
private fun NotePickDialog(vm: EditorViewModel, noteId: Long, title: String, onPick: (Long, String) -> Unit, onDismiss: () -> Unit) {
    val notes by vm.notes.collectAsStateWithLifecycle(emptyList())
    val others = notes.filter { it.note.id != noteId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (others.isEmpty()) Text(stringResource(R.string.editor_no_other_notes))
            else LazyColumn {
                items(others, key = { it.note.id }) { n ->
                    Text(
                        listOf(n.note.title, n.note.folder, pluralStringResource(R.plurals.library_pages, n.pageCount, n.pageCount))
                            .filter { it.isNotEmpty() }.joinToString(" · "),
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onPick(n.note.id, n.note.title); onDismiss() }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

@Composable
private fun MissingNote(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.editor_missing))
        Spacer(Modifier.height(12.dp))
        Button(onClick = onBack) { Text(stringResource(R.string.editor_back)) }
    }
}

@Composable
private fun RenameDialog(title: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_rename_title)) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(stringResource(R.string.editor_note_name)) })
        },
        confirmButton = {
            TextButton(onClick = { onSave(text); onDismiss() }, enabled = text.isNotBlank()) { Text(stringResource(R.string.editor_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

@Composable
private fun SettingsDialog(s: Settings, onChange: (Settings) -> Unit, onCustomize: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onCustomize, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.customize_open)) }
                SwitchRow(stringResource(R.string.setting_finger), s.fingerDraws) { onChange(s.copy(fingerDraws = it)) }
                SwitchRow(stringResource(R.string.setting_two_finger_undo), s.twoFingerUndo) { onChange(s.copy(twoFingerUndo = it)) }
                PenButtonSettings(s, onChange)
                SwitchRow(stringResource(R.string.float_setting), s.floatingBar) { onChange(s.copy(floatingBar = it)) }
                SwitchRow(stringResource(R.string.setting_shapes), s.recognizeShapes) { onChange(s.copy(recognizeShapes = it)) }
                SwitchRow(stringResource(R.string.calc_setting), s.calc) { onChange(s.copy(calc = it)) }
            }
        },
    )
}

@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onChecked)
    }
}
