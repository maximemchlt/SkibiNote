package fr.plumier.notes.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.ai.AiOut
import fr.plumier.notes.ai.AiRef
import fr.plumier.notes.ai.AssistantViewModel
import fr.plumier.notes.ai.Block
import fr.plumier.notes.ai.Cards
import fr.plumier.notes.ai.Markup
import fr.plumier.notes.ai.OpenQuestions
import fr.plumier.notes.ai.OutCards
import fr.plumier.notes.ai.OutDiagram
import fr.plumier.notes.ai.OutOpen
import fr.plumier.notes.ai.OutPlot
import fr.plumier.notes.ai.OutQuiz
import fr.plumier.notes.ai.OutText
import fr.plumier.notes.ai.Quiz
import fr.plumier.notes.ai.Span
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Texte avec renvois : « p. N » porte le vrai numéro de page et ouvre la page ; un renvoi sans page connue reste du texte. */
@Composable
private fun spansText(spans: List<Span>, refs: Map<Int, AiRef>, onOpen: (AiRef) -> Unit): AnnotatedString {
    val linkColor = MaterialTheme.colorScheme.primary
    val unknown = stringResource(R.string.ai_ref_unknown)
    return buildAnnotatedString {
        for (s in spans) {
            val r = if (s.ref > 0) refs[s.ref] else null
            when {
                s.ref > 0 && r == null -> append(unknown)
                r != null -> withLink(
                    LinkAnnotation.Clickable(
                        tag = "p${s.ref}",
                        styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                        linkInteractionListener = { onOpen(r) },
                    ),
                ) { append(r.label) }
                s.bold || s.italic -> withStyle(
                    SpanStyle(fontWeight = if (s.bold) FontWeight.Bold else null, fontStyle = if (s.italic) FontStyle.Italic else null),
                ) { append(s.text) }
                else -> append(s.text)
            }
        }
    }
}

