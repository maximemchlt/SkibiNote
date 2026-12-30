package fr.plumier.notes.ai

import android.content.Context
import android.graphics.Bitmap
import fr.plumier.notes.canvas.ImageCache
import fr.plumier.notes.canvas.PageBackgrounds
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.data.NotesRepository
import fr.plumier.notes.model.Page
import fr.plumier.notes.text.TextIndexer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Où se trouve la page citée par une ref : carnet et index (depuis 0). */
class PageAddress(val noteId: Long, val index: Int)

/** Pages choisies, pas encore lues : le nombre de pages et d'images est connu avant tout envoi. [refs] : ref → page du carnet. */
class Selection internal constructor(internal val items: List<Item>) {
    internal class Item(
        val ref: Int, val noteId: Long, val title: String, val index: Int,
        /** 0 = la plus importante : son texte est gardé en premier si la limite est atteinte. */
        val rank: Int,
        val page: Page?, val text: String?, val image: Boolean,
    )

    val pages: Int get() = items.size
    val images: Int get() = items.count { it.image }
    val refs: Map<Int, PageAddress> = items.associate { it.ref to PageAddress(it.noteId, it.index) }
}

/** Prépare les pages envoyées à l'IA : texte lu, image JPEG si la page a de l'écriture, une photo ou un fond. */
class PageSource(context: Context) {
    private val app = context.applicationContext
    private val repo = NotesRepository.get(app)
    private val reader = TextIndexer.get(app).reader

    /** Une page, avec son image. */
    suspend fun page(noteId: Long, index: Int): Selection {
        val c = repo.load(noteId) ?: return Selection(emptyList())
        val p = c.pages.getOrNull(index) ?: return Selection(emptyList())
        return Selection(listOf(Selection.Item(1, noteId, c.title, index, 0, p, null, true)))
    }

    /** Tout le carnet : le texte de toutes les pages, les images des 20 pages les plus proches de [current]. Ref = numéro de page. */
    suspend fun notebook(noteId: Long, current: Int): Selection {
        val c = repo.load(noteId) ?: return Selection(emptyList())
        val near = PagePick.around(current, c.pages.size, c.pages.size)
        val img = near.filter { visual(c.pages[it]) }.take(NOTE_IMAGES).toSet()
        return Selection(
            near.mapIndexed { rank, i -> Selection.Item(i + 1, noteId, c.title, i, rank, c.pages[i], null, i in img) }.sortedBy { it.index },
        )
    }

    /** Tous les carnets : les 40 pages les plus proches de la question selon l'index (mots trouvés), 10 images au plus. Ref = rang. */
    suspend fun all(question: String): Selection {
        val words = PagePick.words(question)
        if (words.isEmpty()) return Selection(emptyList())
        val perWord = words.map { repo.searchPages(listOf(it)) }
        val hits = perWord.flatten().associateBy { it.pageId }
        var images = 0
        val items = PagePick.rank(perWord.map { l -> l.map { it.pageId } }, ALL_PAGES).mapIndexedNotNull { rank, id ->
            val h = hits[id] ?: return@mapIndexedNotNull null
            val page = if (images < ALL_IMAGES) repo.pageContent(id)?.takeIf { visual(it) } else null
            if (page != null) images++
            val text = listOf(h.typed, h.ink, h.doc).filter { it.isNotBlank() }.joinToString("\n")
            Selection.Item(rank + 1, h.noteId, h.title, h.position, rank, page, text, page != null)
        }
        return Selection(items)
    }

    /** Lit le texte et dessine les images, dans l'ordre des refs. Le texte total est limité, les images à 15 Mo avec le reste. */
    suspend fun build(sel: Selection): List<AiPage> = withContext(Dispatchers.Default) {
        var left = PagePick.TEXT_MAX
        val texts = HashMap<Int, String>()
        for (item in sel.items.sortedBy { it.rank }) {
            ensureActive()
            val t = PagePick.cut(item.text ?: item.page?.let { p -> read(p) }.orEmpty(), left)
            left -= t.length
            texts[item.ref] = t
        }
        var room = Gemini.MAX_BODY - 2 * texts.values.sumOf { it.length } // octets restants pour les images (base64)
        val backgrounds = PageBackgrounds(repo.imagesDir)
        val scope = CoroutineScope(SupervisorJob()) // ImageCache l'exige ; seul loadNow sert
        val cache = ImageCache(repo.imagesDir, scope) {}
        try {
            sel.items.sortedBy { it.ref }.map {
                ensureActive()
                var jpeg = if (it.image && it.page != null) jpeg(it.page, backgrounds, cache) else null
                if (jpeg != null) {
                    if (jpeg.size * 4L / 3 + 200 > room) jpeg = null else room -= (jpeg.size * 4L / 3 + 200).toInt()
                }
                AiPage(it.ref, it.title, it.index + 1, texts[it.ref].orEmpty(), jpeg)
            }
        } finally {
            backgrounds.close()
            scope.cancel()
        }
    }

    private fun visual(p: Page) = p.strokes.isNotEmpty() || p.images.isNotEmpty() || p.style.bg != null

    /** Texte tapé, écrit à la main lu, document et photos ; "" si la lecture échoue. */
    private suspend fun read(p: Page): String = try {
        val t = reader.read(p)
        listOf(t.typed, t.ink, t.doc).filter { it.isNotBlank() }.joinToString("\n")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ""
    }

    private fun jpeg(p: Page, backgrounds: PageBackgrounds, cache: ImageCache): ByteArray? = try {
        val bg = if (p.style.bg == null) null else runCatching { backgrounds.render(p.style, WIDTH) }.getOrNull()
        val bmp = PageRenderer.thumbnail(p, WIDTH, { cache.loadNow(it) }, bg)
        try {
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
        } finally {
            bmp.recycle(); bg?.recycle()
        }
    } catch (e: OutOfMemoryError) {
        null
    }

    private companion object {
        const val WIDTH = 1100
        const val NOTE_IMAGES = 20
        const val ALL_PAGES = 40
        const val ALL_IMAGES = 10
    }
}
