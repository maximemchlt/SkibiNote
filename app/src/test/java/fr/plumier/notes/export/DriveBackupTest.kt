package fr.plumier.notes.export

import fr.plumier.notes.data.NoteEntity
import fr.plumier.notes.data.NoteSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DriveBackupTest {
    private val note = NoteEntity(id = 1, title = "Maths", cover = 0, createdAt = 1, updatedAt = 2)
    private fun print(n: NoteEntity, pages: Int = 1) = driveFingerprint(listOf(NoteSummary(n, pages)))

    @Test fun `l'empreinte voit chaque changement, même sans nouvelle date`() {
        val before = print(note)
        listOf(
            note.copy(title = "Physique"), note.copy(folder = "Cours"), note.copy(cover = 1),
            note.copy(favorite = true), note.copy(subject = "Algèbre"), note.copy(updatedAt = 3), note.copy(coverFile = "photo"),
        ).forEach { assertNotEquals(before, print(it)) }
        assertNotEquals(before, print(note, pages = 2))
        assertNotEquals(before, driveFingerprint(emptyList()))
    }

    @Test fun `l'ordre de la liste ne compte pas`() {
        val a = NoteSummary(note, 1)
        val b = NoteSummary(note.copy(id = 2), 1)
        assertEquals(driveFingerprint(listOf(a, b)), driveFingerprint(listOf(b, a)))
    }

    @Test fun `envoie seulement si le contenu a changé ou sur demande`() {
        assertNull(driveSkip(1, "b", "a", needsChoice = false, force = false))
        assertNull(driveSkip(1, "a", null, needsChoice = false, force = false))
        assertEquals(DriveResult.UNCHANGED, driveSkip(1, "a", "a", needsChoice = false, force = false))
        assertNull(driveSkip(1, "a", "a", needsChoice = false, force = true))
    }

    @Test fun `ne remplace jamais par une bibliothèque vide ni avant le choix`() {
        assertEquals(DriveResult.EMPTY, driveSkip(0, "b", "a", needsChoice = false, force = true))
        assertEquals(DriveResult.NEEDS_CHOICE, driveSkip(3, "b", "a", needsChoice = true, force = true))
    }
}
