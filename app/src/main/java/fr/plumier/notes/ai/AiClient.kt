package fr.plumier.notes.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

/** Appels à Gemini par HTTPS. Ni la clé ni le contenu des pages ne sont jamais écrits dans un journal. */
class AiClient(context: Context) {
    private val app = context.applicationContext

    /** Réponse au fil de l'eau ([onText] sur le fil principal) ; annuler la coroutine ferme la connexion. Le dernier tour est la question. */
    suspend fun chat(pages: List<AiPage>, turns: List<Turn>, low: Boolean = false, onText: (String) -> Unit): String {
        require(turns.isNotEmpty() && turns.last().user) { "Le dernier tour doit être la question" }
        return run(Gemini.body(pages, turns.dropLast(1), turns.last().text, null, low, CHAT_TOKENS), onText)
    }

    /** Réponse structurée : renvoie le JSON conforme à [schema]. */
    suspend fun json(pages: List<AiPage>, prompt: String, schema: String, low: Boolean = false): String =
        run(Gemini.body(pages, emptyList(), prompt, schema, low, JSON_TOKENS), null)

    /** Code LaTeX brut de l'équation manuscrite sur [jpeg] ; voir [LatexAnswer.clean]. */
    suspend fun latex(jpeg: ByteArray): String {
        val image = listOf(AiPage(0, "sélection", 1, "", jpeg))
        return run(Gemini.body(image, emptyList(), LatexAnswer.PROMPT, null, true, CHAT_TOKENS, LatexAnswer.SYSTEM), null)
    }

    /** Petite demande qui vérifie [key], avant de l'enregistrer. */
    suspend fun check(key: String) {
        try {
            run(Gemini.body(emptyList(), emptyList(), "Réponds seulement : OK", null, true, 2048), null, key)
        } catch (e: AiException) {
            if (e.kind != AiError.CUT) throw e // coupée : la clé a bien servi
        }
    }

    private suspend fun run(body: String, onText: ((String) -> Unit)?, candidate: String? = null): String = withContext(Dispatchers.IO) {
        val key = candidate ?: AiKey.load(app) ?: throw AiException(AiError.NO_KEY)
        val bytes = body.toByteArray(Charsets.UTF_8)
        if (bytes.size > Gemini.MAX_BODY) throw AiException(AiError.TOO_LARGE)
        var payload = bytes
        var attempt = 0
        var fallback = false
        var answer: String? = null
        while (answer == null) {
            try {
                answer = once(key, payload, onText)
            } catch (e: AiException) {
                if (e.partial || fallback) throw e // le modèle de secours n'a droit qu'à un essai
                val wait = if (e.transient) Gemini.retryWait(attempt++) else null
                if (wait != null) {
                    delay(wait + Random.nextLong(500)) // annulable tout de suite
                } else if (Gemini.useFallback(e.kind)) {
                    fallback = true
                    payload = Gemini.fallbackBody(body).toByteArray(Charsets.UTF_8)
                } else {
                    throw e
                }
            }
        }
        answer
    }

    private suspend fun once(key: String, bytes: ByteArray, onText: ((String) -> Unit)?): String {
        val conn = URL(Gemini.URL).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15_000
        conn.readTimeout = 300_000 // une longue réflexion n'envoie rien pendant plusieurs minutes
        conn.doOutput = true
        conn.setFixedLengthStreamingMode(bytes.size)
        conn.setRequestProperty("x-goog-api-key", key) // jamais dans l'URL
        conn.setRequestProperty("Content-Type", "application/json")
        return coroutineScope {
            // une lecture bloquante ne se laisse pas annuler : on coupe la connexion, elle lève alors une IOException
            val watcher = launch { try { awaitCancellation() } finally { conn.disconnect() } }
            try {
                conn.outputStream.use { it.write(bytes) }
                val http = conn.responseCode
                if (http >= 400) {
                    val err = conn.errorStream?.use { s -> s.readBytes().decodeToString().take(ERROR_MAX) } // readNBytes n'existe qu'à partir d'Android 13
                    throw Gemini.failure(http, err)
                }
                read(conn, onText)
            } catch (e: IOException) {
                ensureActive()
                throw AiException(AiError.OFFLINE)
            } finally {
                watcher.cancel()
            }
        }
    }

    private suspend fun read(conn: HttpURLConnection, onText: ((String) -> Unit)?): String {
        val out = StringBuilder()
        var done = false
        conn.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
            while (!done) {
                val line = r.readLine() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if (data == "[DONE]") break
                when (val e = Gemini.event(data)) {
                    is Gemini.Event.Text -> {
                        out.append(e.text)
                        if (onText != null) withContext(Dispatchers.Main) { onText(e.text) }
                    }
                    is Gemini.Event.Done -> {
                        Gemini.finish(e.status)?.let { throw AiException(it, Gemini.detail(0, e.status)) }
                        done = true
                    }
                    is Gemini.Event.Fail -> throw Gemini.failure(0, e.code, e.message, partial = out.isNotEmpty())
                    null -> {}
                }
            }
        }
        if (!done) throw AiException(AiError.OFFLINE) // flux coupé avant la fin
        if (out.isBlank()) throw AiException(AiError.REFUSED) // terminé sans rien dire
        return out.toString()
    }

    private companion object {
        const val CHAT_TOKENS = 16_000
        const val JSON_TOKENS = 32_000
        const val ERROR_MAX = 65_536
    }
}