@Composable
fun MarkdownText(markdown: String, refs: Map<Int, AiRef>, onOpen: (AiRef) -> Unit, modifier: Modifier = Modifier) {
    val blocks = remember(markdown) { Markup.parse(markdown) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in blocks) when (b) {
            is Block.Heading -> Text(
                spansText(b.spans, refs, onOpen), fontWeight = FontWeight.Bold,
                style = if (b.level <= 1) MaterialTheme.typography.titleLarge else if (b.level == 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            )
            is Block.Para -> Text(spansText(b.spans, refs, onOpen), style = MaterialTheme.typography.bodyMedium)
            is Block.Item -> Row(Modifier.padding(start = (b.depth * 16).dp)) {
                Text(b.marker, Modifier.width(28.dp), style = MaterialTheme.typography.bodyMedium)
                Text(spansText(b.spans, refs, onOpen), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }
            is Block.Table -> Column {
                b.rows.forEachIndexed { i, row ->
                    Row(Modifier.fillMaxWidth()) {
                        for (cell in row) Text(
                            spansText(cell, refs, onOpen), Modifier.weight(1f).padding(4.dp), style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (b.header && i == 0) FontWeight.Bold else null,
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

private fun refSuffix(ref: Int) = if (ref > 0) " [[p$ref]]" else ""

/** Fiches : toucher retourne la fiche (recto, verso et renvoi). */
@Composable
private fun CardsView(vm: AssistantViewModel, cards: Cards, refs: Map<Int, AiRef>, onOpen: (AiRef) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        cards.items.forEachIndexed { i, c ->
            val back = vm.revealed[i] == true
            Surface(
                onClick = { vm.revealed[i] = !back },
                shape = MaterialTheme.shapes.medium,
                color = if (back) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(if (back) R.string.ai_card_back else R.string.ai_card_front) + "  ${i + 1} / ${cards.items.size}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MarkdownText(if (back) c.back + refSuffix(c.ref) else c.front, refs, onOpen)
                    Text(stringResource(R.string.ai_flip), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** QCM : une réponse par question (non modifiable), explication puis score quand tout est répondu. */
@Composable
private fun QuizView(vm: AssistantViewModel, quiz: Quiz, refs: Map<Int, AiRef>, onOpen: (AiRef) -> Unit) {
    val n = quiz.items.size
    val answered = quiz.items.indices.count { vm.picked[it] != null }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        quiz.items.forEachIndexed { i, q ->
            val picked = vm.picked[i]
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MarkdownText("**${i + 1}.** ${q.question}", refs, onOpen)
                q.choices.forEachIndexed { j, choice ->
                    val good = picked != null && j == q.answer
                    val bad = picked == j && j != q.answer
                    Surface(
                        onClick = { if (picked == null) vm.picked[i] = j },
                        enabled = picked == null,
                        shape = MaterialTheme.shapes.medium,
                        color = when {
                            good -> MaterialTheme.colorScheme.primaryContainer
                            bad -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                        contentColor = when {
                            good -> MaterialTheme.colorScheme.onPrimaryContainer
                            bad -> MaterialTheme.colorScheme.onErrorContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${'A' + j}.", Modifier.width(28.dp), fontWeight = FontWeight.Bold)
                            Text(choice, Modifier.weight(1f))
                            if (good) Icon(Icons.Filled.Check, stringResource(R.string.ai_correct))
                            if (bad) Icon(Icons.Filled.Close, stringResource(R.string.ai_wrong))
                        }
                    }
                }
                if (picked != null && (q.why.isNotBlank() || q.ref > 0)) MarkdownText(q.why + refSuffix(q.ref), refs, onOpen)
            }
        }
        Text(stringResource(R.string.ai_quiz_progress, answered, n), style = MaterialTheme.typography.labelLarge)
        if (answered == n) {
            val score = quiz.items.indices.count { vm.picked[it] == quiz.items[it].answer }
            Text(stringResource(R.string.ai_quiz_score, score, n), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
        if (answered > 0) TextButton(onClick = { vm.picked.clear() }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ai_quiz_reset)) }
    }
}

/** Questions ouvertes : la réponse modèle se dévoile à la demande. */
@Composable
private fun OpenView(vm: AssistantViewModel, q: OpenQuestions, refs: Map<Int, AiRef>, onOpen: (AiRef) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        q.items.forEachIndexed { i, item ->
            val shown = vm.revealed[i] == true
            Column {
                MarkdownText("**${i + 1}.** ${item.question}", refs, onOpen)
                TextButton(onClick = { vm.revealed[i] = !shown }, Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(if (shown) R.string.ai_hide_answer else R.string.ai_show_answer))
                }
                if (shown) MarkdownText(item.answer + refSuffix(item.ref), refs, onOpen)
            }
        }
    }
}

/** Page dessinée hors du fil principal ; le fond blanc est celui du papier. */
@Composable
fun PagePreview(page: Page, number: Int, widthPx: Int, modifier: Modifier = Modifier) {
    val bmp by produceState<ImageBitmap?>(null, page) {
        value = withContext(Dispatchers.Default) { PageRenderer.thumbnail(page, widthPx, { null }, null).asImageBitmap() }
    }
    Box(
        modifier.aspectRatio(PAGE_W / page.style.h).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant),
        contentAlignment = Alignment.Center,
    ) {
        bmp?.let { Image(it, stringResource(R.string.ai_preview_page, number), Modifier.fillMaxSize()) } ?: CircularProgressIndicator(Modifier.width(24.dp))
    }
}

/** Courbe ou schéma : l'aperçu des pages que PageMaker en tire. */
@Composable
private fun PagesView(vm: AssistantViewModel, out: AiOut) {
    val pages by produceState<List<Page>?>(null, out) { value = withContext(Dispatchers.Default) { vm.pagesOf(out) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val p = pages
        when {
            p == null -> CircularProgressIndicator(Modifier.padding(8.dp))
            p.isEmpty() -> Text(stringResource(R.string.ai_err_unusable), color = MaterialTheme.colorScheme.error)
            else -> p.forEachIndexed { i, pg -> PagePreview(pg, i + 1, 900, Modifier.fillMaxWidth()) }
        }
    }
}

/** Le résultat lui-même, selon sa nature. */
@Composable
fun OutBody(vm: AssistantViewModel, out: AiOut, onOpen: (AiRef) -> Unit) {
    when (out) {
        is OutText -> MarkdownText(out.text, out.refs, onOpen)
        is OutCards -> CardsView(vm, out.cards, out.refs, onOpen)
        is OutQuiz -> QuizView(vm, out.quiz, out.refs, onOpen)
        is OutOpen -> OpenView(vm, out.open, out.refs, onOpen)
        is OutPlot, is OutDiagram -> PagesView(vm, out)
    }
}
