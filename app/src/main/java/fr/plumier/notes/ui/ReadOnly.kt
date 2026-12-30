package fr.plumier.notes.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R

/** Remplace les pastilles d'outils : dit pourquoi rien ne s'écrit et permet d'en sortir. */
@Composable
internal fun LockPill(@StringRes reason: Int, @StringRes action: Int, onAction: () -> Unit) {
    Pill {
        Icon(Icons.Filled.Visibility, null, Modifier.padding(start = 12.dp))
        Text(stringResource(reason), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
        TextButton(onAction, Modifier.heightIn(min = 48.dp)) { Text(stringResource(action)) }
    }
}

/** Commentaire ouvert en lecture seule : ni enregistrement ni suppression. */
@Composable
internal fun CommentReadDialog(text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.editor_comment_title)) },
        text = { SelectionContainer(Modifier.verticalScroll(rememberScrollState())) { Text(text) } },
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
