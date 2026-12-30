package fr.plumier.notes.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import fr.plumier.notes.R

@Composable
internal fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_rename_title)) },
        text = { TitleField(text) { text = it } },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.library_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
    )
}

/** Nom d'un dossier : création ([current] vide) ou renommage. Le nom vide est refusé. */
@Composable
internal fun FolderNameDialog(title: String, current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(), properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.library_folder_name)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.library_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
    )
}

@Composable
internal fun SubjectDialog(current: String, subjects: List<String>, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(), properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(stringResource(R.string.library_subject_title)) },
        text = { SubjectField(text, { text = it }, subjects) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(stringResource(R.string.library_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
    )
}

/** Déplace un carnet ou un dossier : [folders] ne doit déjà contenir que les destinations permises. */
@Composable
internal fun MoveDialog(title: String, current: String, folders: List<String>, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var folder by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.imePadding(), properties = DialogProperties(decorFitsSystemWindows = false),
        title = { Text(title) },
        text = { FolderField(folder, { folder = it }, folders) },
        confirmButton = { TextButton(onClick = { onConfirm(folder) }) { Text(stringResource(R.string.library_move_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
    )
}

@Composable
internal fun CoverDialog(
    current: Int,
    currentFile: String?,
    onImportImage: (Uri, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Int, String?) -> Unit,
) {
    var cover by rememberSaveable { mutableIntStateOf(current) }
    var file by rememberSaveable { mutableStateOf(currentFile) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onImportImage(uri) { file = it }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_cover_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CoverArt(cover, file, Modifier.size(112.dp, 148.dp).clip(RoundedCornerShape(6.dp)))
                CoverPicker(
                    cover, file,
                    onImage = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                ) { cover = it; file = null }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(cover, file) }) { Text(stringResource(R.string.library_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
    )
}

@Composable
internal fun DeleteDialog(title: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmDeleteDialog(stringResource(R.string.library_delete_title, title), stringResource(R.string.library_delete_message), onDismiss, onConfirm)
}

@Composable
internal fun DeleteFolderDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    ConfirmDeleteDialog(
        stringResource(R.string.library_delete_folder_title, name),
        stringResource(R.string.library_delete_folder_message),
        onDismiss, onConfirm,
    )
}

@Composable
private fun ConfirmDeleteDialog(title: String, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.library_delete)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_cancel)) } },
    )
}

@Composable
private fun TitleField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(stringResource(R.string.library_note_title)) },
        placeholder = { Text(stringResource(R.string.library_untitled)) },
    )
}

@Composable
internal fun FolderField(value: String, onChange: (String) -> Unit, folders: List<String>) =
    SuggestField(value, onChange, folders, R.string.library_folder, R.string.library_folder_hint)

@Composable
internal fun SubjectField(value: String, onChange: (String) -> Unit, subjects: List<String>) =
    SuggestField(value, onChange, subjects, R.string.library_subject, R.string.library_subject_hint)

// Suggestions = valeurs existantes ; un tap remplit le champ, la saisie reste libre
@Composable
private fun SuggestField(value: String, onChange: (String) -> Unit, options: List<String>, label: Int, hint: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(label)) },
            placeholder = { Text(stringResource(hint)) },
        )
        if (options.isNotEmpty() || value.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = value.isEmpty(), onClick = { onChange("") }, label = { Text(stringResource(hint)) })
                options.forEach { o ->
                    FilterChip(selected = value == o, onClick = { onChange(o) }, label = { Text(o) })
                }
            }
        }
    }
}

/** Rangée « Image », les couvertures dessinées puis les couleurs unies. */
@Composable
internal fun CoverPicker(selected: Int, file: String?, onImage: () -> Unit, onSelect: (Int) -> Unit) {
    val drawn = stringArrayResource(R.array.create_cover_names)
    val plain = stringArrayResource(R.array.library_cover_names)
    val covers = drawnCovers.map { it to drawn[it - 1] } + coverColors.mapIndexed { i, c -> c to plain[i] }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CoverTile(stringResource(R.string.create_image), file != null, onImage, Role.Button) {
            if (file != null) CoverArt(selected, file, Modifier.fillMaxSize())
            else Icon(Icons.Filled.Add, null, Modifier.align(Alignment.Center))
        }
        covers.forEach { (cover, name) ->
            CoverTile(name, file == null && cover == selected, { onSelect(cover) }) { CoverArt(cover, null, Modifier.fillMaxSize()) }
        }
    }
}

@Composable
internal fun CoverTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    role: Role = Role.RadioButton,
    content: @Composable BoxScope.() -> Unit,
) {
    Column(
        Modifier.width(92.dp).selectable(selected = selected, onClick = onClick, role = role),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
        else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.size(92.dp, 120.dp).border(border, RoundedCornerShape(8.dp)).padding(4.dp).clip(RoundedCornerShape(4.dp)), content = content)
        Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}
