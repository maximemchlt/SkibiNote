package fr.plumier.notes.text

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Stroke
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Attend une Task de Google sans la dépendance kotlinx-coroutines-play-services. */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}

/** Modèle français de Digital Ink (environ 20 Mo) : téléchargé une seule fois, et seulement à la demande de l'utilisateur. */
class InkModel {
    enum class State { UNKNOWN, MISSING, DOWNLOADING, READY, FAILED }

    private val _state = MutableStateFlow(State.UNKNOWN)
    val state: StateFlow<State> = _state

    private val model by lazy { DigitalInkRecognitionModel.builder(DigitalInkRecognitionModelIdentifier.FR).build() }
    private val manager by lazy { RemoteModelManager.getInstance() }
    private var recognizer: DigitalInkRecognizer? = null

    /** Demande à ML Kit si le modèle est installé ; sans effet pendant un téléchargement. */
    suspend fun refresh() {
        if (_state.value == State.DOWNLOADING) return
        try {
            _state.value = if (manager.isModelDownloaded(model).await()) State.READY else State.MISSING
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (_state.value == State.UNKNOWN) _state.value = State.MISSING
        }
    }

    suspend fun download() {
        if (_state.value == State.DOWNLOADING || _state.value == State.READY) return
        _state.value = State.DOWNLOADING
        try {
            manager.download(model, DownloadConditions.Builder().build()).await()
            _state.value = State.READY
        } catch (e: CancellationException) {
            // ML Kit continue en arrière-plan : le prochain refresh() dira où on en est
            _state.value = State.UNKNOWN
            throw e
        } catch (e: Exception) {
            _state.value = State.FAILED
        }
    }

    class Read(val best: String, val others: List<String>)

    /** Texte d'une ligne, "" si rien (ou si le modèle n'est pas prêt). Candidats suivants dans [Read.others]. */
    suspend fun read(line: List<Stroke>): Read {
        val empty = Read("", emptyList())
        if (_state.value != State.READY) return empty
        val ink = Ink.builder()
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (s in line) {
            if (s.points.isEmpty()) continue
            val b = Ink.Stroke.builder()
            for (p in s.points) { b.addPoint(Ink.Point.create(p.x, p.y)); minY = minOf(minY, p.y); maxY = maxOf(maxY, p.y) }
            ink.addStroke(b.build())
        }
        if (ink.isEmpty) return empty
        // zone d'écriture : toute la largeur de la page, et une hauteur de quelques lignes
        val area = WritingArea(PAGE_W, maxOf((maxY - minY) * 1.5f, 40f))
        val context = RecognitionContext.builder().setPreContext("").setWritingArea(area).build()
        return try {
            val result = withTimeoutOrNull(TIMEOUT_MS) { client().recognize(ink.build(), context).await() } ?: return empty
            val texts = result.candidates.map { it.text }.filter { it.isNotBlank() }
            if (texts.isEmpty()) empty else Read(texts[0], texts.drop(1).filter { it != texts[0] }.distinct())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            empty
        }
    }

    @Synchronized
    private fun client(): DigitalInkRecognizer = recognizer
        ?: DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(model).setMaxResultCount(5).build()).also { recognizer = it }

    private companion object {
        const val TIMEOUT_MS = 20_000L
    }
}
