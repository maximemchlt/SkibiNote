package fr.plumier.notes.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.plumier.notes.R
import fr.plumier.notes.data.NoteSummary
import fr.plumier.notes.library.FolderInfo
import fr.plumier.notes.library.Place

/** Champ de recherche foncé de la maquette. */
@Composable
internal fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.library_search_hint)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.surface),
        cursorBrush = SolidColor(colors.surface),
    ) { field ->
        Row(
            Modifier.heightIn(min = 48.dp).background(colors.onSurface, MaterialTheme.shapes.small).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(LibraryIcons.Search, null, tint = colors.surface)
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(stringResource(R.string.home_search), color = colors.surface.copy(alpha = 0.8f))
                field()
            }
            if (value.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Filled.Clear, stringResource(R.string.library_clear), tint = colors.surface)
                }
            }
        }
    }
}

/**
 * Barre latérale : recherche, lieux, carnets récents ou favoris, puis réglages, aide et assistant.
 * [search] nul sur téléphone, où le champ est au-dessus des carnets (un tiroir cacherait les résultats).
 */
@Composable
internal fun LibrarySidebar(
    place: Place, search: String?, onSearch: (String) -> Unit, hasNotes: Boolean,
    recents: List<NoteSummary>, favoriteNotes: List<NoteSummary>, favoriteFolders: List<FolderInfo>,
    coverImage: suspend (noteId: Long, updatedAt: Long) -> Bitmap?,
    onGo: (Place) -> Unit, onOpen: (Long) -> Unit, onDropNoteOnRoot: (Long) -> Unit,
    onSettings: () -> Unit, onHelp: () -> Unit, onAssistant: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var favorites by rememberSaveable { mutableStateOf(false) }
    Row(modifier.fillMaxHeight().background(colors.surfaceContainerLow)) {
        Column(
            Modifier.weight(1f).fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)),
        ) {
            if (search != null) SearchField(search, onSearch, Modifier.padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 8.dp))
            // lieux et liste défilent ensemble : en paysage sur petit écran, rien n'est écrasé
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
                item {
                    NavRow(
                        LibraryIcons.Doc, stringResource(R.string.library_documents),
                        selected = place == Place.All || place is Place.Folder || place is Place.Subject,
                        onDropNote = onDropNoteOnRoot,
                    ) { onGo(Place.All) }
                    NavRow(LibraryIcons.Bin, stringResource(R.string.home_trash), selected = place == Place.Trash) { onGo(Place.Trash) }
                    NavRow(LibraryIcons.Files, stringResource(R.string.home_files), selected = place == Place.Files) { onGo(Place.Files) }
                    Row(Modifier.padding(start = 22.dp, end = 22.dp, top = 24.dp, bottom = 8.dp)) {
                        SideTab(LibraryIcons.Clock, R.string.home_recents, !favorites, Modifier.weight(1f)) { favorites = false }
                        SideTab(LibraryIcons.Star, R.string.library_favorites, favorites, Modifier.weight(1f)) { favorites = true }
                    }
                    val all = if (favorites) Place.Favorites else Place.Recents
                    Box(
                        Modifier.padding(horizontal = 10.dp).fillMaxWidth().heightIn(min = 48.dp)
                            .clip(MaterialTheme.shapes.small).background(colors.primaryContainer)
                            .selectable(place == all, role = Role.Button) { onGo(all) },
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            stringResource(if (favorites) R.string.home_all_favorites else R.string.home_all_recents),
                            Modifier.padding(horizontal = 12.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (place == all) FontWeight.Bold else null,
                            color = colors.onPrimaryContainer,
                        )
                    }
                }
                if (favorites) {
                    items(favoriteFolders, key = { "f:${it.path}" }) { folder ->
                        ListRow(folder.name, { onGo(Place.Folder(folder.path)) }) {
                            Icon(LibraryIcons.Files, null, Modifier.align(Alignment.Center), tint = Color(folderColor(folder.path)))
                        }
                    }
                }
                items(if (favorites) favoriteNotes else recents, key = { "n:${it.note.id}" }) { summary ->
                    ListRow(summary.note.title, { onOpen(summary.note.id) }) {
                        NoteCover(summary, coverImage, Modifier.fillMaxSize().clip(RoundedCornerShape(3.dp)), spine = 3.dp)
                    }
                }
            }
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onSettings) { Icon(LibraryIcons.Settings, stringResource(R.string.settings)) }
                IconButton(onClick = onHelp) { Icon(LibraryIcons.Help, stringResource(R.string.home_help)) }
                if (hasNotes) IconButton(onClick = onAssistant) { Icon(LibraryIcons.Assistant, stringResource(R.string.ai_title)) }
            }
        }
        VerticalDivider(color = colors.outlineVariant)
    }
}

@Composable
private fun NavRow(
    icon: ImageVector, label: String, selected: Boolean,
    onDropNote: ((Long) -> Unit)? = null, onClick: () -> Unit,
) {
    var hover by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val highlighted = selected || hover
    val content = when {
        hover -> colors.onPrimaryContainer
        selected -> colors.primary
        else -> colors.onSurface
    }
    var modifier = Modifier.padding(horizontal = 10.dp).fillMaxWidth().heightIn(min = 52.dp)
        .clip(MaterialTheme.shapes.medium)
        // fond adouci : l'accent du texte reste lisible dessus
        .background(if (highlighted) colors.primaryContainer.copy(alpha = if (hover) 1f else 0.55f) else Color.Transparent)
        .selectable(selected, role = Role.Tab, onClick = onClick)
    if (onDropNote != null) modifier = modifier.noteDropTarget(onDropNote) { hover = it }
    Row(
        modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = content)
        Text(
            label, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = content, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SideTab(icon: ImageVector, label: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier.heightIn(min = 48.dp).selectable(selected, role = Role.Tab, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, null, Modifier.size(19.dp), tint = color)
        Text(
            stringResource(label), style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else null, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ListRow(label: String, onClick: () -> Unit, picture: @Composable BoxScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(34.dp, 44.dp), content = picture)
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
