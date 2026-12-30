package fr.plumier.notes.text

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import fr.plumier.notes.geometry.Box
import fr.plumier.notes.geometry.turnBox
import fr.plumier.notes.geometry.unturned
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.PageStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Mot d'un PDF ; [box] en unités page, telle qu'affichée ; [line] : rang de sa ligne. */
data class PdfWord(val text: String, val box: Box, val line: Int)

/**
 * Glyphe dans le repère de son texte (points, origine en haut à gauche, lecture vers la droite) : [y] est la ligne de base,
 * [em] la taille de police, [dir] le sens du texte en quarts de tour.
 */
internal class Glyph(val text: String, val x: Float, val y: Float, val w: Float, val em: Float, val height: Float = 0f, val dir: Int = 0)

/** Mot encore dans le repère de son texte. */
internal class RawWord(val text: String, val box: Box, val base: Float, val em: Float, val dir: Int)

/** Découpe sur les espaces ; la boîte couvre hampes et jambages. */
internal fun splitWords(glyphs: List<Glyph>): List<RawWord> {
    val out = ArrayList<RawWord>()
    val text = StringBuilder()
    var box: Box? = null
    var first: Glyph? = null
    fun flush() {
        val b = box; val g = first
        if (b != null && g != null) out.add(RawWord(text.toString(), b, g.y, g.em, g.dir))
        text.clear(); box = null; first = null
    }
    for (g in glyphs) {
        if (g.text.isBlank()) { flush(); continue }
        // la hauteur donnée par PDFBox vaut souvent la moitié de la police : trop courte pour les majuscules
        val b = Box(g.x, g.y - max(0.8f * g.em, g.height), g.x + g.w, g.y + 0.22f * g.em)
        text.append(g.text)
        box = box?.union(b) ?: b
        if (first == null) first = g
    }
    flush()
    return out
}

/** Rang de ligne de chaque mot : nouvelle ligne si la base change, ou grand écart (colonnes), ou retour en arrière. */
internal fun lineRanks(words: List<RawWord>): IntArray {
    val ranks = IntArray(words.size)
    for (i in 1 until words.size) {
        val a = words[i - 1]; val b = words[i]
        val em = max(a.em, b.em)
        val same = a.dir == b.dir && abs(b.base - a.base) <= 0.5f * em && b.box.l - a.box.r <= 3f * em && b.box.l >= a.box.r - em
        ranks[i] = ranks[i - 1] + if (same) 0 else 1
    }
    return ranks
}

/**
 * [b], dans un repère [fw] × [fh] points qu'il faut tourner de [quarters] quarts de tour pour l'afficher,
 * en unités page d'une page affichée de hauteur [pageH].
 */
internal fun frameToPage(b: Box, fw: Float, fh: Float, quarters: Int, pageH: Float): Box {
    val k = PAGE_W / fw
    val h = fh * k
    val t = turnBox(Box(b.l * k, b.t * k, b.r * k, b.b * k), quarters, h)
    val ky = pageH / if (quarters.mod(2) == 1) PAGE_W * PAGE_W / h else h
    return Box(t.l, t.t * ky, t.r, t.b * ky)
}

private fun gap(v: Float, lo: Float, hi: Float) = max(max(lo - v, v - hi), 0f)

/** Rang du mot sous le point, à [slack] près, ou -1. */
fun wordAt(words: List<PdfWord>, x: Float, y: Float, slack: Float): Int {
    var best = -1
    var bestD = Float.MAX_VALUE
    for (i in words.indices) {
        val b = words[i].box
        val dx = gap(x, b.l, b.r); val dy = gap(y, b.t, b.b)
        if (dx > slack || dy > slack) continue
        val d = hypot(dx, dy)
        if (d < bestD) { best = i; bestD = d }
    }
    return best
}

/** Rang du mot le plus proche pour étendre une sélection : d'abord la ligne la plus proche, puis le mot dans cette ligne ; -1 si vide. */
fun nearestWord(words: List<PdfWord>, x: Float, y: Float): Int {
    val lines = HashMap<Int, Box>()
    for (w in words) lines[w.line] = lines[w.line]?.union(w.box) ?: w.box
    val upright = lines.values.count { it.h > it.w } * 2 > lines.size // page tournée : les lignes sont verticales
    var best = -1
    var bestY = Float.MAX_VALUE
    var bestX = Float.MAX_VALUE
    for (i in words.indices) {
        val line = lines.getValue(words[i].line)
        val w = words[i].box
        val dy = if (upright) gap(x, line.l, line.r) else gap(y, line.t, line.b)
        val dx = if (upright) gap(y, w.t, w.b) else gap(x, w.l, w.r)
        if (dy < bestY || (dy == bestY && dx < bestX)) { best = i; bestY = dy; bestX = dx }
    }
    return best
}

