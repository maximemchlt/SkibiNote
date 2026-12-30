package fr.plumier.notes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.plumier.notes.R
import fr.plumier.notes.export.DriveResult
import fr.plumier.notes.library.LibraryViewModel
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private enum class DriveConfirm { RESTORE, REPLACE }

/** [message] : dernier message de la bibliothèque, repris ici car la barre du bas est cachée par la fenêtre. */
@Composable
internal fun DriveDialog(vm: LibraryViewModel, hasNotes: Boolean, message: String?, onDismiss: () -> Unit) {
    val state by vm.driveState.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<DriveConfirm?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.driveConnect(uri, existing = false)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.driveConnect(uri, existing = true)
    }
    val colors = MaterialTheme.colorScheme
    val button = Modifier.fillMaxWidth().heightIn(min = 48.dp)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.drive_title)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.drive_close)) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.uri == null) {
                    Text(stringResource(R.string.drive_intro))
                } else {
                    Text(state.name, style = MaterialTheme.typography.titleMedium)
                    if (state.place.isNotEmpty()) Text(stringResource(R.string.drive_place, state.place), color = colors.onSurfaceVariant)
                    if (state.needsChoice) {
                        Text(stringResource(R.string.drive_existing))
                    } else {
                        Text(
                            if (state.lastSuccess == 0L) stringResource(R.string.drive_never)
                            else stringResource(
                                R.string.drive_last,
                                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.FRENCH).format(Date(state.lastSuccess)),
                            ),
                        )
                        state.error?.let {
                            Text(
                                stringResource(
                                    when (it) {
                                        DriveResult.RECONNECT -> R.string.drive_err_reconnect
                                        DriveResult.SPACE -> R.string.drive_err_space
                                        else -> R.string.drive_err_failed
                                    },
                                ),
                                color = colors.error,
                            )
                        }
                    }
                }
                Text(stringResource(R.string.drive_not_sync), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                message?.let { Text(it, color = colors.primary) }

                if (state.uri != null) {
                    if (state.needsChoice) {
                        Button(onClick = { confirm = DriveConfirm.RESTORE }, button) { Text(stringResource(R.string.drive_restore)) }
                        OutlinedButton(onClick = { confirm = DriveConfirm.REPLACE }, button, enabled = hasNotes) {
                            Text(stringResource(R.string.drive_replace))
                        }
                    } else {
                        Button(onClick = { vm.driveBackupNow() }, button, enabled = hasNotes) { Text(stringResource(R.string.drive_now)) }
                        OutlinedButton(onClick = { confirm = DriveConfirm.RESTORE }, button) { Text(stringResource(R.string.drive_restore)) }
                    }
                }
                if (state.uri == null || state.error == DriveResult.RECONNECT) {
                    Button(onClick = { create.launch("SkibiNote.zip") }, button) { Text(stringResource(R.string.drive_choose)) }
                    OutlinedButton(
                        onClick = { open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                        button,
                    ) { Text(stringResource(R.string.drive_have_file)) }
                }
                if (state.uri != null) {
                    TextButton(onClick = { vm.driveDisconnect() }, button) { Text(stringResource(R.string.drive_disconnect)) }
                }
            }
        },
    )

    confirm?.let { what ->
        val restore = what == DriveConfirm.RESTORE
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(if (restore) R.string.drive_restore else R.string.drive_replace)) },
            text = { Text(stringResource(if (restore) R.string.library_restore_message else R.string.drive_replace_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    if (restore) vm.driveRestore() else vm.driveBackupNow(replace = true)
                }) { Text(stringResource(R.string.drive_confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.library_cancel)) } },
        )
    }
}
