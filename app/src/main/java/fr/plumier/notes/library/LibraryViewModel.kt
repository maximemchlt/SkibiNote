package fr.plumier.notes.library

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteFullException
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.plumier.notes.R
import fr.plumier.notes.canvas.ImageCache
import fr.plumier.notes.canvas.PageBackgrounds
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.data.NoteEntity
import fr.plumier.notes.data.NoteSummary
import fr.plumier.notes.data.NotesRepository
import fr.plumier.notes.data.PageTemplate
import fr.plumier.notes.export.DriveBackup
import fr.plumier.notes.export.DriveResult
import fr.plumier.notes.export.NoteBackup
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import fr.plumier.notes.text.InkModel
import fr.plumier.notes.text.TextIndexer
import fr.plumier.notes.text.TextSearch
import fr.plumier.notes.ui.coverColors
import java.io.IOException
import java.text.Collator
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SortOrder { RECENT, TITLE }

/** Où l'on regarde. [All] = la racine (tout quand on cherche) ; [Files] = import et sauvegarde, sans carnets. */
sealed interface Place {
    data object All : Place
    data object Recents : Place
    data object Favorites : Place
    data class Folder(val path: String) : Place
    data class Subject(val name: String) : Place
    data object Trash : Place
    data object Files : Place
}

enum class Kind { ALL, PDF, NOTES }

/** [count] = carnets et sous-dossiers directs ; [updatedAt] = carnet le plus récent dedans, 0 si vide. */
data class FolderInfo(val path: String, val name: String, val count: Int, val favorite: Boolean = false, val updatedAt: Long = 0)

enum class Source { TYPED, INK, DOC }

/** [page] part de 0. */
data class PageResult(val noteId: Long, val page: Int, val title: String, val source: Source, val snippet: String, val ranges: List<IntRange>)

private const val DEFAULT_TITLE = "Sans titre"
private const val RECENT_COUNT = 30
private const val KRAFT_COVER = 5
private const val COVER_W = 360
private const val COVER_CACHE_BYTES = 16 * 1024 * 1024

private fun frenchCollator(): Collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

/** [deep] : un dossier couvre aussi ses sous-dossiers (recherche) ; sinon seulement les carnets placés directement dedans. */
private fun inPlace(n: NoteEntity, place: Place, deep: Boolean): Boolean = when (place) {
    Place.All -> deep || n.folder.isEmpty()
    Place.Recents, Place.Trash -> true // Trash : la liste donnée est déjà celle de la corbeille
    Place.Files -> false
    Place.Favorites -> n.favorite
    is Place.Folder -> if (deep) Folders.within(n.folder, place.path) else n.folder == place.path
    is Place.Subject -> n.subject == place.name
}

private fun ofKind(n: NoteSummary, kind: Kind): Boolean = kind == Kind.ALL || n.isPdf == (kind == Kind.PDF)

fun folderInfo(path: String, dirs: List<String>, notes: List<NoteSummary>, favorite: Boolean) = FolderInfo(
    path, Folders.name(path),
    count = notes.count { it.note.folder == path } + Folders.children(dirs, path).size,
    favorite = favorite,
    updatedAt = notes.filter { Folders.within(it.note.folder, path) }.maxOfOrNull { it.note.updatedAt } ?: 0,
)