private fun range(words: List<PdfWord>, a: Int, b: Int): List<PdfWord> =
    if (words.isEmpty()) emptyList() else words.subList(min(a, b).coerceIn(words.indices), max(a, b).coerceIn(words.indices) + 1)

/** Texte de [a] à [b] inclus, dans n'importe quel ordre : espace entre mots, retour à la ligne entre lignes. */
fun wordsText(words: List<PdfWord>, a: Int, b: Int): String =
    range(words, a, b).groupBy { it.line }.values.joinToString("\n") { line -> line.joinToString(" ") { it.text } }

/** Un rectangle par ligne touchée de [a] à [b], du premier au dernier mot de cette ligne. */
fun wordsBoxes(words: List<PdfWord>, a: Int, b: Int): List<Box> =
    range(words, a, b).groupBy { it.line }.values.map { line -> line.map { it.box }.reduce(Box::union) }

/** Mots des pages de PDF, gardés pour les dernières pages lues ; le dernier document reste ouvert. */
class PdfWords(context: Context, private val dir: File) {
    private val app = context.applicationContext
    private val lock = Any()
    private var pdfName: String? = null
    private var pdf: PDDocument? = null
    private val bad = HashSet<String>()
    @Volatile private var closed = false
    private val pages = object : LinkedHashMap<String, List<PdfWord>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PdfWord>>): Boolean = size > MAX_PAGES
    }

    init {
        PDFBoxResourceLoader.init(app)
    }

    /** Mots de la page dans l'ordre de lecture ; vide sans texte, fichier illisible ou page qui n'est pas un PDF. */
    suspend fun of(style: PageStyle): List<PdfWord> {
        val name = style.bg
        if (name == null || !style.isPdf) return emptyList()
        return withContext(Dispatchers.IO) { read(name, style) }
    }

    private fun read(name: String, style: PageStyle): List<PdfWord> = synchronized(lock) {
        if (closed || name in bad) return emptyList()
        val key = "$name#${style.bgIndex}#${style.turn}#${style.h}"
        pages[key]?.let { return it }
        try {
            var doc = pdf
            if (doc == null || pdfName != name) {
                closePdf()
                val mem = MemoryUsageSetting.setupTempFileOnly().setTempDir(app.cacheDir)
                doc = try {
                    PDDocument.load(File(dir, name), mem)
                } catch (e: Exception) {
                    bad.add(name); return emptyList()
                }
                pdf = doc; pdfName = name
            }
            if (style.bgIndex !in 0 until doc.numberOfPages) return emptyList()
            extract(doc, style).also { pages[key] = it }
        } catch (e: Exception) {
            emptyList()
        } catch (e: OutOfMemoryError) {
            closePdf()
            emptyList()
        }
    }

    private fun extract(doc: PDDocument, style: PageStyle): List<PdfWord> {
        val raw = ArrayList<RawWord>()
        val stripper = object : PDFTextStripper() {
            override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                raw.addAll(splitWords(textPositions.map {
                    Glyph(it.unicode, it.xDirAdj, it.yDirAdj, it.widthDirAdj, abs(it.yScale), it.heightDir, (it.dir / 90f).toInt())
                }))
            }
        }
        stripper.sortByPosition = true // shortcut: deux colonnes alignées se lisent entrelacées ; regrouper par colonne si besoin
        stripper.startPage = style.bgIndex + 1
        stripper.endPage = style.bgIndex + 1
        stripper.getText(doc)

        // PdfRenderer montre la CropBox tournée selon Rotate ; PDFBox compte depuis la CropBox non tournée, dans le sens du texte.
        val page = doc.getPage(style.bgIndex)
        val crop = page.cropBox
        val rotate = page.rotation / 90
        val pageH = style.unturned().h
        val ranks = lineRanks(raw)
        return raw.mapIndexed { i, w ->
            val side = w.dir % 2 == 1
            val box = frameToPage(w.box, if (side) crop.height else crop.width, if (side) crop.width else crop.height, rotate - w.dir, pageH)
            PdfWord(w.text, turnBox(box, style.turn, pageH), ranks[i])
        }
    }

    private fun closePdf() {
        try { pdf?.close() } catch (_: Exception) {}
        pdf = null; pdfName = null
    }

    /** Sûr même si une lecture est en cours : la fermeture attend son tour, sans bloquer l'appelant. */
    fun close() {
        closed = true
        CoroutineScope(Dispatchers.IO).launch { synchronized(lock) { closePdf(); pages.clear() } }
    }

    private companion object {
        const val MAX_PAGES = 8
    }
}
