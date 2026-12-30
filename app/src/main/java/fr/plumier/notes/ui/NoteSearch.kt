package fr.plumier.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.data.NotesRepository
import fr.plumier.notes.text.TextIndexer
import fr.plumier.notes.text.TextSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Un résultat : numéro de page (base 0) et extrait, les mots trouvés en gras. */
private class NoteHit(val page: Int, val text: String, val ranges: List<IntRange>)

/**
 * Recherche dans le carnet ouvert. Lit l'index en arrière-plan le temps que la barre est ouverte,
 * puis le remet en pause : l'éditeur n'a pas à partager le cœur avec la lecture des pages.
 */
@Composable
internal fun NoteSearchBar(noteId: Long, onGo: (page: Int) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember { NotesRepository.get(context) }
    val indexer = remember { TextIndexer.get(context) }
    DisposableEffect(Unit) {
        indexer.setPaused(false)
        indexer.start()
        onDispose { indexer.setPaused(true) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    val indexed by repo.indexState.collectAsState(0)
    var hits by remember { mutableStateOf<List<NoteHit>>(emptyList()) }
    var current by remember { mutableIntStateOf(-1) } // -1 : aucun résultat encore ouvert
    // relancé à chaque frappe (annule la précédente) et quand l'index avance
    LaunchedEffect(query, indexed) {
        val words = TextSearch.words(query)
        if (words.isEmpty()) {
            hits = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        val found = repo.searchPages(words, listOf(noteId))
        val fresh = withContext(Dispatchers.Default) {
            found.map { h ->
                val snip = listOf(h.typed, h.ink, h.doc).firstNotNullOfOrNull { TextSearch.snippet(it, words) }
                // mot seulement dans une variante de lecture : montre le début de l'écriture lue
                NoteHit(h.position, snip?.text ?: h.ink.replace('\n', ' ').take(90), snip?.ranges.orEmpty())
            }
        }
        // l'index a avancé sans rien changer aux résultats : on garde sa place
        if (fresh.map { it.page } != hits.map { it.page }) current = -1
        hits = fresh
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val count = hits.size
    fun go(i: Int) {
        current = i
        onGo(hits[i].page)
    }
    fun next() = go((current + 1) % count)
    fun previous() = go(if (current <= 0) count - 1 else current - 1)

    Surface(modifier.widthIn(max = 420.dp).fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 4.dp) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (count > 0) next() }),
                )
                if (count > 0) {
                    Text(
                        stringResource(R.string.search_count, current + 1, count),
                        Modifier.padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    IconButton(onClick = { previous() }, Modifier.size(48.dp)) {
                        Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.search_previous))
                    }
                    IconButton(onClick = { next() }, Modifier.size(48.dp)) {
                        Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.search_next))
                    }
                }
                IconButton(onClick = onClose, Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Close, stringResource(R.string.search_close))
                }
            }
            if (query.isNotBlank() && count == 0) {
                Text(
                    stringResource(R.string.library_no_result),
                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (count > 0) {
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    itemsIndexed(hits) { i, hit ->
                        val selected = i == current
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button) { go(i) }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                stringResource(R.string.editor_page_n, hit.page + 1),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(snippetText(hit.text, hit.ranges), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

/** Les mots trouvés en gras ; les bornes sont recadrées si l'extrait est plus court que prévu. */
private fun snippetText(text: String, ranges: List<IntRange>): AnnotatedString = buildAnnotatedString {
    append(text)
    ranges.forEach { r ->
        val start = r.first.coerceIn(0, text.length)
        val end = (r.last + 1).coerceIn(start, text.length)
        if (end > start) addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, end)
    }
}
