package fr.plumier.notes.export

import fr.plumier.notes.model.Page
import fr.plumier.notes.model.Plot
import fr.plumier.notes.model.PlotCurve
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PlotBackupTest {
    private val plot = Plot(listOf(PlotCurve("x²", -1)), -1.0, 1.0, -2.0, 2.0, grid = false)
    private fun note(p: Plot?) =
        BackupNote("t", "", 0, listOf(Page(0, strokes = listOf(Stroke(0, ToolKind.PEN, -1, 2f, listOf(StrokePoint(1f, 2f, 1f, 0f)), plot = p)))))

    private fun read(json: String) = BackupFormat.decode(json) { it }!!.pages[0].strokes[0].plot

    @Test fun `les courbes font l'aller-retour, champ absent sans courbes`() {
        assertEquals(plot, read(BackupFormat.encode(note(plot))))
        val bare = BackupFormat.encode(note(null))
        assertFalse("\"plot\"" in bare)
        assertNull(read(bare))
    }

    @Test fun `des courbes illisibles gardent le trait`() {
        assertNull(read(BackupFormat.encode(note(plot)).replace("\"xMin\":-1.0", "\"xMin\":\"abc\"")))
    }
}
