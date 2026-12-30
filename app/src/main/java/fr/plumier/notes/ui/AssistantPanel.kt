@file:OptIn(ExperimentalLayoutApi::class)

package fr.plumier.notes.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.plumier.notes.R
import fr.plumier.notes.ai.AiAct
import fr.plumier.notes.ai.AiCtx
import fr.plumier.notes.ai.AiError
import fr.plumier.notes.ai.AiFailure
import fr.plumier.notes.ai.AiOut
import fr.plumier.notes.ai.AiRef
import fr.plumier.notes.ai.AiScope
import fr.plumier.notes.ai.AiTab
import fr.plumier.notes.ai.AssistantViewModel
import fr.plumier.notes.ai.OutText
import fr.plumier.notes.ai.Selection
import fr.plumier.notes.model.Page
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val KEY_URL = "https://aistudio.google.com/apikey"

internal fun errorText(kind: AiError): Int = when (kind) {
    AiError.NO_KEY -> R.string.ai_err_no_key
    AiError.BAD_KEY -> R.string.ai_err_bad_key
    AiError.NO_CREDIT -> R.string.ai_err_no_credit
    AiError.RATE -> R.string.ai_err_rate
    AiError.QUOTA -> R.string.ai_err_quota
    AiError.OVERLOADED -> R.string.ai_err_overloaded
    AiError.TIMEOUT -> R.string.ai_err_timeout
    AiError.MODEL -> R.string.ai_err_model
    AiError.BAD_REQUEST -> R.string.ai_err_bad_request
    AiError.OFFLINE -> R.string.ai_err_offline
    AiError.TOO_LARGE -> R.string.ai_err_too_large
    AiError.REFUSED -> R.string.ai_err_refused
    AiError.CUT -> R.string.ai_err_cut
    AiError.SERVER -> R.string.ai_err_server
}

@Composable
private fun FailureText(f: AiFailure, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    Column(modifier) {
        val text = when (f) {
            is AiFailure.Ai -> errorText(f.kind)
            AiFailure.Empty -> R.string.ai_err_empty
            AiFailure.Unusable -> R.string.ai_err_unusable
            AiFailure.NoPages -> R.string.ai_err_no_pages
            AiFailure.KeyFormat -> R.string.ai_err_key_format
        }
        Text(stringResource(text), color = color)
        (f as? AiFailure.Ai)?.detail?.let { Text(stringResource(R.string.ai_err_detail, it), color = color, style = MaterialTheme.typography.bodySmall) }
    }
}

/**
 * Panneau de l'assistant (Gemini). Largeur et hauteur : à l'hôte (420 dp dans l'éditeur, plein écran sinon).
 * [noteId] null : bibliothèque, tous les carnets. [page] part de 0, comme dans [onOpenPage].
 */
@Composable
fun AssistantPanel(
    noteId: Long?, page: Int,
    selectedText: Pair<Long, String>?,
    onOpenPage: (noteId: Long, page: Int) -> Unit,
    onInsert: ((List<Page>) -> Unit)?,
    onNewNote: ((title: String, List<Page>) -> Unit)?,
    onReplaceText: ((id: Long, text: String) -> Unit)?,
    onInsertBelow: ((id: Long, text: String) -> Unit)?,
    onClose: () -> Unit, modifier: Modifier = Modifier,
) {
    val vm: AssistantViewModel = viewModel()
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val ready = vm.hasKey && vm.consent
    Surface(
        // l'écouteur vide empêche les touches de traverser le panneau jusqu'au canevas
        modifier.pointerInput(Unit) {},
        color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 2.dp, shadowElevation = 8.dp,
    ) {
        Column(Modifier.fillMaxSize().imePadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.ai_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (vm.hasKey) Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.ai_menu)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (ready) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.ai_new_chat)) }, onClick = { menu = false; vm.newChat() })
                            DropdownMenuItem(text = { Text(stringResource(R.string.ai_revoke)) }, onClick = { menu = false; vm.revoke() })
                        }
                        DropdownMenuItem(text = { Text(stringResource(R.string.ai_delete_key)) }, onClick = { menu = false; confirmDelete = true })
                    }
                }
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_close)) }
            }
            if (ready) {
                Main(vm, noteId, page, selectedText, onOpenPage, onInsert, onNewNote, onReplaceText, onInsertBelow)
            } else {
                Gate(vm) { confirmDelete = true }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.ai_delete_key_title)) },
        text = { Text(stringResource(R.string.ai_delete_key_message)) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteKey() }) { Text(stringResource(R.string.ai_delete)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.ai_cancel)) } },
    )
}

