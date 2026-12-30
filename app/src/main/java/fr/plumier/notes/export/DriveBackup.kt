package fr.plumier.notes.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.plumier.notes.data.NoteSummary
import fr.plumier.notes.data.NotesRepository
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class DriveResult { SENT, UNCHANGED, EMPTY, NEEDS_CHOICE, NOT_CONNECTED, RECONNECT, SPACE, FAILED }

/** [needsChoice] : le fichier choisi existait déjà, rien ne le remplace avant que l'utilisateur ait tranché. */
data class DriveState(
    val uri: String? = null, val name: String = "", val place: String = "",
    val lastSuccess: Long = 0, val error: DriveResult? = null, val needsChoice: Boolean = false,
)

/**
 * Change dès qu'un carnet est ajouté, supprimé ou modifié. updatedAt ne bouge pas au renommage, au déplacement,
 * au changement de couverture, favori ou matière : ces champs comptent donc eux-mêmes.
 */
internal fun driveFingerprint(notes: List<NoteSummary>): String {
    val text = notes.sortedBy { it.note.id }.joinToString("\u0001") { s ->
        with(s.note) { listOf(id, title, folder, cover, coverFile, favorite, subject, updatedAt, s.pageCount).joinToString("\u0000") }
    }
    return MessageDigest.getInstance("SHA-256").digest("${BackupFormat.VERSION}\u0001$text".toByteArray())
        .joinToString("") { "%02x".format(it) }
}

/** null : il faut envoyer ; sinon la raison de ne pas le faire. [force] ne passe jamais outre le choix en attente ni le vide. */
internal fun driveSkip(noteCount: Int, fingerprint: String, sent: String?, needsChoice: Boolean, force: Boolean): DriveResult? = when {
    needsChoice -> DriveResult.NEEDS_CHOICE
    noteCount == 0 -> DriveResult.EMPTY
    !force && fingerprint == sent -> DriveResult.UNCHANGED
    else -> null
}

