package fr.plumier.notes.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream
import com.tom_roush.pdfbox.util.Matrix
import fr.plumier.notes.canvas.PageBackgrounds
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.model.COMMENT_SIZE
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ImageFormat { PNG, JPEG }

/** Nom de fichier sûr tiré d'un titre : accents gardés, caractères interdits remplacés, jamais vide. */
fun safeFileName(title: String, maxLength: Int = 60): String {
    val s = title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").replace(Regex("\\s+"), " ")
        .trim { it == '.' || it == ' ' }.take(maxLength)
        .let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
        .trim { it == '.' || it == ' ' }
    return s.ifEmpty { "Carnet" }
}

/** Export des pages en PDF (annotations vectorielles) ou en images. Bloquant sur Dispatchers.IO, annulable entre les pages. */
class NoteExporter(context: Context, private val imagesDir: File) {
    private val app = context.applicationContext

    /** Place de [pages] (au moins une) dans [out], écrasé s'il existe. Aucun fichier intermédiaire ne reste, même en cas d'erreur. */
    suspend fun pdf(pages: List<Page>, out: File) = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "Aucune page à exporter" }
        val tmp = File(out.path + ".tmp")
        val parts = ArrayList<File>()
        try {
            if (pages.size <= CHUNK) pdfPart(pages, tmp) else {
                // PdfDocument garde toutes ses pages en mémoire native jusqu'à writeTo : on exporte par morceaux puis on les recolle
                for ((k, chunk) in pages.chunked(CHUNK).withIndex()) {
                    currentCoroutineContext().ensureActive()
                    val part = File(out.path + ".part$k")
                    parts.add(part)
                    pdfPart(chunk, part)
                }
                join(parts, tmp)
            }
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            tmp.delete(); parts.forEach { it.delete() }
        }
    }

    private suspend fun pdfPart(pages: List<Page>, dest: File) {
        val base = File(dest.path + ".base")
        try {
            drawBase(pages, base)
            if (pages.any { it.style.isPdf || it.texts.any { t -> t.comment } }) merge(pages, base, dest) else base.renameTo(dest)
        } finally {
            base.delete()
        }
    }

    /** Recolle les morceaux dans l'ordre, avec la même importation de page que [merge]. */
    private suspend fun join(parts: List<File>, dest: File) {
        PDFBoxResourceLoader.init(app)
        val mem = MemoryUsageSetting.setupTempFileOnly().setTempDir(dest.absoluteFile.parentFile)
        val open = ArrayList<PDDocument>()
        try {
            val dst = PDDocument(mem).also { open.add(it) }
            for (f in parts) {
                currentCoroutineContext().ensureActive()
                val src = PDDocument.load(f, mem).also { open.add(it) }
                for (i in 0 until src.getNumberOfPages()) dst.adopt(src.getPage(i))
            }
            dst.save(dest)
        } finally {
            open.forEach { try { it.close() } catch (_: Exception) { } }
        }
    }

    /** Une page par fichier, 1600 px de large. Un seul fichier : "<base>.png", sinon "<base>-01.png". */
    suspend fun images(pages: List<Page>, format: ImageFormat, dir: File, baseName: String): List<File> = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val ext = if (format == ImageFormat.PNG) "png" else "jpg"
        val digits = max(2, pages.size.toString().length)
        val made = ArrayList<File>()
        val bgs = PageBackgrounds(imagesDir)
        val decoder = Decoder()
        try {
            for ((i, p) in pages.withIndex()) {
                currentCoroutineContext().ensureActive()
                val name = if (pages.size == 1) "$baseName.$ext" else "$baseName-${(i + 1).toString().padStart(digits, '0')}.$ext"
                val f = File(dir, name)
                made.add(f)
                val bmp = Bitmap.createBitmap(IMAGE_W, (IMAGE_W * p.style.h / PAGE_W).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                val bg = bgs.render(p.style, IMAGE_W)
                try {
                    val c = Canvas(bmp)
                    c.drawColor(Color.WHITE)
                    c.scale(bmp.width / PAGE_W, bmp.height / p.style.h)
                    PageRenderer.draw(c, p, decoder::get, background = bg)
                    f.outputStream().use {
                        if (format == ImageFormat.PNG) bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                        else bmp.compress(Bitmap.CompressFormat.JPEG, 92, it)
                    }
                } finally {
                    bmp.recycle(); bg?.recycle()
                }
            }
            made.toList()
        } catch (e: Throwable) {
            made.forEach { it.delete() }
            throw e
        } finally {
            bgs.close()
        }
    }

    /** Étape A : annotations seules (papier seulement hors pages PDF), une page PdfDocument par page de carnet, vectorielles. */
    private suspend fun drawBase(pages: List<Page>, file: File) {
        val doc = PdfDocument()
        val bgs = PageBackgrounds(imagesDir)
        // même image de fond sur plusieurs pages : un seul bitmap, PdfDocument les garde tous jusqu'à writeTo
        val shared = HashMap<Triple<String?, Float, Int>, Bitmap?>()
        val decoder = Decoder()
        try {
            for ((i, p) in pages.withIndex()) {
                currentCoroutineContext().ensureActive()
                val w = p.style.wPt.roundToInt().coerceAtLeast(1)
                val h = (p.style.h * p.style.wPt / PAGE_W).roundToInt().coerceAtLeast(1)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
                try {
                    page.canvas.scale(w / PAGE_W, h / p.style.h)
                    val bg = if (p.style.isPdf || p.style.bg == null) null else shared.getOrPut(Triple(p.style.bg, p.style.h, p.style.turn)) { bgs.render(p.style, IMAGE_W) }
                    PageRenderer.draw(page.canvas, p, decoder::get, background = bg, paper = !p.style.isPdf, comments = false, toPdf = true)
                } finally {
                    doc.finishPage(page)
                }
            }
            file.outputStream().use { doc.writeTo(it) }
        } finally {
            bgs.close(); doc.close()
        }
    }

    /** Étape B : pages d'origine des PDF (sans rasterisation) + calque d'annotations + commentaires en annotations PDF. */
    private suspend fun merge(pages: List<Page>, base: File, dest: File) {
        PDFBoxResourceLoader.init(app)
        val mem = MemoryUsageSetting.setupTempFileOnly().setTempDir(dest.absoluteFile.parentFile)
        val open = ArrayList<PDDocument>()
        val sources = HashMap<String, PDDocument>()
        try {
            val ann = PDDocument.load(base, mem).also { open.add(it) }
            val dst = PDDocument(mem).also { open.add(it) }
            val layers = LayerUtility(dst)
            for ((i, p) in pages.withIndex()) {
                currentCoroutineContext().ensureActive()
                val s = p.style
                val annPage = ann.getPage(i)
                val aw = annPage.getMediaBox().getWidth()
                val ah = annPage.getMediaBox().getHeight()
                val srcPage = if (!s.isPdf) null else {
                    // un PDF d'origine illisible fait échouer l'export : jamais de page vide sans prévenir
                    sources.getOrPut(s.bg!!) { PDDocument.load(File(imagesDir, s.bg), mem).also { open.add(it) } }.getPage(s.bgIndex)
                }
                var frame = Frame(1f, 0f, 0f, 1f, 0f, 0f)
                val outPage: PDPage
                if (srcPage == null) outPage = dst.adopt(annPage) else {
                    outPage = dst.adopt(srcPage)
                    // /Rotate tourne l'original et ses annotations sans le redessiner ; frameOf en tient compte pour le calque
                    if (s.turn != 0) outPage.setRotation((outPage.getRotation() + 90 * s.turn) % 360)
                    frame = frameOf(outPage, aw, ah)
                    if (p.strokes.isNotEmpty() || p.images.isNotEmpty() || p.texts.any { !it.comment }) {
                        val form = layers.importPageAsForm(ann, i)
                        // resetContext : le contenu d'origine est isolé par q/Q, le calque part d'un état graphique propre
                        PDPageContentStream(dst, outPage, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                            cs.saveGraphicsState()
                            cs.transform(Matrix(frame.a, frame.b, frame.c, frame.d, frame.e, frame.f))
                            cs.drawForm(form)
                            cs.restoreGraphicsState()
                        }
                    }
                }
                val comments = p.texts.filter { it.comment && !it.closed }
                if (comments.isNotEmpty()) {
                    val ku = aw / PAGE_W
                    val kv = ah / s.h
                    outPage.setAnnotations(outPage.getAnnotations() + comments.map { t ->
                        val x0 = frame.x(t.x * ku, ah - t.y * kv)
                        val y0 = frame.y(t.x * ku, ah - t.y * kv)
                        val x1 = frame.x((t.x + COMMENT_SIZE) * ku, ah - (t.y + COMMENT_SIZE) * kv)
                        val y1 = frame.y((t.x + COMMENT_SIZE) * ku, ah - (t.y + COMMENT_SIZE) * kv)
                        PDAnnotationText().apply {
                            setContents(t.text)
                            setName(PDAnnotationText.NAME_COMMENT)
                            setColor(PDColor(floatArrayOf(1f, 0.92f, 0.45f), PDDeviceRGB.INSTANCE))
                            setRectangle(PDRectangle(min(x0, x1), min(y0, y1), kotlin.math.abs(x1 - x0), kotlin.math.abs(y1 - y0)))
                            setPrinted(true)
                            setAppearance(noteIcon(dst, getRectangle().getWidth(), getRectangle().getHeight()))
                        }
                    })
                }
            }
            dst.save(dest)
        } finally {
            open.forEach { try { it.close() } catch (_: Exception) { } }
        }
    }

    /** Petite note jaune : certains lecteurs, dont celui d'Android, n'affichent rien sans apparence fournie. */
    private fun noteIcon(doc: PDDocument, w: Float, h: Float): PDAppearanceDictionary {
        val form = PDAppearanceStream(doc)
        form.setBBox(PDRectangle(w, h))
        form.setResources(PDResources())
        PDPageContentStream(doc, form).use { cs ->
            cs.setNonStrokingColor(1f, 0.88f, 0.4f)
            cs.setStrokingColor(0.54f, 0.43f, 0.07f)
            cs.setLineWidth(w / 24f)
            cs.addRect(w * 0.04f, h * 0.04f, w * 0.92f, h * 0.92f)
            cs.fillAndStroke()
            for (k in 1..3) { cs.moveTo(w * 0.22f, h * k / 4f); cs.lineTo(w * 0.78f, h * k / 4f); cs.stroke() }
        }
        return PDAppearanceDictionary().apply { setNormalAppearance(form) }
    }

    /** Importe la page avec ses annotations d'origine, sans les références qui tireraient le document source entier. */
    private fun PDDocument.adopt(src: PDPage): PDPage {
        val p = importPage(src)
        if (!src.getCOSObject().containsKey(COSName.RESOURCES)) src.getResources()?.let { p.setResources(it) }
        val annots = p.getCOSObject().getDictionaryObject(COSName.ANNOTS) as? COSArray
        p.getCOSObject().removeItem(COSName.ANNOTS)
        p.getCOSObject().removeItem(COSName.B)
        val kept = COSArray()
        for (i in 0 until (annots?.size() ?: 0)) {
            val a = COSDictionary(annots!!.getObject(i) as? COSDictionary ?: continue)
            val type = a.getNameAsString(COSName.SUBTYPE)
            val uri = (a.getDictionaryObject(COSName.A) as? COSDictionary)?.getNameAsString(COSName.S) == "URI"
            // shortcut: les liens vers une autre page du PDF sont perdus, à refaire si on exporte aussi le sommaire
            if (type == "Popup" || type == "Link" && !uri) continue
            if (!uri) a.removeItem(COSName.A)
            for (k in listOf("P", "Parent", "Popup", "IRT", "AA", "Dest")) a.removeItem(COSName.getPDFName(k))
            kept.add(a)
        }
        if (kept.size() > 0) p.getCOSObject().setItem(COSName.ANNOTS, kept)
        return p
    }

    /** Transformation (u, v) -> espace utilisateur : u, v en points dans la page annotée (origine en bas à gauche). */
    private class Frame(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float) {
        fun x(u: Float, v: Float) = a * u + c * v + e
        fun y(u: Float, v: Float) = b * u + d * v + f
    }

    /** PdfRenderer montre la page recadrée (CropBox) puis tournée de /Rotate dans le sens horaire : on inverse cela. */
    private fun frameOf(pg: PDPage, aw: Float, ah: Float): Frame {
        val cb = pg.getCropBox()
        val cw = cb.getWidth(); val ch = cb.getHeight(); val cx = cb.getLowerLeftX(); val cy = cb.getLowerLeftY()
        val rot = (pg.getRotation() % 360 + 360) % 360
        val turned = rot == 90 || rot == 270
        val sx = (if (turned) ch else cw) / aw
        val sy = (if (turned) cw else ch) / ah
        return when (rot) {
            90 -> Frame(0f, sx, -sy, 0f, cx + cw, cy)
            180 -> Frame(-sx, 0f, 0f, -sy, cx + cw, cy + ch)
            270 -> Frame(0f, -sx, sy, 0f, cx, cy + ch)
            else -> Frame(sx, 0f, 0f, sy, cx, cy)
        }
    }

    /** Photos décodées à la demande, deux au plus en mémoire. */
    private inner class Decoder {
        private val lru = object : LinkedHashMap<String, Bitmap?>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap?>) = size > 2
        }

        fun get(file: String): Bitmap? = if (lru.containsKey(file)) lru[file] else decode(file).also { lru[file] = it }

        private fun decode(file: String): Bitmap? = try {
            val path = File(imagesDir, file).path
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            var s = 1
            while (max(o.outWidth, o.outHeight) / s > MAX_PHOTO_PX) s *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
        } catch (oom: OutOfMemoryError) {
            null
        }
    }

    private companion object {
        const val IMAGE_W = 1600
        const val CHUNK = 20
        const val MAX_PHOTO_PX = 2048
    }
}