/** Explication, accord et clé : tant qu'il manque l'un des deux, rien ne peut partir. */
@Composable
private fun ColumnScope.Gate(vm: AssistantViewModel, onDeleteKey: () -> Unit) {
    val context = LocalContext.current
    // volontairement ni rememberSaveable ni affichage : la clé ne quitte pas ce champ masqué
    var key by remember { mutableStateOf("") }
    var agree by remember { mutableStateOf(false) }
    var noBrowser by remember { mutableStateOf(false) }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.ai_gate_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.ai_gate_send))
        Text(stringResource(R.string.ai_gate_free))
        Text(stringResource(R.string.ai_gate_paid))
        Text(stringResource(R.string.ai_gate_terms))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(agree, role = Role.Checkbox, onValueChange = { agree = it }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(agree, onCheckedChange = null)
            Spacer(Modifier.width(12.dp))
            Text(stringResource(R.string.ai_agree), Modifier.weight(1f))
        }
        if (!vm.hasKey) {
            Text(stringResource(R.string.ai_gate_key))
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KEY_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: ActivityNotFoundException) {
                        noBrowser = true
                    }
                },
                Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.ai_get_key)) }
            if (noBrowser) Text(stringResource(R.string.ai_no_browser), color = MaterialTheme.colorScheme.error)
            OutlinedTextField(
                value = key, onValueChange = { key = it }, singleLine = true,
                label = { Text(stringResource(R.string.ai_key_label)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
            vm.keyProblem?.let { FailureText(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { vm.saveKey(key) },
                enabled = agree && key.isNotBlank() && !vm.checking,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (vm.checking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(if (vm.checking) R.string.ai_checking else R.string.ai_check_save))
            }
        } else {
            Button(onClick = vm::accept, enabled = agree, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ai_accept)) }
            TextButton(onClick = onDeleteKey, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ai_delete_key)) }
        }
    }
}

