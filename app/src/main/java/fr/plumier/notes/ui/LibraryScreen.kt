package fr.plumier.notes.ui

import android.content.ClipDescription
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.plumier.notes.R
import fr.plumier.notes.data.NoteEntity
import fr.plumier.notes.library.FolderInfo
import fr.plumier.notes.library.Folders
import fr.plumier.notes.library.Kind
import fr.plumier.notes.library.LibraryViewModel
import fr.plumier.notes.library.PageResult
import fr.plumier.notes.library.Place
import fr.plumier.notes.library.SortOrder
import fr.plumier.notes.library.Source
import fr.plumier.notes.model.Page
import fr.plumier.notes.text.InkModel
import java.time.LocalDate
import kotlinx.coroutines.launch

/** Couleurs de couverture, dans l'ordre de library_cover_names. */
val coverColors: List<Int> =
    listOf(0xFF1D4ED8, 0xFF15803D, 0xFFDC2626, 0xFFEA580C, 0xFF7C3AED, 0xFFCA8A04, 0xFF0F766E, 0xFF475569)
        .map { it.toInt() }

private const val ALL_NOTES = -1L

private fun placeOf(path: String): Place = if (path.isEmpty()) Place.All else Place.Folder(path)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpen: (noteId: Long, page: Int) -> Unit, assistant: Boolean, onAssistant: (Boolean) -> Unit,
    // [active] faux : écran qui sort pendant la transition, ses retours arrière ne doivent plus agir
    active: Boolean = true,
    vm: LibraryViewModel = viewModel(),
) {
    val templates by vm.templates.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var exportData by remember { mutableStateOf<Pair<String, List<Page>>?>(null) }
    var showRestore by remember { mutableStateOf(false) }
    var showDrive by rememberSaveable { mutableStateOf(false) } // survit au sélecteur de fichiers
    var backupNote by rememberSaveable { mutableStateOf(ALL_NOTES) }
    val pickPdfs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importPdfs(uris) { id -> onOpen(id, 0) }
    }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.backup(backupNote.takeIf { it != ALL_NOTES }, uri)
    }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.restore(uri) }
    val importPdf = { pickPdfs.launch(arrayOf("application/pdf")) }
    val backupName = { "skibinote-${LocalDate.now()}.zip" }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it, duration = SnackbarDuration.Long); vm.messageShown() }
    }

    val notes by vm.visibleNotes.collectAsStateWithLifecycle()
    val hasNotes by vm.hasNotes.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val subfolders by vm.subfolders.collectAsStateWithLifecycle()
    val subjects by vm.subjects.collectAsStateWithLifecycle()
    val place by vm.place.collectAsStateWithLifecycle()
    val pageHits by vm.pageHits.collectAsStateWithLifecycle()
    val inkState by vm.inkModel.collectAsStateWithLifecycle()
    val indexing by vm.indexing.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    // état local : relue à travers le flux du ViewModel, une frappe rapide perdrait des lettres
    var typed by rememberSaveable { mutableStateOf(vm.query.value) }
    val sort by vm.sort.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<NoteEntity, NoteAction>?>(null) }
    var pendingFolder by remember { mutableStateOf<Pair<FolderInfo, FolderAction>?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var moveSelection by rememberSaveable { mutableStateOf(false) }
    var purgeSelection by rememberSaveable { mutableStateOf(false) }
    var askEmptyTrash by rememberSaveable { mutableStateOf(false) }

    val kind by vm.kind.collectAsStateWithLifecycle()
    val listMode by vm.listMode.collectAsStateWithLifecycle()
    val recents by vm.recents.collectAsStateWithLifecycle()
    val favoriteNotes by vm.favoriteNotes.collectAsStateWithLifecycle()
    val favoriteFolders by vm.favoriteFolders.collectAsStateWithLifecycle()
    val trashCount by vm.trashCount.collectAsStateWithLifecycle()

    // sinon le clavier de la recherche revient quand une fenêtre se ferme
    val focus = LocalFocusManager.current
    LaunchedEffect(showCreate || showNewFolder || pending != null || pendingFolder != null || showSettings || showHelp) { focus.clearFocus() }

    val currentFolder = (place as? Place.Folder)?.path ?: ""
    val searching = query.isNotBlank()
    val trash = place == Place.Trash
    val files = place == Place.Files
    // on n'agit que sur les carnets cochés ET visibles : un filtre ne doit pas en cacher un qui serait supprimé
    val chosen = notes.map { it.note.id }.filter { it in selected }

    // grand écran : la barre latérale est fixe ; sinon, un tiroir
    val wide = uiWidthDp() >= 700
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // déclarés hors de la mise en page : la position reste quand la rotation passe de la barre au tiroir
    val grid = rememberLazyGridState()
    // la clé survit à l'ouverture d'un carnet (état enregistré avec l'écran) : au retour sans changement, la position reste
    var scrolledFor by rememberSaveable { mutableStateOf("") }

    fun leaveSelection() { selecting = false; selected = emptyList() }
    fun go(p: Place) {
        leaveSelection()
        focus.clearFocus()
        vm.go(p)
        scope.launch { drawer.close() }
    }
    fun search(q: String) {
        typed = q
        vm.setQuery(q)
        if (q.isNotEmpty() && place == Place.Files) vm.go(Place.All) // « Fichiers » n'a pas de résultats à montrer
    }
    fun moveToTrash(ids: List<Long>) {
        vm.trash(ids)
        leaveSelection()
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(
                context.getString(R.string.home_trashed), context.getString(R.string.undo), duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) vm.untrash(ids)
        }
    }

    // le dernier déclaré passe en premier
    BackHandler(enabled = active && currentFolder.isEmpty() && place != Place.All) { go(Place.All) }
    BackHandler(enabled = active && currentFolder.isNotEmpty()) { go(placeOf(Folders.parent(currentFolder))) }
    BackHandler(enabled = active && selecting) { leaveSelection() }
    BackHandler(enabled = active && assistant) { onAssistant(false) }
    BackHandler(enabled = active && !wide && drawer.isOpen) { scope.launch { drawer.close() } }

    val sidebar: @Composable (Modifier) -> Unit = { modifier ->
        LibrarySidebar(
            place, typed.takeIf { wide }, ::search, hasNotes,
            recents, favoriteNotes, favoriteFolders,
            coverImage = { id, at -> vm.coverImage(id, at) },
            onGo = ::go,
            onOpen = { id -> scope.launch { drawer.close() }; onOpen(id, -1) },
            onDropNoteOnRoot = { vm.move(it, "") },
            onSettings = { showSettings = true },
            onHelp = { showHelp = true },
            onAssistant = { scope.launch { drawer.close() }; onAssistant(!assistant) },
            modifier = modifier,
        )
    }

    val main: @Composable (Modifier) -> Unit = { mainModifier ->
    Scaffold(
        modifier = mainModifier.fillMaxHeight(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        // à côté de la barre latérale, la marge système de gauche est déjà prise par elle
        contentWindowInsets = if (wide) ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Vertical + WindowInsetsSides.End) else ScaffoldDefaults.contentWindowInsets,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (!trash && !files && !selecting) {
                AddMenu(
                    onNewFolder = { showNewFolder = true },
                    onQuickNote = { vm.quickNote { id -> onOpen(id, 0) } },
                    onNewNote = { showCreate = true },
                    onImport = { importPdf() },
                )
            }
        },
        bottomBar = {
            if (selecting) {
                LibrarySelectionBar(
                    trash, enabled = chosen.isNotEmpty(),
                    onMove = { moveSelection = true },
                    onTrash = { moveToTrash(chosen) },
                    onRestore = { vm.untrash(chosen); leaveSelection() },
                    onPurge = { purgeSelection = true },
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Header(
                title = if (selecting) {
                    pluralStringResource(R.plurals.home_selected, chosen.size, chosen.size)
                } else {
                    when (val p = place) {
                        Place.All -> stringResource(R.string.library_documents)
                        Place.Recents -> stringResource(R.string.home_recents)
                        Place.Favorites -> stringResource(R.string.library_favorites)
                        Place.Trash -> stringResource(R.string.home_trash)
                        Place.Files -> stringResource(R.string.home_files)
                        is Place.Subject -> p.name
                        is Place.Folder -> Folders.name(p.path)
                    }
                },
                onMenu = if (wide) null else ({ focus.clearFocus(); scope.launch { drawer.open() } }),
                onBack = if (currentFolder.isEmpty()) null else ({ go(placeOf(Folders.parent(currentFolder))) }),
                // ce qui est affiché : rien pour « Fichiers », en sélection ou quand c'est vide
                count = if (selecting || files) 0 else notes.size +
                    if (!trash && !searching && kind == Kind.ALL) subfolders.size else 0,
                selecting = selecting,
                onSelect = if (files) null else ({ if (selecting) leaveSelection() else selecting = true }),
            )
            if (!wide) SearchField(typed, ::search, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            if (!files) {
                KindBar(kind, vm::setKind, sort, vm::setSort, listMode, vm::setListMode, wide)
            }
            if (place == Place.All && !searching && !hasNotes && folders.isEmpty()) {
                // défilable : sur un petit écran en paysage les boutons restent atteignables
                Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Icon(Icons.Filled.Edit, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.library_empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.library_empty_message),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(16.dp))
                        OutlinedButton(onClick = { importPdf() }) {
                            Icon(Icons.Filled.PictureAsPdf, null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.library_import_pdf))
                        }
                    }
                }
            } else {
                if (subjects.isNotEmpty() && (place == Place.All || place is Place.Subject)) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        subjects.forEach { s ->
                            val on = place == Place.Subject(s)
                            FilterChip(selected = on, onClick = { go(if (on) Place.All else Place.Subject(s)) }, label = { Text(s) })
                        }
                    }
                }
                if (currentFolder.isNotEmpty()) {
                    Breadcrumb(currentFolder, onGo = { go(placeOf(it)) }, onDropNote = vm::move) { showNewFolder = true }
                }
                if (trash && trashCount > 0 && !selecting) {
                    TextButton(
                        onClick = { askEmptyTrash = true },
                        modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.home_empty_trash)) }
                }
                val showFolders = !files && !trash && !searching && kind == Kind.ALL && subfolders.isNotEmpty()
                val scrollKey = "$place|$kind|$query|${subfolders.joinToString { it.path }}|${notes.firstOrNull()?.note?.id}"
                // la grille suit le premier élément visible : sans ce retour en haut, les dossiers restent cachés au-dessus
                LaunchedEffect(scrollKey) {
                    if (scrolledFor != scrollKey) { scrolledFor = scrollKey; grid.scrollToItem(0) }
                }
                val list = listMode && !files
                val phone = uiWidthDp() < 600
                LazyVerticalGrid(
                    columns = if (list) GridCells.Fixed(1) else GridCells.Adaptive(if (phone) 104.dp else 140.dp),
                    state = grid,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    // marge basse : le bouton + ne doit pas masquer la dernière rangée
                    contentPadding = PaddingValues(
                        start = if (phone) 10.dp else 22.dp, top = 14.dp, end = if (phone) 10.dp else 22.dp, bottom = 96.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(if (list) 0.dp else 22.dp),
                ) {
                    if (files) {
                        item { FileTile(R.string.library_import_pdf, Color(0xFF6FA8E8)) { importPdf() } }
                        item { FileTile(R.string.home_drive, Color(0xFF4DB38F)) { showDrive = true } }
                        item {
                            FileTile(R.string.home_backup_all, Color(0xFFE9A23B), enabled = hasNotes) {
                                backupNote = ALL_NOTES; saveBackup.launch(backupName())
                            }
                        }
                        item { FileTile(R.string.home_restore, Color(0xFFE87F93)) { showRestore = true } }
                        return@LazyVerticalGrid
                    }
                    if (searching && (inkState == InkModel.State.MISSING || inkState == InkModel.State.FAILED || inkState == InkModel.State.DOWNLOADING)) {
                        item(key = "ink", span = { GridItemSpan(maxLineSpan) }) {
                            InkCard(inkState == InkModel.State.DOWNLOADING, vm::downloadInkModel)
                        }
                    }
                    if (searching && indexing > 0) {
                        item(key = "indexing", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                pluralStringResource(R.plurals.library_indexing, indexing, indexing),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (showFolders) {
                        items(subfolders, key = { "f:${it.path}" }) { info ->
                            FolderItem(
                                info, list, wide, selecting,
                                onOpen = { go(Place.Folder(info.path)) },
                                onDropNote = { id -> vm.move(id, info.path) },
                                onToggleFavorite = { vm.toggleFolderFavorite(info.path) },
                                onAction = { pendingFolder = info to it },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                    if (searching && notes.isNotEmpty()) {
                        item(key = "h-notes", span = { GridItemSpan(maxLineSpan) }) { SectionTitle(R.string.library_section_notes) }
                    }
                    items(notes, key = { "n:${it.note.id}" }) { summary ->
                        val id = summary.note.id
                        NoteItem(
                            summary, list, wide, trash,
                            checked = if (selecting) id in selected else null,
                            coverImage = { note, at -> vm.coverImage(note, at) },
                            noteSize = { note, at -> vm.noteSize(note, at) },
                            modifier = Modifier.animateItem(),
                            onOpen = { onOpen(id, -1) }, // -1 : là où l'on était
                            onCheck = { selected = if (id in selected) selected - id else selected + id },
                            onToggleFavorite = { vm.toggleFavorite(id) },
                            onAction = { action ->
                                when (action) {
                                    NoteAction.DUPLICATE -> vm.duplicate(id)
                                    NoteAction.EXPORT -> vm.loadForExport(id) { t, p -> exportData = t to p }
                                    NoteAction.BACKUP -> { backupNote = id; saveBackup.launch(backupName()) }
                                    NoteAction.TRASH -> moveToTrash(listOf(id))
                                    NoteAction.RESTORE -> vm.untrash(listOf(id))
                                    else -> pending = summary.note to action
                                }
                            },
                        )
                    }
                    if (searching && pageHits.isNotEmpty()) {
                        item(key = "h-pages", span = { GridItemSpan(maxLineSpan) }) { SectionTitle(R.string.library_section_pages) }
                        itemsIndexed(
                            pageHits,
                            key = { i, h -> "p:$i:${h.noteId}" },
                            span = { _, _ -> GridItemSpan(maxLineSpan) },
                        ) { _, hit -> PageHit(hit) { onOpen(hit.noteId, hit.page) } }
                    }
                    if (notes.isEmpty() && pageHits.isEmpty() && !showFolders) {
                        item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    stringResource(
                                        when {
                                            searching -> R.string.library_no_result
                                            trash -> R.string.home_trash_empty
                                            else -> R.string.library_empty_place
                                        },
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).then(hideBehindAssistant(assistant))) {
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                sidebar(Modifier.width(250.dp))
                main(Modifier.weight(1f))
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawer,
                gesturesEnabled = drawer.isOpen,
                drawerContent = {
                    ModalDrawerSheet(Modifier.width(270.dp), windowInsets = WindowInsets(0, 0, 0, 0)) { sidebar(Modifier.fillMaxWidth()) }
                },
            ) { main(Modifier.fillMaxWidth()) }
        }
    }

    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.CenterEnd) {
        PanelHost(assistant, Modifier) {
            AssistantPanel(
                noteId = null, page = 0, selectedText = null, onOpenPage = onOpen,
                onInsert = null, onNewNote = { title, pages -> vm.createMade(title, pages) { id -> onOpen(id, 0) } },
                onReplaceText = null, onInsertBelow = null,
                onClose = { onAssistant(false) }, modifier = assistantSize(),
            )
        }
    }

    if (showCreate) {
        NewNoteScreen(
            folders, subjects, currentFolder, (place as? Place.Subject)?.name ?: "",
            templates, vm::saveTemplate, vm::deleteTemplate, vm::importBackground,
            onDismiss = { showCreate = false },
        ) { title, folderName, cover, coverFile, style, subject ->
            showCreate = false // tout de suite : un double appui ne doit pas créer deux notes
            vm.create(title, folderName, cover, coverFile, style, subject) { id -> onOpen(id, 0) }
        }
    }

    if (showNewFolder) {
        FolderNameDialog(stringResource(R.string.library_new_folder), "", onDismiss = { showNewFolder = false }) {
            showNewFolder = false
            vm.createFolder(currentFolder, it)
            // depuis les récents, les favoris ou une matière, le nouveau dossier serait invisible
            if (place != Place.All && currentFolder.isEmpty()) go(Place.All)
        }
    }

    if (showSettings) LibrarySettingsDialog { showSettings = false }
    if (showHelp) LibraryHelpDialog { showHelp = false }

    if (moveSelection) {
        MoveDialog(stringResource(R.string.home_move_selection), currentFolder, folders, onDismiss = { moveSelection = false }) {
            vm.moveAll(chosen, it)
            moveSelection = false
            leaveSelection()
        }
    }

    if (purgeSelection) {
        PurgeDialog(
            pluralStringResource(R.plurals.home_purge_title, chosen.size, chosen.size),
            onDismiss = { purgeSelection = false },
        ) {
            vm.deleteForever(chosen)
            purgeSelection = false
            leaveSelection()
        }
    }

    if (askEmptyTrash) {
        PurgeDialog(stringResource(R.string.home_empty_trash_title), onDismiss = { askEmptyTrash = false }) {
            vm.emptyTrash()
            askEmptyTrash = false
        }
    }

    exportData?.let { (title, pages) -> ExportDialog(title, pages, null) { exportData = null } }

    if (showRestore) {
        AlertDialog(
            onDismissRequest = { showRestore = false },
            title = { Text(stringResource(R.string.library_restore)) },
            text = { Text(stringResource(R.string.library_restore_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showRestore = false
                    pickBackup.launch(arrayOf("application/zip", "application/octet-stream"))
                }) { Text(stringResource(R.string.library_restore_choose)) }
            },
            dismissButton = { TextButton(onClick = { showRestore = false }) { Text(stringResource(R.string.library_cancel)) } },
        )
    }

    if (showDrive) DriveDialog(vm, hasNotes, message) { showDrive = false }

    busy?.let {
        AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(32.dp))
                    Text(it)
                }
            },
        )
    }

    pending?.let { (note, action) ->
        val close = { pending = null }
        when (action) {
            NoteAction.RENAME -> RenameDialog(note.title, onDismiss = close) { vm.rename(note.id, it); close() }
            NoteAction.SUBJECT -> SubjectDialog(note.subject, subjects, onDismiss = close) { vm.setSubject(note.id, it); close() }
            NoteAction.MOVE -> MoveDialog(stringResource(R.string.library_move_title), note.folder, folders, onDismiss = close) {
                vm.move(note.id, it); close()
            }
            NoteAction.COVER -> CoverDialog(note.cover, note.coverFile, vm::importBackground, onDismiss = close) { cover, file ->
                vm.setCover(note.id, cover, file); close()
            }
            NoteAction.PURGE -> DeleteDialog(note.title, onDismiss = close) { vm.deleteForever(listOf(note.id)); close() }
            NoteAction.DUPLICATE, NoteAction.EXPORT, NoteAction.BACKUP, NoteAction.TRASH, NoteAction.RESTORE -> close()
        }
    }

    pendingFolder?.let { (info, action) ->
        val close = { pendingFolder = null }
        when (action) {
            FolderAction.RENAME -> FolderNameDialog(stringResource(R.string.library_rename_folder), info.name, onDismiss = close) {
                vm.renameFolder(info.path, it); close()
            }
            // ni lui-même ni ses sous-dossiers : un dossier ne peut pas entrer dans lui-même
            FolderAction.MOVE -> MoveDialog(
                stringResource(R.string.library_move_folder_title), Folders.parent(info.path),
                folders.filter { !Folders.within(it, info.path) }, onDismiss = close,
            ) { vm.moveFolder(info.path, it); close() }
            FolderAction.DELETE -> DeleteFolderDialog(info.name, onDismiss = close) { vm.deleteFolder(info.path); close() }
        }
    }
}

