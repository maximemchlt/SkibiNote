package fr.plumier.notes.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.canvas.ImageCache
import fr.plumier.notes.canvas.PageBackgrounds
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class PagesTab(val icon: ImageVector, @StringRes val label: Int) {
    THUMBS(Icons.Filled.GridView, R.string.pages_tab_thumbs),
    OUTLINE(Icons.AutoMirrored.Filled.Toc, R.string.pages_tab_outline),
    BOOKMARKS(Icons.Filled.BookmarkBorder, R.string.pages_tab_bookmarks),
    ANNOTATIONS(Icons.Filled.EditNote, R.string.nav_tab_annotations),
}

/**
 * Volet des pages, l'appelant choisit le côté. La largeur se règle seule : ne pas l'imposer dans [modifier].
 * [full] = gestionnaire de pages sur tout l'écran ; [onOutline] agit sur la page courante.
 * [onRotate] reçoit des quarts de tour horaires (1, 2 ou 3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PagesDrawer(
    pages: List<Page>,
    current: Int,
    trashed: List<Page>,
    images: ImageCache,
    backgrounds: PageBackgrounds,
    readOnly: Boolean,
    onSelect: (Int) -> Unit,
    onClose: () -> Unit,
    onAdd: () -> Unit,
    onBookmark: (pageId: Long, on: Boolean) -> Unit,
    onMove: (index: Int, delta: Int) -> Unit,
    onDuplicate: (index: Int) -> Unit,
    onCopy: (pageIds: List<Long>) -> Unit,
    onRotate: (pageIds: List<Long>, quarters: Int) -> Unit,
    onMoveToNote: (pageIds: List<Long>) -> Unit,
    onExport: (pageIds: List<Long>) -> Unit,
    onTrash: (pageIds: List<Long>) -> Unit,
    onRestore: (pageId: Long) -> Unit,
    onDeleteForever: (pageId: Long) -> Unit,
    full: Boolean = false,
    onOutline: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var tab by remember { mutableStateOf(PagesTab.THUMBS) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var inTrash by remember { mutableStateOf(false) }
    var forever by remember { mutableStateOf<Long?>(null) }
    var annotatedOnly by remember { mutableStateOf(false) }
    val view = if (full) PagesTab.THUMBS else tab
    // une page disparue (corbeille, annulation) ne doit plus compter, ni revenir cochée
    LaunchedEffect(pages) { selected = selected.intersect(pages.mapTo(HashSet()) { it.id }) }
    // pages à l'écran du gestionnaire : « Tout sélectionner » ne coche jamais une page cachée par le filtre
    val filtered = full && annotatedOnly
    val pool = if (filtered) pages.filter { it.strokes.isNotEmpty() || it.texts.isNotEmpty() || it.images.isNotEmpty() } else pages
    val poolIds = pool.mapTo(HashSet()) { it.id }
    val chosen = pages.filter { it.id in selected }.map { it.id }
    val trashView = inTrash && !readOnly
    fun endSelection() { selecting = false; selected = emptySet() }
    // déclaré avant : la sélection et la corbeille se ferment en premier
    BackHandler(enabled = full) { onClose() }
    BackHandler(enabled = selecting || trashView) { endSelection(); inTrash = false }

    BoxWithConstraints(modifier.fillMaxHeight()) {
        Surface(
            // l'écouteur vide empêche les touches de traverser le volet jusqu'au canevas
            Modifier.width(if (full || uiWidthDp() < 520) maxWidth else 320.dp).fillMaxHeight().pointerInput(Unit) {},
            color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 2.dp, shadowElevation = 8.dp,
        ) {
            Column {
                when {
                    trashView -> Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { inTrash = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.pages_back)) }
                        Text(stringResource(R.string.pages_trash_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                    }
                    selecting -> SelectionBar(
                        count = chosen.size, total = pool.size,
                        removable = chosen.size in 1 until pages.size, // il doit rester au moins une page dans le carnet
                        readOnly = readOnly,
                        onAll = { selected = if (chosen.size == pool.size) emptySet() else pool.mapTo(HashSet()) { it.id } },
                        onCancel = ::endSelection,
                        onRotate = { onRotate(chosen, it) },
                        onCopy = { onCopy(chosen); endSelection() },
                        onTrash = { onTrash(chosen); endSelection() },
                        onExport = { onExport(chosen); endSelection() },
                        onMove = { onMoveToNote(chosen); endSelection() },
                    )
                    full -> Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close)) }
                        Text(stringResource(R.string.nav_pages_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = { selecting = true }) {
                            Icon(Icons.Filled.CheckCircleOutline, stringResource(R.string.pages_select))
                        }
                    }
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selecting = true; tab = PagesTab.THUMBS }) {
                            Icon(Icons.Filled.CheckCircleOutline, stringResource(R.string.pages_select))
                        }
                        PrimaryTabRow(tab.ordinal, Modifier.weight(1f), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                            PagesTab.entries.forEach { t ->
                                Tab(tab == t, { tab = t }, icon = { Icon(t.icon, stringResource(t.label)) })
                            }
                        }
                        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                    }
                }
                if (full && !trashView) Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // changer de filtre annule la sélection : aucune page cochée ne doit rester cachée
                    FilterChip(!annotatedOnly, { annotatedOnly = false; selected = emptySet() }, { Text(stringResource(R.string.nav_filter_all)) })
                    FilterChip(annotatedOnly, { annotatedOnly = true; selected = emptySet() }, { Text(stringResource(R.string.nav_filter_annotated)) })
                }
                HorizontalDivider()

                val content = Modifier.weight(1f).fillMaxWidth()
                when {
                    trashView -> if (trashed.isEmpty()) EmptyText(R.string.pages_trash_empty, content) else LazyVerticalGrid(
                        if (full) GridCells.Adaptive(150.dp) else GridCells.Fixed(2), content, contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(trashed, key = { it.id }) { p ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                PageThumb(p, images, backgrounds, Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small))
                                TextButton(onClick = { onRestore(p.id) }, Modifier.heightIn(min = 48.dp)) {
                                    Text(stringResource(R.string.pages_restore))
                                }
                                TextButton(
                                    onClick = { forever = p.id }, Modifier.heightIn(min = 48.dp),
                                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                ) { Text(stringResource(R.string.pages_delete_forever), textAlign = TextAlign.Center) }
                            }
                        }
                    }
                    view == PagesTab.ANNOTATIONS -> AnnotationList(pages, current, onSelect, content)
                    view == PagesTab.OUTLINE -> {
                        val entries = pages.withIndex().filter { it.value.outline != null }
                        if (entries.isEmpty()) EmptyText(R.string.pages_no_outline, content) else LazyColumn(content) {
                            itemsIndexed(entries, key = { _, e -> e.value.id }) { _, (i, p) ->
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                        .selectable(i == current, role = Role.Button) { onSelect(i) }
                                        .background(if (i == current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(p.outline.orEmpty(), Modifier.weight(1f).padding(end = 12.dp))
                                    Text("${i + 1}", style = MaterialTheme.typography.titleMedium.tnum)
                                }
                            }
                        }
                    }
                    else -> {
                        val shown = pages.withIndex().filter { (_, p) -> if (filtered) p.id in poolIds else view == PagesTab.THUMBS || p.bookmark }
                        // un état par onglet et par filtre, ouvert sur la page courante
                        val grid = key(view, filtered) {
                            rememberLazyGridState(if (view == PagesTab.THUMBS && !filtered) current.coerceAtLeast(0) else 0)
                        }
                        if (shown.isEmpty() && filtered) EmptyText(R.string.nav_no_annotated, content)
                        else if (shown.isEmpty() && view == PagesTab.BOOKMARKS) EmptyText(R.string.pages_no_bookmarks, content)
                        else LazyVerticalGrid(
                            if (full) GridCells.Adaptive(150.dp) else GridCells.Fixed(2), content, grid, PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(shown, key = { it.value.id }) { (i, p) ->
                                PageCell(
                                    index = i, page = p, count = pages.size, current = i == current, images = images, backgrounds = backgrounds,
                                    readOnly = readOnly, selecting = selecting, checked = p.id in selected,
                                    onClick = { if (selecting) { selected = if (p.id in selected) selected - p.id else selected + p.id } else { onSelect(i); if (full) onClose() } },
                                    onLongClick = {
                                        // coche la page ; depuis les signets, on rejoint les miniatures comme avec le bouton
                                        selecting = true
                                        tab = PagesTab.THUMBS
                                        selected = selected + p.id
                                    },
                                    onBookmark = { onBookmark(p.id, !p.bookmark) },
                                    onMove = { onMove(i, it) },
                                    onDuplicate = { onDuplicate(i) },
                                    onCopy = { onCopy(listOf(p.id)) },
                                    onRotate = { onRotate(listOf(p.id), it) },
                                    onMoveToNote = { onMoveToNote(listOf(p.id)) },
                                    onTrash = { onTrash(listOf(p.id)) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }

                val page = pages.getOrNull(current)
                if (!readOnly && !trashView && page != null && (view == PagesTab.OUTLINE || view == PagesTab.BOOKMARKS) && !selecting) {
                    val outline = view == PagesTab.OUTLINE
                    TextButton(
                        onClick = { if (outline) onOutline() else onBookmark(page.id, !page.bookmark) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(when {
                            outline && page.outline == null -> R.string.pages_outline_add
                            outline -> R.string.pages_outline_edit
                            page.bookmark -> R.string.pages_bookmark_remove
                            else -> R.string.pages_bookmark_add
                        }))
                    }
                }

                if (!readOnly && !selecting && !trashView) {
                    HorizontalDivider()
                    TextButton(onClick = { inTrash = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.Delete, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.pages_trash, trashed.size))
                    }
                    FilledTonalButton(onClick = onAdd, Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 12.dp).padding(bottom = 8.dp)) {
                        Icon(Icons.Filled.Add, null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.editor_add_page))
                    }
                }
            }
        }
    }

    forever?.let { id ->
        ConfirmDialog(
            title = R.string.pages_delete_forever_title, message = R.string.pages_delete_forever_message,
            confirm = R.string.pages_delete_forever, onConfirm = { onDeleteForever(id); forever = null }, onDismiss = { forever = null },
        )
    }
}

@Composable
private fun EmptyText(@StringRes id: Int, modifier: Modifier) =
    Box(modifier.padding(24.dp)) { Text(stringResource(id), style = MaterialTheme.typography.bodyMedium) }

@Composable
private fun SelectionBar(
    count: Int, total: Int, removable: Boolean, readOnly: Boolean, onAll: () -> Unit, onCancel: () -> Unit, onRotate: (Int) -> Unit,
    onCopy: () -> Unit, onTrash: () -> Unit, onExport: () -> Unit, onMove: () -> Unit,
) {
    var rotate by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val any = count > 0
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onAll) {
                val all = count == total
                Icon(
                    if (all) Icons.Filled.Deselect else Icons.Filled.SelectAll,
                    stringResource(if (all) R.string.pages_deselect_all else R.string.pages_select_all),
                )
            }
            Text(pluralStringResource(R.plurals.pages_selected, count, count), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = onCancel, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.editor_cancel)) }
        }
        Row(Modifier.fillMaxWidth()) {
            if (!readOnly) Box(Modifier.weight(1f)) {
                BarAction(Icons.Filled.RotateRight, R.string.pages_rotate, any) { rotate = true }
                DropdownMenu(rotate, { rotate = false }) { RotateItems { rotate = false; onRotate(it) } }
            }
            Box(Modifier.weight(1f)) { BarAction(Icons.Filled.ContentCopy, R.string.pages_copy, any, onClick = onCopy) }
            if (!readOnly) Box(Modifier.weight(1f)) {
                BarAction(Icons.Filled.Delete, R.string.pages_to_trash, removable, danger = true, onClick = onTrash)
            }
            Box(Modifier.weight(1f)) {
                BarAction(Icons.Filled.MoreHoriz, R.string.pages_more, any) { more = true }
                DropdownMenu(more, { more = false }) {
                    PageAction(R.string.pages_export, Icons.Filled.IosShare) { more = false; onExport() }
                    if (!readOnly) PageAction(R.string.pages_move, Icons.AutoMirrored.Filled.DriveFileMove, removable) { more = false; onMove() }
                }
            }
        }
    }
}

@Composable
private fun BarAction(icon: ImageVector, @StringRes label: Int, enabled: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    TextButton(
        onClick, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled, shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(4.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null)
            Text(stringResource(label), style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageCell(
    index: Int, page: Page, count: Int, current: Boolean, images: ImageCache, backgrounds: PageBackgrounds,
    readOnly: Boolean, selecting: Boolean, checked: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onBookmark: () -> Unit,
    onMove: (Int) -> Unit, onDuplicate: () -> Unit, onCopy: () -> Unit, onRotate: (Int) -> Unit,
    onMoveToNote: () -> Unit, onTrash: () -> Unit, modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    var rotating by remember { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.small
    val label = stringResource(R.string.editor_page_n, index + 1)
    val selectLabel = stringResource(R.string.pages_select)
    fun act(action: () -> Unit) { menu = false; action() }
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            PageThumb(
                page, images, backgrounds,
                Modifier.fillMaxWidth().clip(shape)
                    .border(if (current) 3.dp else 1.dp, if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
                    .combinedClickable(
                        role = if (selecting) Role.Checkbox else Role.RadioButton,
                        onLongClickLabel = selectLabel, onLongClick = onLongClick, onClick = onClick,
                    )
                    .semantics {
                        contentDescription = label
                        if (selecting) toggleableState = ToggleableState(checked) else selected = current
                    },
            )
            val bookmarkLabel = stringResource(if (page.bookmark) R.string.pages_bookmark_remove else R.string.pages_bookmark_add)
            val bookmarkIcon = if (page.bookmark) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder
            val tint = if (page.bookmark) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            if (!readOnly && !selecting) IconButton(onClick = onBookmark, Modifier.align(Alignment.TopEnd)) {
                Icon(bookmarkIcon, bookmarkLabel, tint = tint)
            } else if (page.bookmark) Icon(bookmarkIcon, null, Modifier.align(Alignment.TopEnd).padding(12.dp), tint = tint)
            if (selecting) Icon(
                if (checked) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                Modifier.align(Alignment.BottomCenter).padding(8.dp).size(32.dp),
                tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            )
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${index + 1}", Modifier.weight(1f).padding(start = 4.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.headlineSmall.tnum, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!selecting) Box {
                IconButton(onClick = { menu = true; rotating = false }) {
                    Icon(Icons.Filled.MoreHoriz, stringResource(R.string.editor_page_menu, index + 1))
                }
                DropdownMenu(menu, { menu = false }) {
                    if (rotating) RotateItems { act { onRotate(it) } } else {
                        if (!readOnly) {
                            PageAction(R.string.editor_move_up, Icons.Filled.ArrowUpward, index > 0) { act { onMove(-1) } }
                            PageAction(R.string.editor_move_down, Icons.Filled.ArrowDownward, index < count - 1) { act { onMove(1) } }
                            PageAction(R.string.editor_duplicate, Icons.Filled.LibraryAdd) { act(onDuplicate) }
                        }
                        PageAction(R.string.pages_copy, Icons.Filled.ContentCopy) { act(onCopy) }
                        if (!readOnly) {
                            PageAction(R.string.pages_rotate, Icons.Filled.RotateRight) { rotating = true }
                            PageAction(R.string.editor_move_page, Icons.AutoMirrored.Filled.DriveFileMove, count > 1) { act(onMoveToNote) }
                            PageAction(R.string.pages_trash_page, Icons.Filled.Delete, count > 1, danger = true) { act(onTrash) }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Miniature calculée hors du fil principal, uniquement quand la page change. Le fond n'est rendu que si le style change ;
 * les deux calculs s'arrêtent quand la miniature quitte l'écran.
 */
@Composable
internal fun PageThumb(page: Page, images: ImageCache, backgrounds: PageBackgrounds, modifier: Modifier) {
    val bg by produceState<Pair<PageStyle, Bitmap?>?>(null, page.style) {
        val st = page.style
        value = st to (if (st.bg == null) null else withContext(Dispatchers.Default) { runCatching { backgrounds.render(st, 400) }.getOrNull() })
    }
    val bmp by produceState<ImageBitmap?>(null, page, bg) {
        val b = bg?.takeIf { it.first == page.style } ?: return@produceState
        value = withContext(Dispatchers.Default) {
            PageRenderer.thumbnail(page, 400, { images.loadNow(it) }, b.second).asImageBitmap()
        }
    }
    Box(modifier.aspectRatio(PAGE_W / page.style.h).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize()) }
    }
}
