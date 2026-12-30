package fr.plumier.notes.ui

import android.content.ClipData
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Point
import android.view.View
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.data.NoteSummary
import fr.plumier.notes.library.FolderInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal enum class NoteAction { RENAME, SUBJECT, DUPLICATE, MOVE, COVER, EXPORT, BACKUP, TRASH, RESTORE, PURGE }

internal enum class FolderAction { RENAME, MOVE, DELETE }

private val folderColors =
    listOf(0xFFE9A23B, 0xFFE87F93, 0xFF6FA8E8, 0xFF4DB38F, 0xFF9A86D8).map { it.toInt() }

/** Couleur d'un dossier : la même à chaque lancement, tirée de son chemin. */
internal fun folderColor(path: String): Int = folderColors[Math.floorMod(path.hashCode(), folderColors.size)]

/** Taille à afficher : nombre et « en mégaoctets ? » ; l'unité vient des ressources. */
internal fun sizeValue(bytes: Long): Pair<String, Boolean> =
    if (bytes < 999_500) maxOf(1L, (bytes + 500) / 1000).toString() to false
    else String.format(Locale.FRENCH, "%.1f", bytes / 1_000_000.0) to true

private val shortDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")

private fun dateLabel(millis: Long): String = shortDate.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/**
 * Miniature d'un carnet : couverture dessinée ou image telle quelle ; sinon aperçu de la première page
 * (avec la reliure de couleur, sauf pour un PDF).
 */
@Composable
internal fun NoteCover(
    summary: NoteSummary, coverImage: suspend (noteId: Long, updatedAt: Long) -> Bitmap?,
    modifier: Modifier = Modifier, spine: Dp = 9.dp,
) {
    val note = summary.note
    if (note.coverFile != null || isDrawnCover(note.cover)) {
        CoverArt(note.cover, note.coverFile, modifier)
        return
    }
    // recalculé quand le carnet change ; l'ancien reste affiché en attendant le nouveau
    val preview by produceState<ImageBitmap?>(null, note.id, note.updatedAt) {
        value = coverImage(note.id, note.updatedAt)?.asImageBitmap()
    }
    val tint = coverTint(note.cover)
    Box(modifier) {
        Crossfade(preview, Modifier.fillMaxSize(), animationSpec = tween(200), label = "cover") { img ->
            when {
                // la page reste du papier même en mode sombre
                img != null -> Box(Modifier.fillMaxSize().background(Color.White)) {
                    Image(
                        img, null, Modifier.fillMaxSize().padding(start = if (summary.isPdf) 0.dp else spine),
                        alignment = Alignment.TopStart, contentScale = ContentScale.Crop,
                    )
                }
                summary.isPdf -> Box(Modifier.fillMaxSize().background(Color.White))
                else -> CoverArt(note.cover, null, Modifier.fillMaxSize())
            }
        }
        if (!summary.isPdf && preview != null) Box(Modifier.width(spine).fillMaxHeight().background(lerp(tint, Color.Black, 0.3f)))
    }
}

/** Petite couverture qui suit le doigt pendant le glisser. */
private class CoverShadow(view: View, private val color: Int) : View.DragShadowBuilder(view) {
    private val dp = view.resources.displayMetrics.density
    override fun onProvideShadowMetrics(size: Point, touch: Point) {
        size.set((72 * dp).toInt(), (96 * dp).toInt())
        touch.set(size.x / 2, size.y / 2)
    }
    override fun onDrawShadow(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@CoverShadow.color }
        canvas.drawRoundRect(0f, 0f, 72 * dp, 96 * dp, 8 * dp, 8 * dp, paint)
    }
}

@Composable
private fun FavoriteStar(favorite: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onToggle, modifier = modifier.size(48.dp)) {
        Icon(
            if (favorite) LibraryIcons.FavoriteOn else LibraryIcons.FavoriteOff,
            stringResource(if (favorite) R.string.library_unfavorite else R.string.library_favorite),
            tint = Color.Unspecified,
        )
    }
}