/** Cible d'un carnet glissé : [onNote] reçoit son identifiant, [onHover] dit si le doigt survole la cible. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.noteDropTarget(onNote: (Long) -> Unit, onHover: (Boolean) -> Unit): Modifier {
    val note by rememberUpdatedState(onNote)
    val hover by rememberUpdatedState(onHover)
    val target = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                hover(false)
                val clip = event.toAndroidDragEvent().clipData
                val id = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.toLongOrNull() ?: return false
                note(id)
                return true
            }
            override fun onEntered(event: DragAndDropEvent) = hover(true)
            override fun onExited(event: DragAndDropEvent) = hover(false)
            override fun onEnded(event: DragAndDropEvent) = hover(false)
        }
    }
    return dragAndDropTarget(
        shouldStartDragAndDrop = { it.mimeTypes().contains(ClipDescription.MIMETYPE_TEXT_PLAIN) },
        target = target,
    )
}

@Composable
private fun Breadcrumb(path: String, onGo: (String) -> Unit, onDropNote: (Long, String) -> Unit, onNewFolder: () -> Unit) {
    val levels = remember(path) { path.split(Folders.SEP).runningFold("") { acc, s -> Folders.join(acc, s) }.drop(1) }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            Crumb(stringResource(R.string.library_root), false, { onGo("") }) { onDropNote(it, "") }
            levels.forEach { level ->
                Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Crumb(Folders.name(level), level == path, { onGo(level) }) { onDropNote(it, level) }
            }
        }
        IconButton(onClick = onNewFolder) { Icon(Icons.Filled.CreateNewFolder, stringResource(R.string.library_new_folder)) }
    }
}

@Composable
private fun Crumb(label: String, current: Boolean, onClick: () -> Unit, onDropNote: (Long) -> Unit) {
    var hover by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp).noteDropTarget(onDropNote) { hover = it },
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (hover) colors.primaryContainer else Color.Transparent,
            contentColor = if (current) colors.onSurface else colors.primary,
        ),
    ) { Text(label, fontWeight = if (current) FontWeight.Bold else null, maxLines = 1) }
}

@Composable
private fun SectionTitle(res: Int) {
    Text(stringResource(res), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun InkCard(downloading: Boolean, onEnable: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.library_ink_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.library_ink_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (downloading) {
                Text(stringResource(R.string.library_ink_downloading), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                Button(onClick = onEnable, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.library_ink_enable)) }
            }
        }
    }
}

@Composable
private fun PageHit(hit: PageResult, onClick: () -> Unit) {
    val source = when (hit.source) {
        Source.TYPED -> R.string.library_source_typed
        Source.INK -> R.string.library_source_ink
        Source.DOC -> R.string.library_source_doc
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(hit.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.library_hit_meta, hit.page + 1, stringResource(source)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(highlighted(hit.snippet, hit.ranges), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Les mots trouvés en gras ; les bornes sont recadrées au cas où l'extrait serait plus court que prévu. */
private fun highlighted(text: String, ranges: List<IntRange>): AnnotatedString = buildAnnotatedString {
    append(text)
    ranges.forEach { r ->
        val start = r.first.coerceIn(0, text.length)
        val end = (r.last + 1).coerceIn(start, text.length)
        if (end > start) addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
    }
}