@Composable
private fun ColumnScope.Main(
    vm: AssistantViewModel, noteId: Long?, page: Int, selectedText: Pair<Long, String>?,
    onOpenPage: (Long, Int) -> Unit,
    onInsert: ((List<Page>) -> Unit)?, onNewNote: ((String, List<Page>) -> Unit)?,
    onReplaceText: ((Long, String) -> Unit)?, onInsertBelow: ((Long, String) -> Unit)?,
) {
    // Écrire n'a de sens que sur une page ou un bloc : absent de la bibliothèque
    val tabs = AiTab.entries.filter { it != AiTab.WRITE || noteId != null || selectedText != null }
    val tab = if (vm.tab in tabs) vm.tab else AiTab.CHAT
    val writeOnSelection = tab == AiTab.WRITE && selectedText != null
    val scope = when {
        noteId == null -> AiScope.ALL
        tab == AiTab.WRITE -> AiScope.PAGE
        else -> vm.scope
    }
    val c = AiCtx(noteId, page, scope, selectedText)
    val query = if (tab == AiTab.CHAT) vm.question else vm.focus
    val open: (AiRef) -> Unit = { onOpenPage(it.noteId, it.index) }
    // range le clavier en changeant d'onglet et à l'envoi : il cacherait les actions et la réponse
    val keyboard = LocalFocusManager.current
    LaunchedEffect(tab) { keyboard.clearFocus() }
    LaunchedEffect(vm.running) { if (vm.running != null) keyboard.clearFocus() }

    ScrollableTabRow(selectedTabIndex = tabs.indexOf(tab), edgePadding = 8.dp, containerColor = Color.Transparent) {
        tabs.forEach { t -> Tab(selected = t == tab, onClick = { vm.tab = t }, text = { Text(stringResource(t.label)) }) }
    }
    if (noteId != null && tab != AiTab.WRITE) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiScope.entries.forEach { s ->
                FilterChip(
                    selected = scope == s, onClick = { vm.scope = s },
                    label = { Text(stringResource(when (s) { AiScope.PAGE -> R.string.ai_scope_page; AiScope.NOTE -> R.string.ai_scope_note; AiScope.ALL -> R.string.ai_scope_all })) },
                )
            }
        }
    }

    // pages qui partiraient : comptées avant tout envoi (court délai pendant la frappe)
    val sel by produceState<Selection?>(null, noteId, page, scope, query, writeOnSelection) {
        value = null
        if (!writeOnSelection) { delay(300); value = vm.select(c, query) }
    }
    val ok = writeOnSelection || (sel?.pages ?: 0) > 0
    val info = when {
        writeOnSelection -> stringResource(R.string.ai_will_send_text, selectedText?.second?.length ?: 0)
        scope == AiScope.ALL && query.isBlank() -> stringResource(R.string.ai_need_topic)
        sel == null -> stringResource(R.string.ai_computing)
        sel?.pages == 0 -> stringResource(R.string.ai_no_pages)
        else -> stringResource(
            R.string.ai_will_send,
            pluralStringResource(R.plurals.ai_pages, sel?.pages ?: 0, sel?.pages ?: 0),
            pluralStringResource(R.plurals.ai_images, sel?.images ?: 0, sel?.images ?: 0),
        )
    }
    Text(info, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    if (vm.running != null) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.ai_working), Modifier.weight(1f).padding(start = 12.dp))
            TextButton(onClick = vm::stop, Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Filled.Stop, null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.ai_stop))
            }
        }
    }

    val scroll = rememberScrollState()
    if (tab == AiTab.CHAT) LaunchedEffect(vm.live, vm.messages.size, vm.pending) { scroll.scrollTo(scroll.maxValue) }
    Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (tab == AiTab.CHAT) {
            val chatTitle = stringResource(R.string.ai_title)
            if (vm.messages.isEmpty() && vm.pending == null) {
                Text(stringResource(R.string.ai_chat_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            vm.messages.forEach { m ->
                if (m.user) UserBubble(m.text) else Bubble {
                    MarkdownText(m.text, m.refs, open)
                    InsertButton(vm, remember(m) { OutText(chatTitle, m.text, m.refs) }, onInsert, onNewNote)
                }
            }
            vm.pending?.let { UserBubble(it) }
            if (vm.running == AiTab.CHAT && vm.live.isNotBlank()) Bubble { MarkdownText(vm.live, vm.liveRefs, open) }
        } else {
            ActionsContent(vm, tab, c, ok, writeOnSelection, open, onInsert, onNewNote, onReplaceText, onInsertBelow)
        }
        vm.problem?.takeIf { it.tab == tab }?.let {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
                FailureText(it.why, Modifier.padding(12.dp))
            }
        }
    }

    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.Bottom) {
        val chat = tab == AiTab.CHAT
        OutlinedTextField(
            value = if (chat) vm.question else vm.focus,
            onValueChange = { if (chat) vm.question = it else vm.focus = it },
            modifier = Modifier.weight(1f),
            label = { Text(stringResource(if (chat) R.string.ai_ask_hint else R.string.ai_focus_hint)) },
            maxLines = 4,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (chat) ImeAction.Send else ImeAction.Default),
            keyboardActions = KeyboardActions(onSend = { if (ok) vm.ask(c) }),
        )
        if (chat) IconButton(onClick = { vm.ask(c) }, enabled = vm.running == null && ok && vm.question.isNotBlank(), modifier = Modifier.size(56.dp)) {
            Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.ai_send))
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(Modifier.widthIn(max = 320.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
            Text(text, Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun Bubble(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp), content = content)
    }
}

/** Étudier, Écrire, Maths, Schéma : les boutons d'action, puis le résultat (ou ce qui arrive au fil de l'eau). */
@Composable
private fun ActionsContent(
    vm: AssistantViewModel, tab: AiTab, c: AiCtx, ok: Boolean, writeOnSelection: Boolean, open: (AiRef) -> Unit,
    onInsert: ((List<Page>) -> Unit)?, onNewNote: ((String, List<Page>) -> Unit)?,
    onReplaceText: ((Long, String) -> Unit)?, onInsertBelow: ((Long, String) -> Unit)?,
) {
    var langMenu by remember { mutableStateOf(false) }
    val languages = stringArrayResource(R.array.ai_languages)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (tab == AiTab.WRITE) {
            Text(
                stringResource(if (writeOnSelection) R.string.ai_write_on_selection else R.string.ai_write_on_page),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box {
                OutlinedButton(onClick = { langMenu = true }, Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.ai_language, languages.getOrElse(vm.language) { "" }))
                }
                DropdownMenu(expanded = langMenu, onDismissRequest = { langMenu = false }) {
                    languages.forEachIndexed { i, name -> DropdownMenuItem(text = { Text(name) }, onClick = { vm.language = i; langMenu = false }) }
                }
            }
        } else {
            Text(stringResource(R.string.ai_actions_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AiAct.entries.filter { it.tab == tab }.forEach { a ->
                FilledTonalButton(onClick = { vm.run(a, c) }, enabled = vm.running == null && ok, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(a.label))
                }
            }
        }
        val out = vm.outputs[tab]
        if (vm.running == tab && vm.live.isNotBlank()) {
            MarkdownText(vm.live, vm.liveRefs, open)
        } else if (out != null) {
            ResultBlock(vm, out, open, onInsert, onNewNote, onReplaceText, onInsertBelow)
        }
    }
}

