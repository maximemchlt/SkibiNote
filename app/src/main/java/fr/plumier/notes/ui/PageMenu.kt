package fr.plumier.notes.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.data.PageTemplate
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.ItemKind
import fr.plumier.notes.model.PageStyle

@Composable
internal fun PageAction(
    @StringRes label: Int, icon: ImageVector, enabled: Boolean = true, danger: Boolean = false,
    trailing: String? = null, onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(icon, null) },
        trailingIcon = trailing?.let { { Text(it, style = MaterialTheme.typography.labelMedium.tnum) } },
        enabled = enabled,
        colors = if (danger) MenuDefaults.itemColors(textColor = MaterialTheme.colorScheme.error, leadingIconColor = MaterialTheme.colorScheme.error)
        else MenuDefaults.itemColors(),
        onClick = onClick,
    )
}

/** Quarts de tour horaires. */
@Composable
internal fun RotateItems(onRotate: (Int) -> Unit) {
    PageAction(R.string.pages_rotate_right, Icons.Filled.RotateRight) { onRotate(1) }
    PageAction(R.string.pages_rotate_left, Icons.Filled.RotateLeft) { onRotate(3) }
    PageAction(R.string.pages_rotate_half, Icons.Filled.Cached) { onRotate(2) }
}

/** Contenu du menu de la page [index]. Chaque action ferme le menu par [onDismiss] ; les interrupteurs le laissent ouvert. */
@Composable
internal fun ColumnScope.PageMenuItems(
    page: Page,
    index: Int,
    count: Int,
    readOnly: Boolean,
    alignObjects: Boolean,
    showClosed: Boolean,
    onDismiss: () -> Unit,
    onBookmark: (Boolean) -> Unit,
    onCopy: () -> Unit,
    onDuplicate: () -> Unit,
    onRotate: (quarters: Int) -> Unit,
    onOutline: () -> Unit,
    onRemoveOutline: () -> Unit,
    onTemplate: () -> Unit,
    onGoTo: () -> Unit,
    onDeleteKinds: () -> Unit,
    onClear: () -> Unit,
    onTrash: () -> Unit,
    onAlignObjects: (Boolean) -> Unit,
    onShowClosed: (Boolean) -> Unit,
) {
    var rotating by remember { mutableStateOf(false) }
    fun act(action: () -> Unit) { onDismiss(); action() }

    MenuTitle(stringResource(R.string.editor_page_n, index + 1))
    if (!readOnly) {
        PageAction(
            if (page.bookmark) R.string.pages_bookmark_remove else R.string.pages_bookmark_add,
            if (page.bookmark) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
        ) { act { onBookmark(!page.bookmark) } }
    }
    PageAction(R.string.pages_copy_page, Icons.Filled.ContentCopy) { act(onCopy) }
    if (!readOnly) {
        PageAction(R.string.pages_duplicate_page, Icons.Filled.LibraryAdd) { act(onDuplicate) }
        PageAction(R.string.pages_rotate_page, Icons.Filled.RotateRight, trailing = if (rotating) "▾" else "▸") { rotating = !rotating }
        if (rotating) Column(Modifier.padding(start = 24.dp)) { RotateItems { act { onRotate(it) } } }
        PageAction(if (page.outline == null) R.string.pages_outline_add else R.string.pages_outline_edit, Icons.AutoMirrored.Filled.Toc) { act(onOutline) }
        if (page.outline != null) PageAction(R.string.pages_outline_remove, Icons.Filled.PlaylistRemove) { act(onRemoveOutline) }
        PageAction(R.string.pages_change_template, Icons.Filled.Description) { act(onTemplate) }
    }
    PageAction(
        R.string.pages_go_to, Icons.AutoMirrored.Filled.ArrowForward,
        trailing = stringResource(R.string.pages_position, index + 1, count),
    ) { act(onGoTo) }
    if (!readOnly) {
        MenuTitle(stringResource(R.string.pages_clear_section))
        PageAction(R.string.pages_delete_kinds, Icons.Filled.LayersClear) { act(onDeleteKinds) }
        PageAction(R.string.pages_clear, Icons.Filled.ClearAll, danger = true) { act(onClear) }
        PageAction(R.string.pages_trash_page, Icons.Filled.Delete, count > 1, danger = true) { act(onTrash) }
    }
    Spacer(Modifier.height(12.dp))
    if (!readOnly) MenuSwitch(R.string.pages_align, Icons.Filled.GridView, alignObjects, onAlignObjects)
    MenuSwitch(R.string.pages_show_closed, Icons.AutoMirrored.Filled.Comment, showClosed, onShowClosed)
}