/** Le nom du lieu en grand domine ; à gauche le tiroir et le retour, à droite la sélection. */
@Composable
private fun Header(
    title: String, onMenu: (() -> Unit)?, onBack: (() -> Unit)?, count: Int, selecting: Boolean, onSelect: (() -> Unit)?,
) {
    val phone = uiWidthDp() < 600
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .padding(start = if (onMenu == null && onBack == null) 22.dp else 6.dp, top = 8.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onMenu != null) IconButton(onClick = onMenu) { Icon(LibraryIcons.Menu, stringResource(R.string.home_menu)) }
        if (onBack != null) IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.library_parent_folder))
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = if (phone) 32.sp else 44.sp, lineHeight = if (phone) 40.sp else 52.sp,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (count > 0) Text(
                pluralStringResource(R.plurals.home_elements, count, count),
                style = MaterialTheme.typography.bodyMedium.tnum,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onSelect != null) {
            IconButton(onClick = onSelect) {
                Icon(
                    LibraryIcons.Select, stringResource(if (selecting) R.string.home_select_end else R.string.home_select),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** Onglets Tout / PDF / Carnets, puis le tri et la bascule liste ou grille. */
@Composable
private fun KindBar(
    kind: Kind, onKind: (Kind) -> Unit, sort: SortOrder, onSort: (SortOrder) -> Unit,
    list: Boolean, onList: (Boolean) -> Unit, wide: Boolean,
) {
    // les onglets commencent sous le titre
    Box(Modifier.fillMaxWidth().padding(start = if (wide) 12.dp else 4.dp, end = 10.dp)) {
        Row(Modifier.align(Alignment.CenterStart)) {
            Kind.entries.forEach { k ->
                val label = when (k) {
                    Kind.ALL -> R.string.home_kind_all
                    Kind.PDF -> R.string.home_kind_pdf
                    Kind.NOTES -> R.string.home_kind_notes
                }
                Box(
                    Modifier.selectable(k == kind, role = Role.Tab) { onKind(k) }
                        .heightIn(min = 48.dp).widthIn(min = 48.dp).padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(label),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (k == kind) FontWeight.ExtraBold else FontWeight.Medium,
                        color = if (k == kind) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Row(Modifier.align(Alignment.CenterEnd)) {
            SortMenu(sort, onSort)
            IconButton(onClick = { onList(!list) }) {
                Icon(
                    if (list) LibraryIcons.GridView else LibraryIcons.ListView,
                    stringResource(if (list) R.string.home_show_grid else R.string.home_show_list),
                )
            }
        }
    }
}

@Composable
private fun SortMenu(sort: SortOrder, onSort: (SortOrder) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(LibraryIcons.Sort, stringResource(R.string.library_sort)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SortOrder.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(stringResource(if (s == SortOrder.RECENT) R.string.library_sort_recent else R.string.library_sort_title)) },
                    onClick = { onSort(s); open = false },
                    leadingIcon = { if (s == sort) Icon(Icons.Filled.Check, stringResource(R.string.home_current_sort)) },
                )
            }
        }
    }
}

/** Bouton rond + et son menu. */
@Composable
private fun AddMenu(onNewFolder: () -> Unit, onQuickNote: () -> Unit, onNewNote: () -> Unit, onImport: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FloatingActionButton(
            onClick = { open = true }, shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        ) { Icon(LibraryIcons.Plus, stringResource(R.string.home_add)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            IconMenuItem(LibraryIcons.Files, R.string.library_new_folder) { open = false; onNewFolder() }
            IconMenuItem(LibraryIcons.Pen, R.string.home_quick_note) { open = false; onQuickNote() }
            IconMenuItem(LibraryIcons.Doc, R.string.library_new_note) { open = false; onNewNote() }
            IconMenuItem(LibraryIcons.Share, R.string.library_import_pdf) { open = false; onImport() }
        }
    }
}

/** Actions sur les carnets cochés. */
@Composable
private fun LibrarySelectionBar(
    trash: Boolean, enabled: Boolean,
    onMove: () -> Unit, onTrash: () -> Unit, onRestore: () -> Unit, onPurge: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            val danger = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            val button = Modifier.weight(1f).heightIn(min = 48.dp)
            if (trash) {
                TextButton(onClick = onRestore, enabled = enabled, modifier = button) {
                    Icon(Icons.Filled.Restore, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_restore))
                }
                TextButton(onClick = onPurge, enabled = enabled, modifier = button, colors = danger) {
                    Icon(LibraryIcons.Bin, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_delete_forever))
                }
            } else {
                TextButton(onClick = onMove, enabled = enabled, modifier = button) {
                    Icon(LibraryIcons.Move, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_move))
                }
                TextButton(onClick = onTrash, enabled = enabled, modifier = button, colors = danger) {
                    Icon(LibraryIcons.Bin, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.home_trash))
                }
            }
        }
    }
}

/** Confirmation d'un effacement sans retour. */
@Composable
private fun PurgeDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(stringResource(R.string.home_purge_message)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.home_delete_forever)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
    )
}
