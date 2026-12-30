package fr.plumier.notes.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R

/** Un carnet ouvert en onglet, avec la page où l'on était (à partir de 0). */
data class NoteTab(val id: Long, val title: String, val page: Int)

val NoteTabsSaver = listSaver<List<NoteTab>, Any>(
    save = { tabs -> tabs.flatMap { listOf<Any>(it.id, it.title, it.page) } },
    restore = { l -> l.chunked(3).map { NoteTab(it[0] as Long, it[1] as String, it[2] as Int) } },
)

/** Bandeau : maison, un onglet par carnet ouvert, « + ». L'onglet actif se fond dans la barre d'outils dessous. */
@Composable
internal fun TabStrip(
    tabs: List<NoteTab>, activeId: Long, title: String,
    onHome: () -> Unit, onSelect: (Long) -> Unit, onClose: (Long) -> Unit,
    onRename: () -> Unit, onExport: () -> Unit, onImportPdf: () -> Unit, onAddNote: () -> Unit,
    readOnly: Boolean = false,
) {
    Surface(color = TabStripColor, contentColor = OnToolbarColor) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onHome) { Icon(Icons.Filled.Home, stringResource(R.string.editor_home)) }
            Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())) {
                tabs.forEach { tab ->
                    key(tab.id) {
                        val active = tab.id == activeId
                        NoteTabItem(
                            if (active && title.isNotEmpty()) title else tab.title, active,
                            onSelect = { onSelect(tab.id) }, onClose = { onClose(tab.id) },
                            onRename = onRename, onExport = onExport, onImportPdf = onImportPdf, onAddNote = onAddNote, readOnly = readOnly,
                        )
                    }
                }
            }
            IconButton(onClick = onHome) { Icon(Icons.Filled.Add, stringResource(R.string.editor_new_tab)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteTabItem(
    title: String, active: Boolean, onSelect: () -> Unit, onClose: () -> Unit,
    onRename: () -> Unit, onExport: () -> Unit, onImportPdf: () -> Unit, onAddNote: () -> Unit,
    readOnly: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(active, title) { if (active) inView.bringIntoView() }
    val ink = if (active) OnToolbarColor else OnToolbarColor.copy(alpha = 0.65f)
    val menuLabel = stringResource(R.string.editor_tab_menu, title)
    Box(Modifier.padding(end = 2.dp).bringIntoViewRequester(inView)) {
        // fond en retrait en haut : les cibles gardent 48 dp
        Box(
            Modifier.matchParentSize().padding(top = 4.dp).background(
                if (active) ToolbarColor else OnToolbarColor.copy(alpha = 0.07f), RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
            ),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.height(48.dp)
                    .selectable(selected = active, role = Role.Tab) { if (active) menu = true else onSelect() }
                    .padding(start = 14.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title.ifEmpty { "…" }, Modifier.widthIn(max = 180.dp), color = ink,
                    style = MaterialTheme.typography.labelLarge, fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (active) Icon(Icons.Filled.KeyboardArrowDown, menuLabel, Modifier.padding(start = 4.dp).size(18.dp))
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, stringResource(R.string.editor_close_tab, title), Modifier.padding(top = 4.dp).size(18.dp), tint = ink)
            }
        }
        DropdownMenu(menu, { menu = false }) {
            @Composable
            fun item(text: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, action: () -> Unit) = DropdownMenuItem(
                text = { Text(stringResource(text)) }, leadingIcon = { Icon(icon, null) },
                onClick = { menu = false; action() },
            )
            if (!readOnly) item(R.string.editor_rename, Icons.Filled.Edit, onRename)
            item(R.string.export_title, Icons.Filled.Share, onExport)
            if (!readOnly) item(R.string.editor_import_pdf, Icons.Filled.PictureAsPdf, onImportPdf)
            if (!readOnly) item(R.string.editor_add_note_pages, Icons.Filled.LibraryAdd, onAddNote)
        }
    }
}
