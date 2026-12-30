package fr.plumier.notes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.editor.Profiles
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.editor.matches

/** Enregistrer l'ensemble des réglages sous un nom et le rappeler. [watched] : réglages affichés à côté, dont un changement relance la comparaison. */
@Composable
internal fun ProfilesSection(watched: Settings? = null) {
    val context = LocalContext.current
    Profiles.load(context)
    var saving by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var resetting by rememberSaveable { mutableStateOf(false) }
    // les préférences ne sont pas observables : lire ces états relance la comparaison quand on change l'apparence ici même
    watched; ThemeSetting.mode; ThemeSetting.accent; ThemeSetting.custom; UiScale.percent
    val current = Profiles.current(context)

    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.profiles_title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.profiles_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton({ saving = true }, Modifier.padding(top = 4.dp).heightIn(min = 48.dp)) { Text(stringResource(R.string.profiles_save)) }
        Profiles.list.forEach { p ->
            var menu by remember(p.name) { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClickLabel = stringResource(R.string.profiles_apply)) { Profiles.apply(context, p) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(p.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (p.name == Profiles.last && p.matches(current)) {
                    Icon(Icons.Filled.Check, stringResource(R.string.profiles_active), tint = MaterialTheme.colorScheme.primary)
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.profiles_more, p.name)) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.profiles_update)) }, { menu = false; Profiles.save(context, p.name) })
                        DropdownMenuItem({ Text(stringResource(R.string.profiles_rename)) }, { menu = false; renaming = p.name })
                        DropdownMenuItem({ Text(stringResource(R.string.profiles_delete)) }, { menu = false; deleting = p.name })
                    }
                }
            }
        }
        if (Profiles.before != null) {
            TextButton({ Profiles.undo(context) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.profiles_undo)) }
        }
        TextButton({ resetting = true }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.profiles_reset)) }
    }

    if (saving) NameDialog(null, { Profiles.save(context, it) }) { saving = false }
    renaming?.let { old -> NameDialog(old, { Profiles.rename(context, old, it) }) { renaming = null } }
    deleting?.let { name ->
        Confirm(stringResource(R.string.profiles_delete_confirm, name), R.string.profiles_delete, { Profiles.delete(context, name) }) { deleting = null }
    }
    if (resetting) Confirm(stringResource(R.string.profiles_reset_confirm), R.string.profiles_reset_ok, { Profiles.reset(context) }) { resetting = false }
}

/** [old] nul : nouvel enregistrement, un nom existant se remplace. Sinon renommage, un nom déjà pris est refusé. */
@Composable
private fun NameDialog(old: String?, onName: (String) -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf(old.orEmpty()) }
    val name = typed.trim()
    val other = Profiles.find(name)?.takeIf { it.name != old }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (old == null) R.string.profiles_save else R.string.profiles_rename)) },
        text = {
            OutlinedTextField(
                typed, { typed = it.take(40) },
                label = { Text(stringResource(R.string.profiles_name)) },
                singleLine = true,
                supportingText = other?.let { { Text(stringResource(if (old == null) R.string.profiles_exists else R.string.profiles_taken)) } },
            )
        },
        confirmButton = {
            // on garde l'écriture du nom existant : remplacer ne le renomme pas
            TextButton({ onName(if (old == null) other?.name ?: name else name); onDismiss() }, enabled = name.isNotEmpty() && (old == null || other == null)) {
                Text(stringResource(when {
                    old != null -> R.string.profiles_rename
                    other != null -> R.string.profiles_replace
                    else -> R.string.profiles_ok
                }))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.profiles_cancel)) } },
    )
}

@Composable
private fun Confirm(message: String, ok: Int, onOk: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(message) },
        confirmButton = { TextButton({ onOk(); onDismiss() }) { Text(stringResource(ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.profiles_cancel)) } },
    )
}
