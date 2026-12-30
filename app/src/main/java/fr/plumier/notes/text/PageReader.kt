package fr.plumier.notes.text

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import fr.plumier.notes.canvas.PageBackgrounds
import fr.plumier.notes.model.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** [inkOthers] : candidats secondaires de l'écriture, seulement pour la recherche. [inkDone] faux si l'écriture n'a pas pu être lue (modèle absent). */
class PageText(val typed: String, val ink: String, val inkOthers: String, val doc: String, val inkDone: Boolean)

/** Lit tout le texte d'une page : tapé, écrit à la main, document ou photos. Une partie en échec ne fait pas échouer le reste. */
class PageReader(context: Context, private val imagesDir: File, val ink: InkModel) {
    private val app = context.applicationContext
    private val backgrounds = PageBackgrounds(imagesDir)
    private var recognizer: TextRecognizer? = null

    // texte déjà lu par fichier (ou fichier#page) : les fichiers ne changent jamais, alors que les pages sont relues à chaque modification
    private val known = HashMap<String, String>()

    private val pdfLock = Any()
    private var pdfName: String? = null
    private var pdf: PDDocument? = null
    private val badPdfs = HashSet<String>()

    init {
        PDFBoxResourceLoader.init(app)
    }

    suspend fun read(page: Page): PageText {
        val typed = page.texts.sortedWith(compareBy({ it.y }, { it.x })).map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

        var inkText = ""; var others = ""; var inkDone = true
        val lines = InkLines.group(page.strokes)
        if (lines.isNotEmpty()) {
            if (ink.state.value == InkModel.State.UNKNOWN) ink.refresh()
            if (ink.state.value != InkModel.State.READY) inkDone = false else {
                val reads = lines.map { currentCoroutineContext().ensureActive(); ink.read(it) }
                inkText = reads.map { it.best }.filter { it.isNotEmpty() }.joinToString("\n")
                others = reads.flatMap { it.others }.joinToString(" ")
            }
        }

        val parts = ArrayList<String>()
        val s = page.style
        val bg = s.bg
        if (bg != null) parts.add(if (s.isPdf) pdfText(page, bg) else imageText(bg))
        for (im in page.images.sortedWith(compareBy({ it.y }, { it.x }))) parts.add(imageText(im.file))
        return PageText(typed, inkText, others, parts.filter { it.isNotBlank() }.joinToString("\n"), inkDone)
    }

    /** Texte de la page de PDF ; reconnaissance de la page rendue si le PDF n'a pas de texte (document numérisé). */
    private suspend fun pdfText(page: Page, name: String): String {
        val key = "$name#${page.style.bgIndex}"
        cached(key)?.let { return it }
        val text = withContext(Dispatchers.IO) { strip(name, page.style.bgIndex) }.trim().ifEmpty {
            val bmp = withContext(Dispatchers.IO) { backgrounds.render(page.style, SCAN_WIDTH) }
            if (bmp == null) "" else try { recognize(bmp) } finally { bmp.recycle() }
        }
        return remember(key, text)
    }

    /** Texte d'une photo ou d'une image de fond. */
    private suspend fun imageText(name: String): String {
        cached(name)?.let { return it }
        val bmp = try {
            withContext(Dispatchers.IO) { decode(name) }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive(); return remember(name, "")
        } catch (e: OutOfMemoryError) {
            return remember(name, "")
        }
        return remember(name, try { recognize(bmp) } finally { bmp.recycle() })
    }

    private fun decode(name: String): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(imagesDir, name))) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val big = max(info.size.width, info.size.height)
        if (big > MAX_SIDE) {
            val k = MAX_SIDE.toFloat() / big
            d.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt()))
        }
    }

    /** Reconnaissance de texte imprimé de ML Kit (modèle livré avec l'appli) ; "" si elle échoue. */
    private suspend fun recognize(bmp: Bitmap): String = try {
        client().process(InputImage.fromBitmap(bmp, 0)).await().text.trim()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ""
    }

    @Synchronized
    private fun client(): TextRecognizer = recognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { recognizer = it }

    /** Texte de la page [index] d'un PDF ; le dernier document reste ouvert pour les pages suivantes. */
    private fun strip(name: String, index: Int): String = synchronized(pdfLock) {
        if (name in badPdfs) return ""
        try {
            var doc = pdf
            if (doc == null || pdfName != name) {
                closePdf()
                val mem = MemoryUsageSetting.setupTempFileOnly().setTempDir(app.cacheDir)
                doc = PDDocument.load(File(imagesDir, name), mem)
                pdf = doc; pdfName = name
            }
            if (index !in 0 until doc.numberOfPages) "" else PDFTextStripper().apply { startPage = index + 1; endPage = index + 1 }.getText(doc)
        } catch (e: Exception) {
            badPdfs.add(name); closePdf()
            ""
        }
    }

    private fun closePdf() {
        try { pdf?.close() } catch (_: Exception) {}
        pdf = null; pdfName = null
    }

    private fun cached(key: String): String? = synchronized(known) { known[key] }

    private fun remember(key: String, text: String): String { synchronized(known) { known[key] = text }; return text }

    /** Ferme le PDF ouvert, le moteur de rendu et le lecteur de texte. */
    @Synchronized
    fun close() {
        synchronized(pdfLock) { closePdf() }
        backgrounds.close()
        recognizer?.close(); recognizer = null
    }

    private companion object {
        const val SCAN_WIDTH = 1600
        const val MAX_SIDE = 2048
    }
}
