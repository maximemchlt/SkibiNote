package fr.plumier.notes.library

import fr.plumier.notes.data.NoteEntity
import fr.plumier.notes.data.NoteSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class FilterNotesTest {
    private fun note(id: Long, title: String, folder: String = "", updated: Long = id, favorite: Boolean = false, subject: String = "") = NoteSummary(
        NoteEntity(id = id, title = title, folder = folder, cover = 0, createdAt = 0, updatedAt = updated, favorite = favorite, subject = subject),
        pageCount = 1,
    )

    private val notes = listOf(
        note(1, "École", "Cours", updated = 10),
        note(2, "ecole maths", "", updated = 30),
        note(3, "Brouillon", "Cours", updated = 20),
        note(4, "Ébauche", "Perso", updated = 5),
        note(5, "Équations", "Cours/Maths", updated = 1, favorite = true, subject = "Physique"),
    )

    private fun ids(list: List<NoteSummary>) = list.map { it.note.id }

    @Test
    fun queryIgnoresCaseAndAccents() {
        assertEquals(listOf(2L, 1L), ids(filterNotes(notes, "ECOLE", Place.All, SortOrder.RECENT)))
        assertEquals(listOf(4L), ids(filterNotes(notes, "ebauche", Place.All, SortOrder.RECENT)))
        assertEquals(listOf(4L), ids(filterNotes(notes, "  Ébau ", Place.All, SortOrder.RECENT)))
    }

    @Test
    fun blankQueryInAllShowsOnlyTheRoot() {
        assertEquals(listOf(2L), ids(filterNotes(notes, "  ", Place.All, SortOrder.RECENT)))
    }

    @Test
    fun trashSortsByTrashDateAndFilesIsEmpty() {
        val trash = listOf(notes[0], notes[1]).mapIndexed { i, n -> n.copy(note = n.note.copy(trashedAt = 100L - i)) }
        assertEquals(listOf(1L, 2L), ids(filterNotes(trash, "", Place.Trash, SortOrder.RECENT)))
        assertEquals(listOf(1L), ids(filterNotes(trash, "cours", Place.Trash, SortOrder.RECENT)))
        assertEquals(emptyList<Long>(), ids(filterNotes(notes, "", Place.Files, SortOrder.RECENT)))
    }

    @Test
    fun kindSeparatesPdfAndNotebooks() {
        val mixed = listOf(notes[0], notes[1].copy(isPdf = true))
        assertEquals(listOf(2L), ids(filterNotes(mixed, "", Place.Recents, SortOrder.RECENT, Kind.PDF)))
        assertEquals(listOf(1L), ids(filterNotes(mixed, "", Place.Recents, SortOrder.RECENT, Kind.NOTES)))
    }

    @Test
    fun folderCountsDirectItemsAndDatesFromEverythingInside() {
        val dirs = listOf("Cours", "Cours/Maths", "Vide")
        val cours = folderInfo("Cours", dirs, notes, favorite = true)
        assertEquals(3, cours.count) // 2 carnets directs + 1 sous-dossier
        assertEquals(20L, cours.updatedAt)
        assertEquals(0L, folderInfo("Vide", dirs, notes, favorite = false).updatedAt)
    }

    @Test
    fun folderFilterKeepsOnlyThatFolder() {
        assertEquals(listOf(3L, 1L), ids(filterNotes(notes, "", Place.Folder("Cours"), SortOrder.RECENT)))
        assertEquals(listOf(4L), ids(filterNotes(notes, "bau", Place.Folder("Perso"), SortOrder.RECENT)))
        assertEquals(emptyList<Long>(), ids(filterNotes(notes, "bau", Place.Folder("Cours"), SortOrder.RECENT)))
    }

    @Test
    fun folderShowsOnlyDirectNotesWithoutQuery() {
        assertEquals(listOf(3L, 1L), ids(filterNotes(notes, "", Place.Folder("Cours"), SortOrder.RECENT)))
        assertEquals(listOf(5L), ids(filterNotes(notes, "", Place.Folder("Cours/Maths"), SortOrder.RECENT)))
    }

    @Test
    fun queryInFolderIncludesSubfolders() {
        assertEquals(listOf(5L), ids(filterNotes(notes, "equation", Place.Folder("Cours"), SortOrder.RECENT)))
    }

    @Test
    fun favoritesAndSubjects() {
        assertEquals(listOf(5L), ids(filterNotes(notes, "", Place.Favorites, SortOrder.RECENT)))
        assertEquals(listOf(5L), ids(filterNotes(notes, "", Place.Subject("Physique"), SortOrder.RECENT)))
        assertEquals(emptyList<Long>(), ids(filterNotes(notes, "ecole", Place.Favorites, SortOrder.RECENT)))
    }

    @Test
    fun queryFindsFolderAndSubject() {
        assertEquals(listOf(5L), ids(filterNotes(notes, "physique", Place.All, SortOrder.RECENT)))
        assertEquals(listOf(4L), ids(filterNotes(notes, "perso", Place.All, SortOrder.RECENT)))
    }

    @Test
    fun recentSortIsMostRecentFirst() {
        assertEquals(listOf(2L, 3L, 1L, 4L, 5L), ids(filterNotes(notes, "", Place.Recents, SortOrder.RECENT)))
    }

    @Test
    fun titleSortIsFrenchAndCaseInsensitive() {
        // « Ébauche » se range avec les E sans accent ; « École » avant « ecole maths » (préfixe), « Équations » après
        assertEquals(listOf(3L, 4L, 1L, 2L, 5L), ids(filterNotes(notes, "", Place.Recents, SortOrder.TITLE)))
    }
}