@Composable
private fun MenuTitle(text: String) =
    Text(text, Modifier.padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall)

@Composable
private fun MenuSwitch(@StringRes label: Int, icon: ImageVector, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChecked)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null)
        Text(stringResource(label), Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge)
        Switch(checked, null)
    }
}

@Composable
internal fun ConfirmDialog(
    @StringRes title: Int, @StringRes message: Int?, @StringRes confirm: Int, onConfirm: () -> Unit, onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = message?.let { { Text(stringResource(it)) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(confirm), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

@Composable
internal fun OutlineDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pages_outline_title)) },
        text = { OutlinedTextField(title, { title = it }, singleLine = true, label = { Text(stringResource(R.string.pages_outline_title)) }) },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = { onSave(title.trim()); onDismiss() }) { Text(stringResource(R.string.pages_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

/** [onGo] reçoit l'index (à partir de 0). */
@Composable
internal fun GoToPageDialog(count: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val page = text.toIntOrNull()?.takeIf { it in 1..count }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pages_go_to)) },
        text = {
            OutlinedTextField(
                text, { text = it }, singleLine = true,
                label = { Text(stringResource(R.string.pages_number, count)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(enabled = page != null, onClick = { onGo(page!! - 1); onDismiss() }) { Text(stringResource(R.string.pages_go)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

/**
 * Changer le modèle d'une page, ou en choisir un pour une nouvelle page. Rien n'est appliqué avant le bouton de confirmation.
 * [onApplyToAll] ajoute « Appliquer à toutes les pages ».
 */
@Composable
internal fun TemplateDialog(
    initial: PageStyle,
    templates: List<PageTemplate>,
    onSaveTemplate: (String, PageStyle) -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onImportBackground: (Uri, (String) -> Unit) -> Unit,
    onConfirm: (PageStyle) -> Unit,
    onDismiss: () -> Unit,
    @StringRes confirmLabel: Int = R.string.pages_apply,
    onApplyToAll: ((PageStyle) -> Unit)? = null,
) {
    var style by remember { mutableStateOf(initial) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onImportBackground(uri) { style = style.copy(bg = it, bgIndex = -1) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pages_change_template)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // le fond d'une page de PDF ne se change ni ne se copie
                if (initial.isPdf) {
                    Text(stringResource(R.string.editor_pdf_page), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(R.string.editor_pdf_page_hint))
                } else {
                    PageStylePicker(
                        style, { style = it }, templates, { onSaveTemplate(it, style) }, onDeleteTemplate,
                        onPickBackground = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    )
                    if (onApplyToAll != null) {
                        OutlinedButton({ onApplyToAll(style); onDismiss() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.editor_apply_all))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!initial.isPdf) TextButton(onClick = { onConfirm(style); onDismiss() }) { Text(stringResource(confirmLabel)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

@StringRes
private fun kindLabel(k: ItemKind): Int = when (k) {
    ItemKind.INK -> R.string.pages_kind_ink
    ItemKind.HIGHLIGHTER -> R.string.pages_kind_highlighter
    ItemKind.SHAPE -> R.string.pages_kind_shape
    ItemKind.IMAGE -> R.string.pages_kind_image
    ItemKind.TEXT -> R.string.pages_kind_text
    ItemKind.COMMENT -> R.string.pages_kind_comment
}

@Composable
internal fun DeleteKindsDialog(onDelete: (Set<ItemKind>) -> Unit, onDismiss: () -> Unit) {
    var kinds by remember { mutableStateOf(emptySet<ItemKind>()) }
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        ConfirmDialog(R.string.pages_delete_kinds_confirm, null, R.string.pages_delete, { onDelete(kinds); onDismiss() }, onDismiss)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.pages_delete_kinds)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ItemKind.entries.forEach { k ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(k in kinds, role = Role.Checkbox) { on -> kinds = if (on) kinds + k else kinds - k },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(k in kinds, null)
                        Text(stringResource(kindLabel(k)), Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = kinds.isNotEmpty(), onClick = { confirming = true }) { Text(stringResource(R.string.pages_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.editor_cancel)) } },
    )
}

@Composable
internal fun ClearPageDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) =
    ConfirmDialog(R.string.pages_clear_title, R.string.pages_clear_message, R.string.pages_clear, { onConfirm(); onDismiss() }, onDismiss)
