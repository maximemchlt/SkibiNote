@file:OptIn(ExperimentalLayoutApi::class)

package fr.plumier.notes.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.data.NotesRepository
import fr.plumier.notes.export.ImageFormat
import fr.plumier.notes.export.NoteExporter
import fr.plumier.notes.export.ShareFiles
import fr.plumier.notes.model.Page
import fr.plumier.notes.text.TextIndexer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

/** [label] null : le nom vient d'une ressource (traduisible), les sigles PDF, PNG et JPEG restent tels quels. */
private enum class Fmt(val label: String?, val mime: String) {
    PDF("PDF", "application/pdf"), PNG("PNG", "image/png"), JPEG("JPEG", "image/jpeg"), TEXT(null, "text/plain")
}

/**
 * Exporte [pages] en PDF ou en images, pour partager, enregistrer ou imprimer. [current] = page affichée, null si
 * l'appelant n'en a pas (bibliothèque) : seul « toutes les pages » est alors proposé.
 * Le travail vit dans la portée de la boîte : fermer la boîte l'annule.
 */
@Composable
fun ExportDialog(title: String, pages: List<Page>, current: Int?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fmt by rememberSaveable { mutableStateOf(Fmt.PDF) }
    var all by rememberSaveable { mutableStateOf(current == null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // les fichiers produits restent là jusqu'à ce que l'utilisateur ait choisi la destination
    var pending by remember { mutableStateOf<List<File>>(emptyList()) }
    // texte : une page écrite sans modèle de reconnaissance ; proposer le téléchargement ou continuer sans
    var inkMissing by remember { mutableStateOf(false) }
    var inkSkipped by remember { mutableStateOf(false) }
    val base = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "SkibiNote" }

    fun work(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = context.getString(R.string.export_error)
            } catch (e: OutOfMemoryError) {
                error = context.getString(R.string.export_error)
            } finally {
                busy = false
            }
        }
    }

    /** Null si le texte attend la décision sur l'écriture (la boîte la propose alors). */
    suspend fun render(): List<File>? {
        val dir = ShareFiles.workDir(context)
        val exporter = NoteExporter(context, NotesRepository.get(context).imagesDir)
        val list = if (all || current == null) pages else listOf(pages[current.coerceIn(pages.indices)])
        return when (fmt) {
            Fmt.PDF -> listOf(File(dir, "$base.pdf").also { exporter.pdf(list, it) })
            Fmt.TEXT -> {
                val reader = TextIndexer.get(context).reader
                val texts = list.map { reader.read(it) }
                if (!inkSkipped && texts.any { !it.inkDone }) { inkMissing = true; return null }
                // numéro de la page dans le carnet, même quand une seule page est exportée
                val out = StringBuilder(title).append('\n')
                for ((i, t) in texts.withIndex()) {
                    out.append("\n--- Page ").append(pages.indexOfFirst { it.id == list[i].id } + 1).append(" ---\n")
                    for (s in listOf(t.typed, t.ink, t.doc)) if (s.isNotBlank()) out.append(s.trim()).append('\n')
                }
                listOf(File(dir, "$base.txt").also { it.writeText(out.toString()) })
            }
            else -> exporter.images(list, if (fmt == Fmt.PNG) ImageFormat.PNG else ImageFormat.JPEG, dir, base)
        }
    }

    fun saved() {
        Toast.makeText(context, R.string.export_saved, Toast.LENGTH_SHORT).show()
        onDismiss()
    }
    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(fmt.mime)) { uri ->
        val f = pending.firstOrNull()
        if (uri != null && f != null) work { ShareFiles.copyTo(context, f, uri); saved() }
    }
    val ink = remember { TextIndexer.get(context).ink }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && pending.isNotEmpty()) work { ShareFiles.copyToFolder(context, pending, uri, fmt.mime); saved() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.export_format), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Fmt.entries.forEach { f -> FilterChip(fmt == f, { fmt = f }, { Text(f.label ?: stringResource(R.string.export_format_text)) }, enabled = !busy) }
                }
                if (current != null) {
                    Text(stringResource(R.string.export_pages), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!all, { all = false }, { Text(stringResource(R.string.export_this_page)) }, enabled = !busy)
                        FilterChip(all, { all = true }, { Text(stringResource(R.string.export_all_pages)) }, enabled = !busy)
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (inkMissing && fmt == Fmt.TEXT) {
                    Text(stringResource(R.string.export_ink_missing), style = MaterialTheme.typography.bodyMedium)
                    Button(
                        onClick = {
                            // une fois le modèle là, un nouvel export lit l'écriture
                            work { ink.download(); inkMissing = false }
                        },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.export_ink_download)) }
                    OutlinedButton(
                        onClick = { inkSkipped = true; inkMissing = false },
                        enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.export_ink_skip)) }
                }
                Button(
                    onClick = { work { val files = render() ?: return@work; ShareFiles.share(context, files, fmt.mime); onDismiss() } },
                    enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.export_share)) }
                OutlinedButton(
                    onClick = {
                        work {
                            pending = render() ?: return@work
                            if (pending.size == 1) createFile.launch(pending[0].name) else pickFolder.launch(null)
                        }
                    },
                    enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.export_save)) }
                if (fmt == Fmt.PDF) OutlinedButton(
                    onClick = { work { val files = render() ?: return@work; ShareFiles.print(context, files[0], base); onDismiss() } },
                    enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.export_print)) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    )
}