fun filterNotes(notes: List<NoteSummary>, query: String, place: Place, sort: SortOrder, kind: Kind = Kind.ALL): List<NoteSummary> {
    val words = TextSearch.words(query)
    val filtered = notes.filter { n ->
        inPlace(n.note, place, deep = words.isNotEmpty()) && ofKind(n, kind) &&
            TextSearch.matches(TextSearch.fold("${n.note.title} ${n.note.folder} ${n.note.subject}"), words)
    }
    return when (sort) {
        SortOrder.RECENT -> filtered.sortedByDescending { if (place == Place.Trash) it.note.trashedAt else it.note.updatedAt }
        SortOrder.TITLE -> {
            val collator = frenchCollator()
            filtered.sortedWith { a, b -> collator.compare(a.note.title, b.note.title) }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = NotesRepository.get(app)
    private val indexer = TextIndexer.get(app)

    init { indexer.start() }

    private val _query = MutableStateFlow("")
    private val _place = MutableStateFlow<Place>(Place.All)
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _sort = MutableStateFlow(SortOrder.entries.firstOrNull { it.name == prefs.getString("library_sort", null) } ?: SortOrder.RECENT)
    private val _listMode = MutableStateFlow(prefs.getBoolean("library_list", false))
    private val _kind = MutableStateFlow(Kind.ALL)
    val query: StateFlow<String> = _query.asStateFlow()
    val sort: StateFlow<SortOrder> = _sort.asStateFlow()
    val listMode: StateFlow<Boolean> = _listMode.asStateFlow()
    val kind: StateFlow<Kind> = _kind.asStateFlow()

    private val notes: StateFlow<List<NoteSummary>> =
        repo.notes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val hasNotes: StateFlow<Boolean> = notes.map { it.isNotEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val trashed: StateFlow<List<NoteSummary>> =
        repo.trashed.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trashCount: StateFlow<Int> = trashed.map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val recents: StateFlow<List<NoteSummary>> = notes.map { list -> list.sortedByDescending { it.note.updatedAt }.take(RECENT_COUNT) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val favoriteNotes: StateFlow<List<NoteSummary>> = notes.map { list -> list.filter { it.note.favorite } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val savedFolders = repo.folders.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Dossiers créés à la main et dossiers des carnets, ancêtres compris. */
    val folders: StateFlow<List<String>> = combine(notes, savedFolders) { list, saved ->
        Folders.all(saved.map { it.path } + list.map { it.note.folder })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val folderInfos: StateFlow<List<FolderInfo>> = combine(folders, notes, savedFolders) { dirs, list, saved ->
        val favorites = saved.filter { it.favorite }.mapTo(HashSet()) { it.path }
        dirs.map { folderInfo(it, dirs, list, it in favorites) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val favoriteFolders: StateFlow<List<FolderInfo>> = folderInfos.map { list -> list.filter { it.favorite } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val subjects: StateFlow<List<String>> = notes.map { list ->
        list.map { it.note.subject }.filter { it.isNotBlank() }.distinct().sortedWith(frenchCollator())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Dossier ou matière disparus : retombe sur le parent existant, sinon sur « Tout »
    val place: StateFlow<Place> = combine(_place, folders, subjects) { p, dirs, subs ->
        when (p) {
            is Place.Folder -> generateSequence(p.path) { Folders.parent(it) }.firstOrNull { it.isEmpty() || it in dirs }
                ?.takeIf { it.isNotEmpty() }?.let { Place.Folder(it) } ?: Place.All
            is Place.Subject -> if (p.name in subs) p else Place.All
            else -> p
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Place.All)

    val subfolders: StateFlow<List<FolderInfo>> = combine(place, folderInfos) { p, infos ->
        when (p) {
            Place.All -> infos.filter { Folders.parent(it.path).isEmpty() }
            is Place.Folder -> infos.filter { Folders.parent(it.path) == p.path }
            Place.Favorites -> infos.filter { it.favorite }
            else -> emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val placeNotes = combine(place, notes, trashed) { p, list, trash -> p to if (p == Place.Trash) trash else list }

    val visibleNotes: StateFlow<List<NoteSummary>> =
        combine(placeNotes, _query, _sort, _kind) { (p, list), q, s, k -> filterNotes(list, q, p, s, k) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Pages dont le texte (tapé, écrit, document) contient la recherche, dans les carnets du lieu. */
    val pageHits: StateFlow<List<PageResult>> =
        combine(_query, placeNotes, _kind, repo.indexState.distinctUntilChanged()) { q, scope, k, _ -> Triple(q, scope, k) }
            .mapLatest { (q, scope, k) ->
                val (p, list) = scope
                val words = TextSearch.words(q)
                if (words.isEmpty() || p == Place.Trash || p == Place.Files) return@mapLatest emptyList<PageResult>()
                delay(250) // attend la fin de la frappe ; annulé si la recherche change
                val ids = list.filter { inPlace(it.note, p, deep = true) && ofKind(it, k) }.mapTo(HashSet()) { it.note.id }
                val hits = repo.searchPages(words, ids)
                withContext(Dispatchers.Default) { // 200 extraits : pas sur le fil principal
                    hits.map { h ->
                        val found = listOf(Source.TYPED to h.typed, Source.INK to h.ink, Source.DOC to h.doc)
                            .firstNotNullOfOrNull { (src, text) -> TextSearch.snippet(text, words)?.let { src to it } }
                        // mot trouvé seulement dans une variante de lecture : montre le début de l'écriture lue
                        PageResult(h.noteId, h.position, h.title, found?.first ?: Source.INK, found?.second?.text ?: h.ink.replace('\n', ' ').take(90), found?.second?.ranges.orEmpty())
                    }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // --- couvertures : première page, rendue une fois par état du carnet ---
    private val coverBackgrounds = PageBackgrounds(repo.imagesDir)
    private val coverRender = Mutex() // un seul rendu à la fois
    private val covers = object : LruCache<String, Bitmap>(COVER_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    override fun onCleared() = coverBackgrounds.close()

    /**
     * Page 1 du carnet en 360 px de large, null si elle est vide ou illisible. [updatedAt] fait partie de la clé :
     * toute modification de page (traits, style, ajout, suppression, déplacement) passe par touch(), donc une
     * couverture périmée n'est jamais redonnée.
     */
    suspend fun coverImage(noteId: Long, updatedAt: Long): Bitmap? {
        val key = "$noteId:$updatedAt"
        covers.get(key)?.let { return it }
        return try {
            coverRender.withLock {
                covers.get(key)?.let { return it }
                withContext(Dispatchers.Default) {
                    val page = repo.firstPage(noteId) ?: return@withContext null
                    if (page.strokes.isEmpty() && page.images.isEmpty() && page.texts.isEmpty() && page.style.bg == null) return@withContext null
                    val images = ImageCache(repo.imagesDir, viewModelScope) {} // seul loadNow sert ; libéré avec ce rendu
                    val bg = if (page.style.bg == null) null else coverBackgrounds.render(page.style, COVER_W)
                    try {
                        PageRenderer.thumbnail(page, COVER_W, { images.loadNow(it) }, bg)
                    } finally {
                        bg?.recycle()
                    }
                }?.also { covers.put(key, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    fun setQuery(q: String) { _query.value = q }
    fun go(p: Place) { _place.value = p }
    fun setSort(s: SortOrder) {
        _sort.value = s
        prefs.edit().putString("library_sort", s.name).apply()
    }
    fun setListMode(list: Boolean) {
        _listMode.value = list
        prefs.edit().putBoolean("library_list", list).apply()
    }
    fun setKind(k: Kind) { _kind.value = k }

    private val sizes = LruCache<String, Long>(500)

    /** Octets du carnet ; [updatedAt] fait partie de la clé du cache. */
    suspend fun noteSize(noteId: Long, updatedAt: Long): Long {
        val key = "$noteId:$updatedAt"
        return sizes.get(key) ?: repo.noteSize(noteId).also { sizes.put(key, it) }
    }

    /** Dossier affiché, sinon la racine. */
    private fun currentFolder(): String = (place.value as? Place.Folder)?.path.orEmpty()

    fun create(title: String, folder: String, cover: Int, coverFile: String?, style: PageStyle, subject: String, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            onCreated(repo.createNote(cleanTitle(title), Folders.clean(folder), cover, listOf(Page(0, style)), subject = subject.trim(), coverFile = coverFile))
        }
    }

    fun quickNote(onCreated: (Long) -> Unit) {
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.FRENCH).format(Date())
        create(str(R.string.data_quick_note_title, date), currentFolder(), KRAFT_COVER, null, PageStyle(Paper.LINED), "", onCreated)
    }

    /** Carnet fait par l'assistant, rangé dans le dossier affiché. */
    fun createMade(title: String, pages: List<Page>, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            onCreated(repo.createNote(cleanTitle(title), currentFolder(), coverColors.first(), pages))
        }
    }

    // --- lecture de l'écriture ---
    val inkModel: StateFlow<InkModel.State> = indexer.ink.state
    /** Pages restant à lire. */
    val indexing: StateFlow<Int> = indexer.pending

    fun downloadInkModel() {
        viewModelScope.launch {
            try {
                indexer.ink.download()
                indexer.start() // le modèle est là : relit les pages dont l'écriture attendait
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // l'état du modèle passe à FAILED : la bibliothèque le montre
            }
        }
    }

    val templates: StateFlow<List<PageTemplate>> = repo.templates.all
    fun saveTemplate(name: String, style: PageStyle) = repo.templates.save(PageTemplate(name, style))
    fun deleteTemplate(name: String) = repo.templates.delete(name)

    // --- opérations longues : une seule à la fois ---
    private val resolver = app.contentResolver
    private val backup = NoteBackup(app, repo)
    private val _busy = MutableStateFlow<String?>(null)
    private val _message = MutableStateFlow<String?>(null)
    /** Libellé de l'opération en cours, null sinon. */
    val busy: StateFlow<String?> = _busy.asStateFlow()
    /** Message à montrer une fois (voir [messageShown]). */
    val message: StateFlow<String?> = _message.asStateFlow()
    fun messageShown() { _message.value = null }

    private fun str(@StringRes id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)
    private fun plural(@PluralsRes id: Int, n: Int) = getApplication<Application>().resources.getQuantityString(id, n, n)

    private fun exclusive(label: String, block: suspend () -> Unit) {
        if (_busy.value != null) return
        _busy.value = label
        viewModelScope.launch { try { block() } finally { _busy.value = null } }
    }

    private fun isNoSpace(e: Throwable) =
        e is SQLiteFullException || generateSequence(e) { it.cause }.any { it.message?.contains("ENOSPC") == true }

    fun loadForExport(id: Long, onLoaded: (String, List<Page>) -> Unit) {
        viewModelScope.launch { repo.load(id)?.let { onLoaded(it.title, it.pages) } }
    }

    /** Une note par PDF ; ouvre la note quand un seul PDF est choisi. Un fichier en échec n'arrête pas les autres. */
    fun importPdfs(uris: List<Uri>, onOpen: (Long) -> Unit) {
        exclusive(str(R.string.library_busy_import, 1, uris.size)) {
            val errors = mutableListOf<String>()
            var done = 0
            var lastId = 0L
            val folder = currentFolder() // rangé là où l'on regarde
            uris.forEachIndexed { i, uri ->
                _busy.value = str(R.string.library_busy_import, i + 1, uris.size)
                val name = displayName(uri).let { if (it.endsWith(".pdf", ignoreCase = true)) it.dropLast(4) else it }.ifBlank { DEFAULT_TITLE }
                try {
                    val pages = repo.importPdf(uri)
                    lastId = repo.createNote(cleanTitle(name), folder, coverColors.first(), pages)
                    done++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += str(
                        when {
                            e is SecurityException -> R.string.library_err_protected
                            isNoSpace(e) -> R.string.library_err_space
                            else -> R.string.library_err_unreadable
                        },
                        name,
                    )
                }
            }
            if (done == 1 && uris.size == 1) onOpen(lastId)
            else if (done > 0) errors.add(0, plural(R.plurals.library_imported, done))
            if (errors.isNotEmpty()) _message.value = errors.joinToString("\n")
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')

    /** Copie une photo de fond ; [onDone] reçoit le nom du fichier. */
    fun importBackground(uri: Uri, onDone: (String) -> Unit) {
        viewModelScope.launch {
            try { onDone(repo.importImage(uri).first) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _message.value = str(R.string.library_err_image) }
        }
    }

    /** [noteId] null = tous les carnets. N'annonce un succès que si tout a été écrit et fermé sans erreur. */
    fun backup(noteId: Long?, uri: Uri) {
        exclusive(str(R.string.library_busy_backup)) {
            try {
                val ids = noteId?.let { listOf(it) } ?: repo.notes.first().map { it.note.id }
                withContext(Dispatchers.IO) {
                    (resolver.openOutputStream(uri) ?: throw IOException("Écriture impossible")).use { backup.write(ids, it) }
                }
                _message.value = plural(R.plurals.library_backup_done, ids.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, uri) } // ne pas laisser un fichier incomplet
                _message.value = str(if (isNoSpace(e)) R.string.library_backup_failed_space else R.string.library_backup_failed)
            }
        }
    }

    /** Ajoute les carnets du fichier ; ne remplace rien. */
    fun restore(uri: Uri) {
        exclusive(str(R.string.library_busy_restore)) {
            try {
                val n = withContext(Dispatchers.IO) {
                    (resolver.openInputStream(uri) ?: throw IOException("Lecture impossible")).use { backup.restore(it) }
                }
                _message.value = plural(R.plurals.library_restore_done, n)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = str(if (isNoSpace(e)) R.string.library_restore_failed_space else R.string.library_restore_failed)
            }
        }
    }

    // --- sauvegarde dans le Drive ---
    private val drive = DriveBackup.get(app)
    val driveState = drive.state

    /** [existing] : fichier déjà rempli, on ne l'écrase pas sans demander. */
    fun driveConnect(uri: Uri, existing: Boolean) {
        exclusive(str(R.string.drive_busy_connect)) {
            _message.value = null
            when (drive.connect(uri, existing)) {
                null -> _message.value = str(R.string.drive_refused)
                false -> { _busy.value = str(R.string.library_busy_backup); showDriveResult(drive.backupNow(force = true)) }
                true -> {}
            }
        }
    }

    fun driveBackupNow(replace: Boolean = false) {
        exclusive(str(R.string.library_busy_backup)) {
            if (replace) drive.acceptReplace()
            showDriveResult(drive.backupNow(force = true))
        }
    }

    // les échecs sont déjà affichés par la fenêtre, à partir de l'état
    private fun showDriveResult(r: DriveResult) {
        _message.value = when (r) {
            DriveResult.SENT -> str(R.string.drive_sent)
            DriveResult.EMPTY -> str(R.string.drive_empty)
            else -> null
        }
    }

    fun driveRestore() {
        exclusive(str(R.string.library_busy_restore)) {
            try {
                _message.value = plural(R.plurals.library_restore_done, drive.restore())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = str(if (isNoSpace(e)) R.string.library_restore_failed_space else R.string.drive_restore_failed)
            }
        }
    }

    fun driveDisconnect() {
        _message.value = null
        drive.disconnect()
    }

    fun rename(id: Long, title: String) = repo.renameNote(id, cleanTitle(title))
    fun move(id: Long, folder: String) = repo.moveNote(id, Folders.clean(folder))
    fun toggleFavorite(id: Long) {
        notes.value.firstOrNull { it.note.id == id }?.let { repo.setFavorite(id, !it.note.favorite) }
    }
    fun setSubject(id: Long, subject: String) = repo.setSubject(id, subject.trim())

    fun duplicate(id: Long) {
        val title = notes.value.firstOrNull { it.note.id == id }?.note?.title ?: return
        viewModelScope.launch { repo.duplicateNote(id, "$title (copie)") }
    }

    fun createFolder(parent: String, name: String) = repo.createFolder(Folders.join(parent, name))
    fun renameFolder(path: String, name: String) = moveFolderTo(path, Folders.join(Folders.parent(path), name))
    fun moveFolder(path: String, newParent: String) = moveFolderTo(path, Folders.join(newParent, Folders.name(path)))
    fun deleteFolder(path: String) { viewModelScope.launch { repo.deleteFolder(path) } }

    private fun moveFolderTo(from: String, to: String) {
        viewModelScope.launch {
            try { repo.moveFolder(from, to) }
            catch (e: IllegalArgumentException) { /* cible dans le dossier lui-même ou nom vide : rien à faire */ }
        }
    }
    fun setCover(id: Long, cover: Int, coverFile: String?) {
        sizes.evictAll() // updatedAt ne change pas, mais la couverture compte dans la taille
        repo.setCover(id, cover, coverFile)
    }
    fun toggleFolderFavorite(path: String) = repo.toggleFolderFavorite(path)

    fun trash(ids: Collection<Long>) = repo.trash(ids)
    fun untrash(ids: Collection<Long>) {
        repo.untrash(ids)
        indexer.start() // les pages ignorées pendant la corbeille
    }
    fun deleteForever(ids: Collection<Long>) = repo.deleteForever(ids)
    fun emptyTrash() = repo.emptyTrash()
    fun moveAll(ids: Collection<Long>, folder: String) = repo.moveNotes(ids, Folders.clean(folder))

    private fun cleanTitle(title: String): String = title.trim().ifEmpty { DEFAULT_TITLE }
}