/** Sauvegarde vers un document choisi par le sélecteur d'Android (Google Drive, OneDrive, Nextcloud…). */
class DriveBackup private constructor(private val context: Context) {
    // fichier à part, exclu de la sauvegarde Android : une autorisation d'URI ne survit pas à une réinstallation
    private val prefs = context.getSharedPreferences("drive", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val repo by lazy { NotesRepository.get(context) }
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<DriveState> = _state

    private fun read() = DriveState(
        prefs.getString("uri", null), prefs.getString("name", "").orEmpty(), prefs.getString("place", "").orEmpty(),
        prefs.getLong("date", 0),
        prefs.getString("error", null)?.let { n -> DriveResult.entries.firstOrNull { it.name == n } },
        prefs.getBoolean("choice", false),
    )

    private fun save(s: DriveState) {
        prefs.edit().putString("uri", s.uri).putString("name", s.name).putString("place", s.place)
            .putLong("date", s.lastSuccess).putString("error", s.error?.name).putBoolean("choice", s.needsChoice).apply()
        _state.value = s
    }

    /**
     * Garde l'accès à [uri]. Renvoie null si le fournisseur refuse un accès durable (rien n'est changé), sinon
     * true s'il faut demander avant d'écraser : fichier choisi comme [existing], ou qui n'est pas vide.
     */
    suspend fun connect(uri: Uri, existing: Boolean): Boolean? = withContext(Dispatchers.IO) {
        try {
            resolver.takePersistableUriPermission(uri, FLAGS)
        } catch (e: SecurityException) {
            return@withContext null
        }
        val needsChoice = existing || !isEmpty(uri)
        mutex.withLock {
            val old = _state.value.uri
            if (old != null && old != uri.toString()) release(Uri.parse(old))
            val name = query(uri, OpenableColumns.DISPLAY_NAME) { it.getString(0) } ?: "SkibiNote.zip"
            val place = runCatching {
                val pm = context.packageManager
                pm.resolveContentProvider(uri.authority.orEmpty(), 0)?.loadLabel(pm)?.toString()
            }.getOrNull().orEmpty()
            prefs.edit().remove("sent").apply()
            save(DriveState(uri.toString(), name, place, needsChoice = needsChoice))
        }
        needsChoice
    }

    /** Libère l'accès ; le fichier reste dans le Drive. */
    fun disconnect() {
        _state.value.uri?.let { release(Uri.parse(it)) }
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        prefs.edit().remove("sent").apply()
        save(DriveState())
    }

    private fun release(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, FLAGS) }
    }

    /** L'utilisateur a choisi de remplacer le fichier existant par les carnets de cette tablette. */
    fun acceptReplace() = save(_state.value.copy(needsChoice = false))

    /** En cas de doute (lecture impossible), le fichier compte comme non vide. */
    private fun isEmpty(uri: Uri): Boolean =
        runCatching { resolver.openInputStream(uri)!!.use { it.read() == -1 } }.getOrDefault(false)

    private fun <T> query(uri: Uri, column: String, get: (android.database.Cursor) -> T): T? = runCatching {
        resolver.query(uri, arrayOf(column), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) get(c) else null }
    }.getOrNull()

    suspend fun backupNow(force: Boolean): DriveResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = _state.value
            val address = s.uri ?: return@withLock DriveResult.NOT_CONNECTED
            val uri = Uri.parse(address)
            val dir = File(context.cacheDir, "drive")
            try {
                repo.awaitWrites()
                val notes = repo.notes.first()
                val fingerprint = driveFingerprint(notes)
                driveSkip(notes.size, fingerprint, prefs.getString("sent", null), s.needsChoice, force)?.let { return@withLock it }
                if (resolver.persistedUriPermissions.none { it.uri == uri && it.isWritePermission }) return@withLock fail(address, DriveResult.RECONNECT)
                // la sauvegarde est complète avant qu'on touche au fichier distant
                dir.deleteRecursively()
                dir.mkdirs()
                val file = File(dir, "SkibiNote.zip")
                NoteBackup(context, repo).write(notes.map { it.note.id }, file.outputStream())
                // une fois le fichier distant ouvert, un nouveau déclenchement ne doit pas interrompre la copie
                withContext(NonCancellable) { upload(address, file, fingerprint) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(address, if (isNoSpace(e)) DriveResult.SPACE else DriveResult.FAILED)
            } catch (e: OutOfMemoryError) {
                fail(address, DriveResult.FAILED)
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    private fun upload(address: String, file: File, fingerprint: String): DriveResult {
        val uri = Uri.parse(address)
        return try {
            prefs.edit().remove("sent").apply() // si la copie échoue, le fichier distant est à refaire
            val before = query(uri, OpenableColumns.SIZE) { it.getLong(0) }
            overwrite(uri, file)
            val size = query(uri, OpenableColumns.SIZE) { it.getLong(0) }
            // absente, nulle ou encore celle d'avant : le fournisseur n'a pas fini sa mise à jour, ce n'est pas un échec
            if (size != null && size > 0 && size != before && size != file.length()) throw IOException("Taille différente après copie")
            if (_state.value.uri == address) {
                prefs.edit().putString("sent", fingerprint).apply()
                save(_state.value.copy(lastSuccess = System.currentTimeMillis(), error = null))
            }
            DriveResult.SENT
        } catch (e: SecurityException) {
            fail(address, DriveResult.RECONNECT)
        } catch (e: FileNotFoundException) {
            // le fichier répond encore : panne passagère, on réessaiera ; sinon il a été supprimé
            val there = query(uri, OpenableColumns.DISPLAY_NAME) { it.getString(0) } != null
            fail(address, if (isNoSpace(e)) DriveResult.SPACE else if (there) DriveResult.FAILED else DriveResult.RECONNECT)
        }
    }

    private fun overwrite(uri: Uri, file: File) {
        var failure: Exception? = null
        for (mode in listOf("wt", "rwt", "w")) {
            val out = try {
                resolver.openOutputStream(uri, mode)
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                failure = e
                null
            } ?: continue
            out.use {
                file.inputStream().use { i -> i.copyTo(out) }
                // « w » ne vide pas toujours le fichier : on coupe la fin de l'ancien quand c'est possible
                if (mode == "w" && out is FileOutputStream) runCatching { out.channel.truncate(file.length()) }
            }
            return
        }
        throw failure ?: IOException("Écriture impossible")
    }

    private fun fail(address: String, result: DriveResult): DriveResult {
        if (_state.value.uri == address) save(_state.value.copy(error = result))
        return result
    }

    private fun isNoSpace(e: Throwable) = generateSequence(e) { it.cause }.any { it.message?.contains("ENOSPC") == true }

    /** Ajoute les carnets du fichier distant. Le verrou empêche un envoi de le réécrire pendant la lecture. */
    suspend fun restore(): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val address = _state.value.uri ?: throw IOException("Aucun fichier")
            val input = resolver.openInputStream(Uri.parse(address)) ?: throw IOException("Lecture impossible")
            val n = input.use { NoteBackup(context, repo).restore(it) }
            if (_state.value.uri == address) save(_state.value.copy(needsChoice = false))
            n
        }
    }

    /** À l'arrière-plan : programme un envoi s'il y a du nouveau. Le délai regroupe les allers-retours. */
    fun scheduleIfChanged() {
        val s = _state.value
        if (s.uri == null || s.needsChoice || s.error == DriveResult.RECONNECT) return
        scope.launch {
            try {
                repo.awaitWrites()
                val notes = repo.notes.first()
                if (driveSkip(notes.size, driveFingerprint(notes), prefs.getString("sent", null), false, false) != null) return@launch
                WorkManager.getInstance(context).enqueueUniqueWork(
                    WORK, ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<DriveWorker>()
                        .setInitialDelay(20, TimeUnit.SECONDS)
                        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                        .build(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // base illisible : on réessaiera au prochain passage en arrière-plan
            }
        }
    }

    companion object {
        private const val WORK = "drive"
        private const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        @Volatile private var instance: DriveBackup? = null
        fun get(context: Context): DriveBackup = instance ?: synchronized(this) {
            instance ?: DriveBackup(context.applicationContext).also { instance = it }
        }
    }
}

class DriveWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (DriveBackup.get(applicationContext).backupNow(force = false)) {
        // au-delà de quelques essais, le prochain passage en arrière-plan reprogrammera
        DriveResult.FAILED, DriveResult.SPACE -> if (runAttemptCount < 6) Result.retry() else Result.failure()
        else -> Result.success()
    }
}
