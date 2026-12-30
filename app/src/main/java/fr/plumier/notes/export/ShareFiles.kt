package fr.plumier.notes.export

import android.content.Context
import android.content.Intent
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** Partage, impression et copie des fichiers exportés (dans cacheDir/export, servis par FileProvider). */
object ShareFiles {
    private const val KEEP_MS = 60 * 60 * 1000L

    private fun uriOf(context: Context, f: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", f)

    /** Nouveau sous-dossier de travail. Les exports de moins d'une heure restent : un partage en cours peut encore les lire. */
    fun workDir(context: Context): File {
        val root = File(context.cacheDir, "export").apply { mkdirs() }
        val limit = System.currentTimeMillis() - KEEP_MS
        root.listFiles()?.forEach { if (it.lastModified() < limit) it.deleteRecursively() }
        return File(root, UUID.randomUUID().toString()).apply { mkdirs() }
    }

    fun share(context: Context, files: List<File>, mime: String) {
        val uris = files.map { uriOf(context, it) }
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun print(context: Context, pdf: File, name: String) {
        val pages = try {
            ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { fd -> PdfRenderer(fd).use { it.pageCount } }
        } catch (e: Exception) { PrintDocumentInfo.PAGE_COUNT_UNKNOWN }
        val main = Handler(Looper.getMainLooper())
        val adapter = object : PrintDocumentAdapter() {
            override fun onLayout(
                old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal,
                cb: LayoutResultCallback, extras: android.os.Bundle?,
            ) {
                if (cancel.isCanceled) return cb.onLayoutCancelled()
                val info = PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pages).build()
                cb.onLayoutFinished(info, old != new)
            }

            override fun onWrite(range: Array<out PageRange>, dest: ParcelFileDescriptor, cancel: CancellationSignal, cb: WriteResultCallback) {
                val cancelled = java.util.concurrent.atomic.AtomicBoolean()
                cancel.setOnCancelListener { cancelled.set(true) }
                // la copie se fait hors du fil principal ; les rappels y reviennent
                Thread {
                    val error = try {
                        pdf.inputStream().use { i ->
                            ParcelFileDescriptor.AutoCloseOutputStream(dest).use { o ->
                                val buf = ByteArray(64 * 1024)
                                while (!cancelled.get()) {
                                    val n = i.read(buf)
                                    if (n < 0) break
                                    o.write(buf, 0, n)
                                }
                            }
                        }
                        null
                    } catch (e: IOException) { e.message ?: "Erreur d'écriture" }
                    main.post {
                        when {
                            cancelled.get() -> cb.onWriteCancelled()
                            error != null -> cb.onWriteFailed(error)
                            else -> cb.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                        }
                    }
                }.start()
            }
        }
        context.getSystemService(PrintManager::class.java).print(name, adapter, null)
    }

    /** Copie [file] vers [target] (ACTION_CREATE_DOCUMENT). */
    suspend fun copyTo(context: Context, file: File, target: Uri) = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(target, "wt") ?: throw IOException("Impossible d'écrire le fichier")
        out.use { o -> file.inputStream().use { it.copyTo(o) } }
    }

    /** Copie [files] dans le dossier [tree] (ACTION_OPEN_DOCUMENT_TREE). */
    suspend fun copyToFolder(context: Context, files: List<File>, tree: Uri, mime: String) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        for (f in files) {
            currentCoroutineContext().ensureActive()
            val doc = DocumentsContract.createDocument(resolver, parent, mime, f.name) ?: throw IOException("Impossible de créer ${f.name}")
            copyTo(context, f, doc)
        }
    }
}