/** La petite flèche ronde et son menu. */
@Composable
private fun ArrowMenu(label: String, open: Boolean, onOpen: (Boolean) -> Unit, items: @Composable ColumnScope.() -> Unit) {
    Box {
        IconButton(onClick = { onOpen(true) }) {
            Box(Modifier.size(20.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(LibraryIcons.Down, label, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { onOpen(false) }, content = items)
    }
}

@Composable
internal fun IconMenuItem(icon: ImageVector, text: Int, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(stringResource(text), color = color) },
        leadingIcon = { Icon(icon, null, tint = color) },
        onClick = onClick,
    )
}

@Composable
private fun ItemName(name: String, list: Boolean, modifier: Modifier, menu: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (list) Arrangement.Start else Arrangement.Center,
    ) {
        Text(
            name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall,
            textAlign = if (list) TextAlign.Start else TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        menu()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Meta(first: String?, date: String?, list: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp, if (list) Alignment.Start else Alignment.CenterHorizontally)) {
        listOfNotNull(first, date).forEach {
            Text(it, style = MaterialTheme.typography.bodySmall.tnum, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Case de la grille ou ligne de la liste : image, nom et flèche, détails, étoile.
 * [wide] : en liste, les détails ont leur propre colonne.
 */
@Composable
private fun ItemLayout(
    list: Boolean, wide: Boolean, modifier: Modifier, name: String,
    star: (@Composable (Modifier) -> Unit)?, menu: @Composable () -> Unit, meta: @Composable () -> Unit,
    picture: @Composable BoxScope.() -> Unit,
) {
    if (list) {
        Column(modifier) {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(70.dp).height(60.dp), contentAlignment = Alignment.Center, content = picture)
                Column(Modifier.weight(1f)) {
                    ItemName(name, true, Modifier, menu)
                    if (!wide) meta()
                }
                if (wide) Box(Modifier.width(220.dp)) { meta() }
                if (star != null) star(Modifier) else Spacer(Modifier.width(48.dp))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    } else {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.widthIn(max = 132.dp).fillMaxWidth().height(152.dp)) {
                Box(Modifier.fillMaxSize().padding(horizontal = 8.dp), contentAlignment = Alignment.BottomCenter, content = picture)
                star?.invoke(Modifier.align(Alignment.TopEnd))
            }
            ItemName(name, false, Modifier, menu)
            meta()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NoteItem(
    summary: NoteSummary, list: Boolean, wide: Boolean, trash: Boolean,
    /** null hors du mode sélection. */
    checked: Boolean?,
    coverImage: suspend (noteId: Long, updatedAt: Long) -> Bitmap?,
    noteSize: suspend (noteId: Long, updatedAt: Long) -> Long,
    onOpen: () -> Unit, onCheck: () -> Unit, onToggleFavorite: () -> Unit, onAction: (NoteAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val note = summary.note
    val view = LocalView.current
    var menu by remember { mutableStateOf(false) }
    val bytes by produceState<Long?>(null, note.id, note.updatedAt) { value = noteSize(note.id, note.updatedAt) }
    val size = bytes?.let {
        val (value, mega) = sizeValue(it)
        stringResource(if (mega) R.string.home_size_mb else R.string.home_size_kb, value)
    }
    val description = note.title + ", " + pluralStringResource(R.plurals.library_pages, summary.pageCount, summary.pageCount)
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(5.dp)
    fun act(a: NoteAction) { menu = false; onAction(a) }
    ItemLayout(
        list, wide,
        modifier.then(if (checked == true) Modifier.border(3.dp, colors.primary, RoundedCornerShape(8.dp)).padding(3.dp) else Modifier)
            // en sélection, toute la case coche
            .then(if (checked != null) Modifier.clickable(onClick = onCheck).semantics(mergeDescendants = true) { selected = checked } else Modifier),
        note.title,
        star = if (trash || checked != null) null else ({ m -> FavoriteStar(note.favorite, onToggleFavorite, m) }),
        menu = {
            if (checked == null) ArrowMenu(stringResource(R.string.library_more), menu, { menu = it }) {
                if (trash) {
                    IconMenuItem(Icons.Filled.Restore, R.string.home_restore) { act(NoteAction.RESTORE) }
                    IconMenuItem(LibraryIcons.Bin, R.string.home_delete_forever, danger = true) { act(NoteAction.PURGE) }
                } else {
                    IconMenuItem(LibraryIcons.Rename, R.string.library_rename) { act(NoteAction.RENAME) }
                    IconMenuItem(Icons.AutoMirrored.Filled.Label, R.string.library_subject_menu) { act(NoteAction.SUBJECT) }
                    IconMenuItem(LibraryIcons.Duplicate, R.string.library_duplicate) { act(NoteAction.DUPLICATE) }
                    IconMenuItem(LibraryIcons.Move, R.string.library_move) { act(NoteAction.MOVE) }
                    IconMenuItem(Icons.Filled.Palette, R.string.library_change_cover) { act(NoteAction.COVER) }
                    IconMenuItem(LibraryIcons.Share, R.string.library_export) { act(NoteAction.EXPORT) }
                    IconMenuItem(Icons.Filled.SaveAlt, R.string.library_backup_note) { act(NoteAction.BACKUP) }
                    IconMenuItem(LibraryIcons.Bin, R.string.library_delete, danger = true) { act(NoteAction.TRASH) }
                }
            }
        },
        meta = {
            Column(horizontalAlignment = if (list) Alignment.Start else Alignment.CenterHorizontally) {
                Meta(size, dateLabel(note.updatedAt), list)
                if (note.subject.isNotBlank()) {
                    Text(note.subject, style = MaterialTheme.typography.bodySmall, color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
    ) {
        val click = when {
            checked != null -> Modifier
            // à la corbeille, un carnet ne s'ouvre pas
            trash -> Modifier.clickable { menu = true }
            // appui long = glisser vers un dossier ; dragAndDropSource ne démarre jamais à côté d'un clickable, qui consomme l'appui
            else -> Modifier.combinedClickable(onClick = onOpen, onLongClickLabel = stringResource(R.string.library_drag), onLongClick = {
                view.startDragAndDrop(ClipData.newPlainText(note.title, note.id.toString()), CoverShadow(view, coverTint(note.cover).toArgb()), null, 0)
            })
        }
        NoteCover(
            summary, coverImage,
            Modifier.widthIn(max = if (list) 42.dp else 112.dp).fillMaxWidth().aspectRatio(112f / 148f)
                .shadow(2.dp, shape).clip(shape).then(click).semantics { contentDescription = description },
            spine = if (list) 4.dp else 9.dp,
        )
    }
}

@Composable
internal fun FolderItem(
    info: FolderInfo, list: Boolean, wide: Boolean, selecting: Boolean,
    onOpen: () -> Unit, onDropNote: (Long) -> Unit, onToggleFavorite: () -> Unit, onAction: (FolderAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    var hover by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val image = remember(info.path) { LibraryIcons.folder(Color(folderColor(info.path))) }
    fun act(a: FolderAction) { menu = false; onAction(a) }
    ItemLayout(
        list, wide,
        // en sélection, seuls les carnets se cochent : les dossiers sont inactifs
        modifier.alpha(if (selecting) 0.38f else 1f).noteDropTarget(onDropNote) { hover = it }
            .background(if (hover) colors.primaryContainer else Color.Transparent, RoundedCornerShape(8.dp)),
        info.name,
        star = if (selecting) null else ({ m -> FavoriteStar(info.favorite, onToggleFavorite, m) }),
        menu = {
            if (!selecting) ArrowMenu(stringResource(R.string.library_folder_options), menu, { menu = it }) {
                IconMenuItem(LibraryIcons.Rename, R.string.library_rename) { act(FolderAction.RENAME) }
                IconMenuItem(LibraryIcons.Move, R.string.library_move) { act(FolderAction.MOVE) }
                IconMenuItem(LibraryIcons.Bin, R.string.library_delete, danger = true) { act(FolderAction.DELETE) }
            }
        },
        meta = {
            Meta(
                pluralStringResource(R.plurals.home_elements, info.count, info.count),
                info.updatedAt.takeIf { it > 0 }?.let(::dateLabel), list,
            )
        },
    ) {
        Image(
            image, info.name,
            Modifier.widthIn(max = if (list) 52.dp else 116.dp).fillMaxWidth().aspectRatio(116f / 92f)
                .clickable(enabled = !selecting, onClick = onOpen),
        )
    }
}

/** Action du lieu « Fichiers », en forme de dossier. */
@Composable
internal fun FileTile(label: Int, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    val image = remember(color) { LibraryIcons.folder(color) }
    Column(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.38f).clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(152.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.BottomCenter) {
            Image(image, null, Modifier.widthIn(max = 116.dp).fillMaxWidth().aspectRatio(116f / 92f))
        }
        Text(
            stringResource(label), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
        )
    }
}
