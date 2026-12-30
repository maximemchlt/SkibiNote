package fr.plumier.notes.export

import android.content.Context
import fr.plumier.notes.data.NotesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sauvegarde en un seul zip : "carnets.json" (en-tête avec version), un "carnets/NNN.json" par carnet,
 * "files/<nom>" pour chaque photo, fond ou PDF. Les fichiers précèdent le carnet qui les utilise.
 */
class NoteBackup(context: Context, private val repo: NotesRepository) {
    private val dir = repo.imagesDir

    /** Écrit les carnets un par un (jamais tous en mémoire) puis ferme [out]. */
    suspend fun write(noteIds: List<Long>, out: OutputStream) = withContext(Dispatchers.IO) {
        repo.awaitWrites() // le flux de lecture ne fait pas la queue derrière les écritures
        val infos = repo.notes.first().associateBy { it.note.id }
        val written = HashSet<String>()
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(HEADER))
            zip.write(BackupFormat.header().toByteArray())
            zip.closeEntry()
            var n = 0
            for (id in noteIds) {
                currentCoroutineContext().ensureActive()
                val info = infos[id]?.note ?: continue
                val content = repo.load(id) ?: continue
                for (name in BackupFormat.filesOf(content.pages) + listOfNotNull(info.coverFile)) {
                    val f = File(dir, name)
                    if (!BackupFormat.isSafeName(name) || !f.isFile || !written.add(name)) continue
                    zip.putNextEntry(ZipEntry(FILES + name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
                zip.putNextEntry(ZipEntry("$NOTES${(++n).toString().padStart(3, '0')}.json"))
                BackupFormat.write(BackupNote(content.title, info.folder, info.cover, content.pages, info.favorite, info.subject, info.coverFile), zip)
                zip.closeEntry()
            }
        }
    }

    /** Ajoute les carnets de la sauvegarde sans rien écraser ; renvoie leur nombre. Lève une IOException (message en français) si rien n'est restauré. */
    suspend fun restore(input: InputStream): Int = withContext(Dispatchers.IO) {
        val zip = ZipInputStream(input.buffered())
        // ancien nom du fichier -> nom dans l'appli (nouveau si le nom existait avec un autre contenu)
        val names = HashMap<String, String>()
        var added = 0
        try {
            if (zip.nextEntry?.name != HEADER) throw IOException(NOT_BACKUP)
            val version = try { BackupFormat.version(zip.readBytes().decodeToString()) } catch (e: Exception) { throw IOException(NOT_BACKUP) }
            if (version > BackupFormat.VERSION) throw IOException("Cette sauvegarde a été créée par une version plus récente de SkibiNote. Mettez l'appli à jour.")
            while (true) {
                currentCoroutineContext().ensureActive()
                val e = zip.nextEntry ?: break
                val n = e.name
                if (e.isDirectory) continue
                if (n.startsWith(FILES)) importFile(zip, n.removePrefix(FILES), names)
                else if (n.startsWith(NOTES) && n.endsWith(".json") && restoreNote(zip, names)) added++
            }
        } catch (e: ZipException) {
            throw IOException("Le fichier de sauvegarde est abîmé.", e)
        }
        if (added == 0) throw IOException("Aucun carnet n'a pu être restauré : le fichier est vide ou abîmé.")
        added
    }

    /** Un nom dangereux (chemin, "..") est refusé : le fichier est ignoré et les éléments qui l'utilisent aussi. */
    private fun importFile(zip: InputStream, name: String, names: MutableMap<String, String>) {
        if (!BackupFormat.isSafeName(name)) return
        val tmp = File(dir, ".restore-${UUID.randomUUID()}")
        try {
            val md = MessageDigest.getInstance("SHA-256")
            DigestOutputStream(tmp.outputStream(), md).use { zip.copyTo(it) }
            val sum = md.digest()
            val target = File(dir, name)
            val saved = when {
                !target.exists() -> name
                target.length() == tmp.length() && sha256(target).contentEquals(sum) -> name
                else -> UUID.randomUUID().toString() + name.substringAfterLast('.', "").takeIf { it.matches(Regex("[A-Za-z0-9]{1,5}")) }?.let { ".$it" }.orEmpty()
            }
            if (!File(dir, saved).exists() && !tmp.renameTo(File(dir, saved))) throw IOException("Impossible d'écrire $saved")
            names[name] = saved
        } finally {
            tmp.delete()
        }
    }

    private fun sha256(f: File): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest()
    }

    /** false si ce carnet est abîmé ou vide : on passe au suivant. */
    private suspend fun restoreNote(entry: InputStream, names: Map<String, String>): Boolean {
        // le reste de l'entrée est sauté par nextEntry : un carnet abîmé n'empêche pas le suivant
        val note = try { BackupFormat.decode(entry, names::get) } catch (e: ZipException) { throw e } catch (e: Exception) { null } ?: return false
        return try {
            repo.createNote(note.title, note.folder, note.cover, note.pages, note.favorite, note.subject, note.coverFile)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
        const val HEADER = "carnets.json"
        const val NOTES = "carnets/"
        const val FILES = "files/"
        const val NOT_BACKUP = "Ce fichier n'est pas une sauvegarde SkibiNote."
    }
}
