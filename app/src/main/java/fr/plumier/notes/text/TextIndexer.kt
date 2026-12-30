package fr.plumier.notes.text

import android.content.Context
import fr.plumier.notes.data.NotesRepository
import fr.plumier.notes.data.PageRef
import fr.plumier.notes.data.PageTextEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Lit les pages une par une en arrière-plan pour la recherche. Aucune exception n'en sort : une page qui échoue
 * est enregistrée vide, pour ne pas être relue en boucle.
 */
class TextIndexer private constructor(context: Context) {
    private val repo = NotesRepository.get(context)
    val ink = InkModel()
    val reader = PageReader(context, repo.imagesDir, ink)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _pending = MutableStateFlow(0)
    /** Pages restant à lire. */
    val pending: StateFlow<Int> = _pending
    private val paused = MutableStateFlow(false)

    private val lock = Any()
    private var job: Job? = null
    private var again = false

    init {
        // le modèle vient d'être téléchargé : les pages à écriture non lue deviennent à relire
        scope.launch {
            var before = ink.state.value
            ink.state.collect { now ->
                if (before == InkModel.State.DOWNLOADING && now == InkModel.State.READY) start()
                before = now
            }
        }
    }

    /** Lance la lecture, ou la relance si elle tourne déjà ; des appels rapprochés ne font qu'une relance. */
    fun start() {
        synchronized(lock) {
            if (job?.isActive == true) { again = true; return }
            job = scope.launch { loop() }
        }
    }

    /** Vrai tant que l'éditeur est ouvert : la lecture s'arrête après la page en cours et reprend à la sortie. */
    fun setPaused(p: Boolean) {
        paused.value = p
    }

    private suspend fun loop() {
        delay(DEBOUNCE_MS)
        while (true) {
            synchronized(lock) { again = false }
            try {
                pass()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // base inaccessible : on s'arrête, le prochain start() réessaiera
            } finally {
                _pending.value = 0
            }
            synchronized(lock) { if (!again) { job = null; return } }
        }
    }

    private suspend fun pass() {
        paused.first { !it }
        ink.refresh()
        val stale = repo.stalePages(ink.state.value == InkModel.State.READY)
        _pending.value = stale.size
        for ((i, ref) in stale.withIndex()) {
            if (paused.value) {
                // le contenu a pu changer pendant l'écriture : on repart d'une liste neuve
                paused.first { !it }
                synchronized(lock) { again = true }
                return
            }
            index(ref)
            _pending.value = stale.size - i - 1
            delay(BREATH_MS) // des milliers de pages au premier passage : ne pas saturer un cœur
        }
    }

    private suspend fun index(ref: PageRef) {
        try {
            val page = repo.pageContent(ref.pageId) ?: return
            val t = try {
                reader.read(page)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PageText("", "", "", "", true)
            }
            val folded = TextSearch.fold(listOf(t.typed, t.ink, t.inkOthers, t.doc).joinToString("\n"))
            repo.saveText(PageTextEntity(ref.pageId, ref.rev, t.typed, t.ink, t.doc, folded, t.inkDone))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // cette page sera retentée au prochain passage
        }
    }

    companion object {
        private const val DEBOUNCE_MS = 1000L
        private const val BREATH_MS = 50L
        @Volatile private var instance: TextIndexer? = null
        fun get(context: Context): TextIndexer = instance ?: synchronized(this) {
            instance ?: TextIndexer(context.applicationContext).also { instance = it }
        }
    }
}