@Composable
private fun LabeledText(label: Int, text: String) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Text(text)
        }
    }
}

@Composable
private fun ResultBlock(
    vm: AssistantViewModel, out: AiOut, open: (AiRef) -> Unit,
    onInsert: ((List<Page>) -> Unit)?, onNewNote: ((String, List<Page>) -> Unit)?,
    onReplaceText: ((Long, String) -> Unit)?, onInsertBelow: ((Long, String) -> Unit)?,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val before = (out as? OutText)?.before
        if (out is OutText && before != null) {
            val (id, original) = before
            LabeledText(R.string.ai_before, original)
            LabeledText(R.string.ai_after, out.text)
            if (out.applied) {
                Text(stringResource(R.string.ai_applied), color = MaterialTheme.colorScheme.primary)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    onReplaceText?.let { f ->
                        Button(onClick = { f(id, out.text); out.applied = true }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ai_replace)) }
                    }
                    onInsertBelow?.let { f ->
                        OutlinedButton(onClick = { f(id, out.text); out.applied = true }, Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.ai_insert_below))
                        }
                    }
                }
            }
        } else {
            OutBody(vm, out, open)
            InsertButton(vm, out, onInsert, onNewNote)
        }
    }
}

/** « Insérer dans le carnet » (éditeur) ou « Créer un nouveau carnet » (bibliothèque) ; rien n'est écrit avant la confirmation. */
@Composable
private fun InsertButton(vm: AssistantViewModel, out: AiOut, onInsert: ((List<Page>) -> Unit)?, onNewNote: ((String, List<Page>) -> Unit)?) {
    if (onInsert == null && onNewNote == null) return
    var dialog by remember { mutableStateOf(false) }
    TextButton(onClick = { dialog = true }, Modifier.heightIn(min = 48.dp)) {
        Icon(Icons.Filled.Add, null)
        Spacer(Modifier.width(4.dp))
        Text(stringResource(if (onInsert != null) R.string.ai_insert else R.string.ai_insert_new))
    }
    if (dialog) InsertDialog(vm, out, onInsert, onNewNote) { dialog = false }
}

@Composable
private fun InsertDialog(
    vm: AssistantViewModel, out: AiOut, onInsert: ((List<Page>) -> Unit)?, onNewNote: ((String, List<Page>) -> Unit)?, onDismiss: () -> Unit,
) {
    val pages by produceState<List<Page>?>(null, out) { value = withContext(Dispatchers.Default) { vm.pagesOf(out) } }
    var title by remember { mutableStateOf(out.title) }
    val newNote = onInsert == null
    val p = pages
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (newNote) R.string.ai_new_note_title else R.string.ai_insert_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    p == null -> CircularProgressIndicator()
                    p.isEmpty() -> Text(stringResource(R.string.ai_err_unusable), color = MaterialTheme.colorScheme.error)
                    else -> {
                        val n = pluralStringResource(R.plurals.ai_pages, p.size, p.size)
                        Text(stringResource(if (newNote) R.string.ai_new_note_message else R.string.ai_insert_message, n))
                        // LazyRow : seules les miniatures visibles sont dessinées
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(p) { i, pg -> PagePreview(pg, i + 1, 500, Modifier.width(150.dp)) }
                        }
                    }
                }
                if (newNote) OutlinedTextField(
                    title, { title = it }, singleLine = true, label = { Text(stringResource(R.string.ai_new_note_name)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !p.isNullOrEmpty() && (!newNote || title.isNotBlank()),
                onClick = { if (p != null) { if (onInsert != null) onInsert(p) else onNewNote?.invoke(title.trim(), p) }; onDismiss() },
            ) { Text(stringResource(if (newNote) R.string.ai_create else R.string.ai_insert_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ai_cancel)) } },
    )
}
