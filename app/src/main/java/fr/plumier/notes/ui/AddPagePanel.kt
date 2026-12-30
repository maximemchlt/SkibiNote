package fr.plumier.notes.ui

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import fr.plumier.notes.R
import fr.plumier.notes.canvas.ImageCache
import fr.plumier.notes.canvas.PageBackgrounds
import fr.plumier.notes.data.PageTemplate
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle

enum class InsertAt(@StringRes val label: Int) { BEFORE(R.string.pages_before), AFTER(R.string.pages_after), LAST(R.string.pages_last) }

/**
 * « Ajouter une page ». Chaque choix appelle son rappel puis [onDismiss] ; [onImage], [onPhoto] et [onImportPdf] ne font que
 * demander : les lanceurs doivent vivre chez l'appelant, qui survit à la fermeture du panneau. [onPaste] null : rien à coller.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddPagePanel(
    current: PageStyle,
    recents: List<PageStyle>,
    templates: List<PageTemplate>,
    images: ImageCache,
    backgrounds: PageBackgrounds,
    onAdd: (InsertAt, PageStyle) -> Unit,
    onImage: (InsertAt) -> Unit,
    onPhoto: (InsertAt) -> Unit,
    onImportPdf: (InsertAt) -> Unit,
    onPaste: ((InsertAt) -> Unit)?,
    onSaveTemplate: (String, PageStyle) -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onImportBackground: (Uri, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    var at by remember { mutableStateOf(InsertAt.AFTER) }
    var more by remember { mutableStateOf(false) }
    // le fond d'une page de PDF ne se recopie pas sur une page neuve
    val base = if (current.isPdf) PageStyle(h = current.h, wPt = current.wPt) else current
    val recentLabel = stringResource(R.string.pages_recent)
    val currentLabel = stringResource(R.string.pages_current_template)
    val models = (listOf(currentLabel to base) + recents.filter { !it.isPdf }.map { recentLabel to it } +
        templates.map { it.name to it.style }).distinctBy { it.second }
    fun add(style: PageStyle) { onAdd(at, style); onDismiss() }

    if (more) {
        TemplateDialog(
            base, templates, onSaveTemplate, onDeleteTemplate, onImportBackground,
            onConfirm = { add(it) }, onDismiss = { more = false }, confirmLabel = R.string.pages_add,
        )
        return
    }
    Dialog(onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.widthIn(max = 420.dp).verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.editor_add_page), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.close)) }
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    InsertAt.entries.forEach { e ->
                        SegmentedButton(
                            selected = at == e, onClick = { at = e }, modifier = Modifier.heightIn(min = 48.dp),
                            shape = SegmentedButtonDefaults.itemShape(e.ordinal, InsertAt.entries.size), icon = {},
                        ) { Text(stringResource(e.label), textAlign = TextAlign.Center) }
                    }
                }
                Text(stringResource(R.string.pages_recent_templates), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    models.forEach { (name, style) ->
                        Column(
                            Modifier.width(96.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { add(style) }.padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            PageThumb(Page(0, style), images, backgrounds, Modifier.heightIn(max = 96.dp))
                            Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                AddRow(R.string.pages_more_templates, Icons.Filled.Description) { more = true }
                AddRow(R.string.pages_image, Icons.Filled.Image) { onImage(at); onDismiss() }
                AddRow(R.string.pages_photo, Icons.Filled.PhotoCamera) { onPhoto(at); onDismiss() }
                AddRow(R.string.pages_import_pdf, Icons.Filled.FileOpen) { onImportPdf(at); onDismiss() }
                if (onPaste != null) AddRow(R.string.pages_paste, Icons.Filled.ContentPaste) { onPaste(at); onDismiss() }
            }
        }
    }
}

@Composable
private fun AddRow(@StringRes label: Int, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null)
        Text(stringResource(label), Modifier.padding(start = 16.dp))
    }
}
