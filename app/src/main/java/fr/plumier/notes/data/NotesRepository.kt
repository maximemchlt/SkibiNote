package fr.plumier.notes.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.sqlite.db.SimpleSQLiteQuery
import fr.plumier.notes.library.Folders
import fr.plumier.notes.model.decodePlot
import fr.plumier.notes.model.encodePlot
import fr.plumier.notes.model.Change
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.TextItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

class NoteContent(val title: String, val pages: List<Page>)

/**
 * Stockage local. Les écritures passent toutes par un seul fil, dans l'ordre des appels, et dans
 * une portée liée au processus : quitter l'écran ne perd donc pas la dernière modification.
 */
class NotesRepository private constructor(context: Context) {
    private val db = Room.databaseBuilder(context, NotesDb::class.java, "notes.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10).build()
    private val dao = db.dao()
    private val resolver = context.contentResolver
    /** Photos, fonds de page et PDF importés. */
    val imagesDir = File(context.filesDir, "images").apply { mkdirs() }
    val templates = Templates(context)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val lastId = AtomicLong()
    private val _writeFailures = MutableStateFlow(0)
    /** Compte les écritures abandonnées (disque plein…) : l'éditeur avertit à chaque hausse. */
    val writeFailures: StateFlow<Int> = _writeFailures

    init {
        scope.launch {
            lastId.set(dao.maxItemId())
            // photos orphelines (note supprimée, insertion annulée) : nettoyées au démarrage
            val used = (dao.imageFiles() + dao.backgroundFiles() + dao.coverFiles() + templates.all.value.mapNotNull { it.style.bg }).toSet()
            imagesDir.listFiles()?.forEach { if (it.name !in used) it.delete() }
        }
    }

    /** Rend la main quand les écritures déjà demandées sont faites. */
    suspend fun awaitWrites() = withContext(io) {}

    // --- bibliothèque ---
    val notes: Flow<List<NoteSummary>> = dao.summaries()
    val trashed: Flow<List<NoteSummary>> = dao.trashed()

    /** [pages] : au moins une page. Un contenu déjà rempli (restauration) reçoit de nouveaux ids. */
    suspend fun createNote(
        title: String, folder: String, cover: Int, pages: List<Page>, favorite: Boolean = false, subject: String = "",
        coverFile: String? = null,
    ): Long = withContext(io) {
        val now = System.currentTimeMillis()
        db.runInTransaction<Long> {
            val id = dao.insertNote(NoteEntity(title = title, folder = folder, cover = cover, createdAt = now, updatedAt = now, favorite = favorite, subject = subject, coverFile = coverFile))
            pages.forEachIndexed { i, p -> insert(id, i, p) }
            id
        }
    }

    /** Écrit la page et son contenu avec de nouveaux ids ; renvoie la page telle qu'enregistrée. */
    private fun insert(noteId: Long, position: Int, p: Page): Page {
        val id = dao.insertPage(PageEntity(noteId, position, p.style).copy(bookmark = p.bookmark, outline = p.outline))
        val items = Items(p.strokes, p.images, p.texts).renewed()
        put(id, items)
        return Page(id, p.style, items.strokes, items.images, items.texts, p.bookmark, p.outline)
    }

    /** Copie avec de nouveaux ids, même ordre de superposition. */
    fun Items.renewed() = Items(
        strokes.map { s -> newItemId().let { s.copy(id = it, z = it) } },
        images.map { it.copy(id = newItemId()) },
        texts.map { it.copy(id = newItemId()) },
    )

    fun renameNote(id: Long, title: String) = write { dao.rename(id, title) }
    fun moveNote(id: Long, folder: String) = write { dao.move(id, folder) }
    fun setCover(id: Long, cover: Int, coverFile: String?) = write { dao.setCover(id, cover, coverFile) }
    fun moveNotes(ids: Collection<Long>, folder: String) = batch(ids) { part -> part.forEach { dao.move(it, folder) } }

    // --- corbeille ---
    fun trash(ids: Collection<Long>) = batch(ids) { dao.trash(it, System.currentTimeMillis()) }
    fun untrash(ids: Collection<Long>) = batch(ids) { dao.untrash(it) }
    fun deleteForever(ids: Collection<Long>) = batch(ids) { dao.deleteForever(it) }
    fun emptyTrash() = write { dao.emptyTrash() }

    /** Une transaction, par lots : SQLite limite le nombre de paramètres d'une requête. */
    private fun batch(ids: Collection<Long>, block: (List<Long>) -> Unit) {
        val parts = ids.toList().chunked(500) // copie : la sélection de l'appelant peut changer avant l'écriture
        write { db.runInTransaction(Runnable { parts.forEach(block) }) }
    }

    /** Octets des traits et des fichiers utilisés par le carnet. */
    suspend fun noteSize(noteId: Long): Long = withContext(Dispatchers.IO) {
        dao.strokeBytes(noteId) + dao.noteFiles(noteId).sumOf { File(imagesDir, it).length() }
    }
    fun setFavorite(id: Long, favorite: Boolean) = write { dao.setFavorite(id, favorite) }
    fun setSubject(id: Long, subject: String) = write { dao.setSubject(id, subject) }

    /** Copie complète (dossier, couverture, matière, pages) ; null si la note n'existe plus. */
    suspend fun duplicateNote(id: Long, title: String): Long? = withContext(io) {
        val n = dao.note(id) ?: return@withContext null
        val c = load(id) ?: return@withContext null
        createNote(title, n.folder, n.cover, c.pages, subject = n.subject, coverFile = n.coverFile)
    }

    // --- dossiers ---
    val folders: Flow<List<FolderEntity>> = dao.folders()

    /** Un dossier qui n'existe que par ses carnets est d'abord enregistré. */
    fun toggleFolderFavorite(path: String) {
        val p = Folders.clean(path)
        if (p.isNotEmpty()) write {
            db.runInTransaction(Runnable { dao.insertFolder(FolderEntity(p)); dao.flipFavorite(p) })
        }
    }

    fun createFolder(path: String) {
        val p = Folders.clean(path)
        if (p.isNotEmpty()) write { dao.insertFolder(FolderEntity(p)) }
    }

    /** Renomme ou déplace [from] vers [to] avec ses sous-dossiers et carnets, en une transaction ; fusionne si [to] existe. */
    suspend fun moveFolder(from: String, to: String) = withContext(io) {
        val f = Folders.clean(from)
        val t = Folders.clean(to)
        if (f == t) return@withContext
        require(f.isNotEmpty() && t.isNotEmpty() && !Folders.within(t, f)) { "Dossier de destination invalide" }
        relocateFolder(f, t, keepSelf = true)
    }

    /** Les carnets et sous-dossiers remontent dans le parent ; aucune note n'est effacée. */
    suspend fun deleteFolder(path: String) = withContext(io) {
        val p = Folders.clean(path)
        if (p.isEmpty()) return@withContext
        relocateFolder(p, Folders.parent(p), keepSelf = false)
    }

    /** [from] devient [to] ("" = racine) : dossiers enregistrés et carnets. [from] lui-même n'est gardé que si [keepSelf]. */
    private fun relocateFolder(from: String, to: String, keepSelf: Boolean) {
        db.runInTransaction(Runnable {
            val moved = dao.folderList().filter { Folders.within(it.path, from) }
            // tout supprimer avant de réinsérer : un nouveau chemin peut égaler un ancien
            moved.forEach { dao.deleteFolder(it.path) }
            for (f in moved) if (keepSelf || f.path != from) {
                val path = Folders.moved(f.path, from, to)
                if (path.isEmpty()) continue
                dao.insertFolder(FolderEntity(path))
                if (f.favorite) dao.markFavorite(path) // fusion : favori si l'un des deux l'était
            }
            for (n in dao.noteFolders()) if (Folders.within(n.folder, from)) dao.move(n.id, Folders.moved(n.folder, from, to))
        })
    }

    // --- contenu d'une note ---
    /** null si la note n'existe plus ou est à la corbeille. */
    suspend fun load(noteId: Long): NoteContent? = withContext(io) {
        val note = dao.note(noteId)?.takeIf { it.trashedAt == 0L } ?: return@withContext null
        // shortcut: toute la note est en mémoire, charger page par page au-delà de ~100 pages denses
        NoteContent(note.title, dao.pages(noteId).map(::pageOf))
    }

    /**
     * Première page (par position) avec son contenu, null si le carnet n'a plus de page. Lecture seule, hors du fil
     * d'écriture : Room tolère les lectures concurrentes et on ne lit que ce qui est déjà validé.
     */
    suspend fun firstPage(noteId: Long): Page? = withContext(Dispatchers.IO) { dao.firstPage(noteId)?.let(::pageOf) }

    private fun pageOf(p: PageEntity) = Page(
        p.id, p.style,
        dao.strokes(p.id).map { Stroke(it.id, it.tool, it.color, it.width, PointCodec.decode(it.points), it.z, it.line, it.shape, it.fill, decodePlot(it.plot), Dash(it.dashLen, it.dashGap).safe()) },
        dao.images(p.id).map { ImageItem(it.id, it.file, it.x, it.y, it.w, it.h, it.rotation) },
        dao.texts(p.id).map { TextItem(it.id, it.text, it.x, it.y, it.w, it.size, it.color, it.font, it.align, it.rotation, it.comment, it.latex, it.closed) },
        p.bookmark, p.outline,
    )

    /** Id unique et croissant pour un trait, une image ou un texte. À appeler après [load]. */
    fun newItemId(): Long = lastId.incrementAndGet()

    /** Applique des changements en une seule transaction. */
    fun apply(noteId: Long, changes: List<Change>) = edit(noteId) {
        for (pageId in changes.map { it.page() }.toSet()) dao.bumpRev(pageId) // l'index relira ces pages
        for (c in changes) when (c) {
            is Change.Put -> put(c.pageId, c.items)
            // par lots : SQLite limite le nombre de paramètres d'une requête
            is Change.Delete -> for (ids in c.ids.chunked(500)) { dao.deleteStrokes(ids); dao.deleteImages(ids); dao.deleteTexts(ids) }
            is Change.Style -> c.style.let { s -> dao.setStyle(c.pageId, s.paper, s.color, s.spacing, s.margin, s.h, s.wPt, s.bg, s.bgIndex, s.turn) }
        }
    }

    private fun Change.page() = when (this) {
        is Change.Put -> pageId
        is Change.Delete -> pageId
        is Change.Style -> pageId
    }

    private fun put(p: Long, items: Items) {
        dao.putStrokes(items.strokes.map { StrokeEntity(it.id, p, it.tool, it.color, it.widthDp, PointCodec.encode(it.points), it.z, it.line, it.shape, it.fill, it.plot?.let(::encodePlot), it.dash.len, it.dash.gap) })
        dao.putImages(items.images.map { ImageEntity(it.id, p, it.file, it.x, it.y, it.w, it.h, it.rotation) })
        dao.putTexts(items.texts.map { TextEntity(it.id, p, it.text, it.x, it.y, it.w, it.size, it.color, it.font, it.align, it.rotation, it.comment, it.latex, it.closed) })
    }

    /** Insère [pages] (contenu compris, nouveaux ids) à l'index donné et les renvoie. [pageIds] = pages actuelles, dans l'ordre. */
    suspend fun insertPages(noteId: Long, index: Int, pages: List<Page>, pageIds: List<Long>): List<Page> = withContext(io) {
        db.runInTransaction<List<Page>> {
            val added = pages.mapIndexed { i, p -> insert(noteId, index + i, p) }
            (pageIds.take(index) + added.map { it.id } + pageIds.drop(index)).forEachIndexed { i, p -> dao.setPosition(p, i) }
            dao.touch(noteId, System.currentTimeMillis())
            added
        }
    }

    fun reorderPages(noteId: Long, pageIds: List<Long>) = edit(noteId) { pageIds.forEachIndexed { i, p -> dao.setPosition(p, i) } }

    fun deletePage(noteId: Long, pageId: Long) = edit(noteId) { dao.deletePage(pageId) }

    /** Place la page à la fin de [to]. Faux si [to] n'existe plus (ou est à la corbeille) ou si c'est la seule page de [from]. */
    suspend fun movePage(pageId: Long, from: Long, to: Long): Boolean = movePages(listOf(pageId), from, to)

    /** Place les pages, dans l'ordre donné, à la fin de [to]. Tout ou rien : [from] doit garder au moins une page. */
    suspend fun movePages(pageIds: List<Long>, from: Long, to: Long): Boolean {
        val ids = pageIds.toSet() // copie ordonnée : la sélection de l'appelant peut changer avant l'écriture
        return withContext(io) { db.runInTransaction<Boolean> {
            val pages = dao.pages(from)
            val rest = pages.filter { it.id !in ids }
            if (from == to || ids.isEmpty() || dao.note(to)?.trashedAt != 0L || rest.isEmpty() || pages.size - rest.size != ids.size) {
                return@runInTransaction false
            }
            val end = dao.pages(to).size
            ids.forEachIndexed { i, id -> dao.relocate(id, to, end + i) }
            rest.forEachIndexed { i, p -> dao.setPosition(p.id, i) }
            val now = System.currentTimeMillis()
            dao.touch(from, now)
            dao.touch(to, now)
            true
        } }
    }

    // --- signets, plan, corbeille de pages ---
    // Ils touchent la date du carnet : la sauvegarde Drive repère ainsi le changement.
    fun setBookmark(noteId: Long, pageId: Long, on: Boolean) = edit(noteId) { dao.setBookmark(noteId, pageId, on) }
    fun setOutline(noteId: Long, pageId: Long, title: String?) = edit(noteId) { dao.setOutline(noteId, pageId, title) }

    /** Faux, sans rien faire, s'il ne resterait aucune page. */
    suspend fun trashPages(noteId: Long, pageIds: Collection<Long>): Boolean {
        val ids = pageIds.toSet()
        return withContext(io) {
            db.runInTransaction<Boolean> {
                val (gone, rest) = dao.pages(noteId).partition { it.id in ids }
                if (rest.isEmpty()) return@runInTransaction false
                if (gone.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    gone.forEach { dao.setPageTrashedAt(it.id, now) }
                    rest.forEachIndexed { i, p -> dao.setPosition(p.id, i) }
                    dao.touch(noteId, now)
                }
                true
            }
        }
    }

    /** Remet la page à la fin du carnet et la renvoie avec son contenu ; null si elle n'est pas à la corbeille. */
    suspend fun untrashPage(noteId: Long, pageId: Long): Page? = withContext(io) {
        db.runInTransaction<Page?> {
            val p = dao.page(pageId)?.takeIf { it.noteId == noteId && it.trashedAt > 0 } ?: return@runInTransaction null
            dao.setPosition(pageId, dao.pages(noteId).size)
            dao.setPageTrashedAt(pageId, 0)
            dao.touch(noteId, System.currentTimeMillis())
            pageOf(p)
        }
    }

    /** Les plus récemment supprimées d'abord. Sur le fil d'écriture : voit les suppressions déjà demandées. */
    suspend fun trashedPages(noteId: Long): List<Page> = withContext(io) { dao.trashedPages(noteId).map(::pageOf) }

    /** Définitif ; sans effet sur une page qui n'est pas à la corbeille. */
    fun deleteTrashedPage(noteId: Long, pageId: Long) = write { dao.deleteTrashedPage(noteId, pageId) }

    // --- index de recherche ---
    /** Pages à (re)lire : sans texte, modifiées depuis, ou dont l'écriture n'a pas été lue alors que [inkReady]. */
    suspend fun stalePages(inkReady: Boolean): List<PageRef> = withContext(io) { dao.stalePages(inkReady) }

    suspend fun pageContent(pageId: Long): Page? = withContext(io) { dao.page(pageId)?.takeIf { it.trashedAt == 0L }?.let(::pageOf) }

    /** Ne touche ni la révision ni la date de la note. */
    suspend fun saveText(t: PageTextEntity) = withContext(io) {
        db.runInTransaction(Runnable { if (dao.page(t.pageId) != null) dao.putPageText(t) })
    }

    /**
     * [words] déjà normalisés : tous doivent être dans le texte. 200 résultats au plus, pris dans [notes] (null : partout),
     * d'abord les pages où les mots se suivent, puis les carnets récents. Lecture seule : ne fait pas la queue derrière les écritures.
     */
    suspend fun searchPages(words: List<String>, notes: Collection<Long>? = null): List<PageHit> = withContext(Dispatchers.IO) {
        if (words.isEmpty() || notes?.isEmpty() == true) return@withContext emptyList()
        fun like(s: String) = "%" + s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val sql = "SELECT p.id AS pageId, p.noteId AS noteId, p.position AS position, n.title AS title, n.folder AS folder, " +
            "t.typed AS typed, t.ink AS ink, t.doc AS doc FROM page_text t JOIN pages p ON p.id = t.pageId JOIN notes n ON n.id = p.noteId " +
            "WHERE n.trashedAt = 0 AND p.trashedAt = 0 AND " + words.joinToString(" AND ") { "t.folded LIKE ? ESCAPE '\\'" } +
            (if (notes == null) "" else " AND n.id IN (${notes.joinToString(",")})") +
            " ORDER BY t.folded LIKE ? ESCAPE '\\' DESC, n.updatedAt DESC, n.id DESC, p.position LIMIT 200"
        dao.searchPages(SimpleSQLiteQuery(sql, (words.map(::like) + like(words.joinToString(" "))).toTypedArray()))
    }

    /** Nombre de pages lues : change quand l'index avance. */
    val indexState: Flow<Int> = dao.pageTextCount()

    /**
     * Copie une photo dans l'appli, réduite à [MAX_IMAGE_PX]. Retourne (nom de fichier, largeur, hauteur).
     * Lève une IOException si l'image est illisible.
     */
    suspend fun importImage(uri: Uri): Triple<String, Int, Int> = withContext(Dispatchers.IO) {
        // ImageDecoder applique l'orientation EXIF
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val s = MAX_IMAGE_PX.toFloat() / max(info.size.width, info.size.height)
            if (s < 1f) d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
        }
        val name = UUID.randomUUID().toString()
        File(imagesDir, name).outputStream().use {
            bmp.compress(if (bmp.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, it)
        }
        Triple(name, bmp.width, bmp.height)
    }

    /**
     * Copie un PDF dans l'appli et renvoie une page vide par page du document, au même format.
     * Lève une SecurityException si le PDF est protégé par mot de passe, une IOException s'il est illisible.
     */
    suspend fun importPdf(uri: Uri): List<Page> = withContext(Dispatchers.IO) {
        val name = UUID.randomUUID().toString() + ".pdf"
        val file = File(imagesDir, name)
        try {
            (resolver.openInputStream(uri) ?: throw IOException("PDF introuvable")).use { i -> file.outputStream().use { i.copyTo(it) } }
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    List(pdf.pageCount) { i ->
                        pdf.openPage(i).use { p ->
                            Page(0, PageStyle(Paper.BLANK, WHITE, h = PAGE_W * p.height / p.width, wPt = p.width.toFloat(), bg = name, bgIndex = i))
                        }
                    }
                }
            }.ifEmpty { throw IOException("PDF vide") }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    // Un échec ne doit pas tuer le processus. L'attente bloque volontairement le fil d'écriture : les écritures
    // suivantes ne doivent pas passer devant celle qu'on réessaie.
    private fun write(block: () -> Unit) {
        scope.launch {
            try {
                try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { Thread.sleep(RETRY_MS); block() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _writeFailures.update { it + 1 }
            }
        }
    }

    private fun edit(noteId: Long, block: () -> Unit) = write {
        db.runInTransaction { block(); dao.touch(noteId, System.currentTimeMillis()) }
    }

    companion object {
        private const val MAX_IMAGE_PX = 2048
        private const val RETRY_MS = 500L
        private const val WHITE = 0xFFFFFFFF.toInt()
        @Volatile private var instance: NotesRepository? = null
        fun get(context: Context): NotesRepository = instance ?: synchronized(this) {
            instance ?: NotesRepository(context.applicationContext).also { instance = it }
        }
    }
}
