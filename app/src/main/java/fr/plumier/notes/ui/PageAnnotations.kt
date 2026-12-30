package fr.plumier.notes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.model.ItemKind
import fr.plumier.notes.model.Page

/** [strokes] compte l'écriture et les formes ; [excerpts] = début des textes et commentaires, sans le code LaTeX. */
internal data class AnnotationSummary(
    val texts: Int, val comments: Int, val highlights: Int, val strokes: Int, val excerpts: List<String>,
)

/** null = rien à lister (une page qui n'a que des photos n'en fait pas partie). */
internal fun annotationSummary(page: Page): AnnotationSummary? {
    if (page.strokes.isEmpty() && page.texts.isEmpty()) return null
    val comments = page.texts.count { it.comment }
    val highlights = page.strokes.count { it.kind == ItemKind.HIGHLIGHTER }
    val excerpts = page.texts.filter { !it.latex }
        .map { it.text.trim().replace(Regex("\\s+"), " ").take(120) }
        .filter { it.isNotEmpty() }
    return AnnotationSummary(page.texts.size - comments, comments, highlights, page.strokes.size - highlights, excerpts)
}

@Composable
internal fun AnnotationList(pages: List<Page>, current: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val entries = remember(pages) { pages.mapIndexedNotNull { i, p -> annotationSummary(p)?.let { Triple(i, p.id, it) } } }
    if (entries.isEmpty()) {
        Box(modifier.padding(24.dp)) { Text(stringResource(R.string.nav_no_annotations), style = MaterialTheme.typography.bodyMedium) }
        return
    }
    LazyColumn(modifier) {
        items(entries, key = { it.second }) { (i, _, s) ->
            val counts = listOf(
                R.plurals.nav_texts to s.texts, R.plurals.nav_comments to s.comments,
                R.plurals.nav_highlights to s.highlights, R.plurals.nav_strokes to s.strokes,
            ).filter { it.second > 0 }.map { (id, n) -> pluralStringResource(id, n, n) }.joinToString(", ")
            Column(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(i == current, role = Role.Button) { onSelect(i) }
                    .background(if (i == current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(stringResource(R.string.editor_page_n, i + 1), style = MaterialTheme.typography.titleSmall)
                Text(counts, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // shortcut: 3 extraits par page, les autres se lisent sur la page
                s.excerpts.take(3).forEach {
                    Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                }
            }
            HorizontalDivider()
        }
    }
}
