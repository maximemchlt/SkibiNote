package fr.plumier.notes.export

import fr.plumier.notes.model.AlignKind
import fr.plumier.notes.model.FontKind
import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupFormatTest {
    private val pts = listOf(StrokePoint(1f, 2f, 0.5f, 0.1f), StrokePoint(3.5f, 4.5f, 0.9f, 0f))
    private val page = Page(
        0, PageStyle(Paper.GRID, 0xFF112233.toInt(), 30f, 40f, 900f, 500f, "bg.pdf", 3),
        listOf(Stroke(0, ToolKind.PEN, 0xFF000000.toInt(), 3f, pts, 0), Stroke(0, ToolKind.HIGHLIGHTER, 0x80FFFF00.toInt(), 12f, pts, 0)),
        listOf(ImageItem(0, "photo", 10f, 20f, 100f, 80f, 15f)),
        listOf(TextItem(0, "Bonjour é\n\"x\"", 5f, 6f, 200f, 24f, 0xFF0000FF.toInt(), FontKind.MONO, AlignKind.CENTER, 10f, true)),
    )
    private val note = BackupNote("Maths", "Cours", 4, listOf(page, page.copy(style = PageStyle())), favorite = true, subject = "Algèbre")

    @Test fun roundTrip() {
        val back = BackupFormat.decode(BackupFormat.encode(note)) { it }!!
        assertEquals("Maths", back.title)
        assertEquals("Cours", back.folder)
        assertEquals(4, back.cover)
        assertEquals(note.pages, back.pages)
        assertTrue(back.favorite)
        assertEquals("Algèbre", back.subject)
    }

    @Test fun oldBackupWithoutFavoriteAndSubject() {
        val back = BackupFormat.decode("""{"title":"Vieux","folder":" a / b ","cover":1,"pages":[{"paper":"BLANK","color":-1,"spacing":32,"margin":0,"h":1131,"wPt":595}]}""") { it }!!
        assertFalse(back.favorite)
        assertEquals("", back.subject)
        assertEquals("a/b", back.folder)
    }

    @Test fun coverFileIsKeptAndOptional() {
        assertFalse(BackupFormat.encode(note).contains("\"coverFile\""))
        assertNull(BackupFormat.decode(BackupFormat.encode(note)) { it }!!.coverFile)
        val json = BackupFormat.encode(BackupNote("A", "", 0, listOf(page), coverFile = "couv"))
        assertEquals("new-couv", BackupFormat.decode(json) { "new-$it" }!!.coverFile)
        assertNull(BackupFormat.decode(json) { null }!!.coverFile) // fichier absent : pas de couverture cassée
    }

    @Test fun lineStyleIsKeptAndOptional() {
        assertFalse(BackupFormat.encode(note).contains("\"line\"")) // continu : rien d'écrit
        assertFalse(BackupFormat.encode(note).contains("dash"))
        val spaced = page.copy(strokes = listOf(page.strokes[0].copy(line = LineStyle.DASHED, dash = Dash(2f, 0.5f))))
        val back = BackupFormat.decode(BackupFormat.encode(BackupNote("A", "", 0, listOf(spaced)))) { it }!!
        assertEquals(Dash(2f, 0.5f), back.pages[0].strokes[0].dash)
        val axis = page.copy(strokes = listOf(page.strokes[0].copy(line = LineStyle.AXIS)))
        val json = BackupFormat.encode(BackupNote("A", "", 0, listOf(axis)))
        assertEquals(LineStyle.AXIS, BackupFormat.decode(json) { it }!!.pages[0].strokes[0].line)
        val old = BackupFormat.decode(json.replace(",\"line\":\"AXIS\"", "")) { it }!!
        assertEquals(LineStyle.SOLID, old.pages[0].strokes[0].line)
        val future = BackupFormat.decode(json.replace("\"AXIS\"", "\"FUTUR\"")) { it }!!
        assertEquals(LineStyle.SOLID, future.pages[0].strokes[0].line)
    }

    @Test fun shapeAndFillAreKeptAndOptional() {
        val plain = BackupFormat.encode(note)
        assertFalse(plain.contains("\"shape\"")) // trait ordinaire : rien d'écrit
        assertFalse(plain.contains("\"fill\""))
        val filled = page.copy(strokes = listOf(page.strokes[0].copy(shape = true, fill = 0x80FF0000.toInt())))
        val json = BackupFormat.encode(BackupNote("A", "", 0, listOf(filled)))
        assertEquals(filled.strokes, BackupFormat.decode(json) { it }!!.pages[0].strokes)
    }

    @Test fun latexIsKeptAndOptional() {
        assertFalse(BackupFormat.encode(note).contains("\"latex\"")) // texte ordinaire : rien d'écrit
        val formula = page.copy(texts = listOf(TextItem(0, "\\frac{1}{2}", 1f, 2f, 30f, 24f, -16777216, latex = true)))
        val json = BackupFormat.encode(BackupNote("A", "", 0, listOf(formula)))
        assertEquals(formula.texts, BackupFormat.decode(json) { it }!!.pages[0].texts)
        val old = BackupFormat.decode(json.replace(",\"latex\":true", "")) { it }!!
        assertFalse(old.pages[0].texts[0].latex)
    }

    @Test fun pageFieldsAreKeptAndOptional() {
        val keys = listOf("\"turn\"", "\"bookmark\"", "\"outline\"", "\"closed\"")
        val plain = BackupFormat.encode(note)
        keys.forEach { assertFalse(it, plain.contains(it)) } // valeurs par défaut : rien d'écrit
        val marked = page.copy(
            style = page.style.copy(turn = 3), bookmark = true, outline = "Chapitre \"1\"",
            texts = listOf(page.texts[0].copy(closed = true)),
        )
        val json = BackupFormat.encode(BackupNote("A", "", 0, listOf(marked)))
        keys.forEach { assertTrue(it, json.contains(it)) }
        assertEquals(listOf(marked), BackupFormat.decode(json) { it }!!.pages)
        assertEquals(3, BackupFormat.decode(json.replace("\"turn\":3", "\"turn\":9")) { it }!!.pages[0].style.turn)
        assertEquals(0, BackupFormat.decode(json.replace("\"turn\":3", "\"turn\":-2")) { it }!!.pages[0].style.turn)
    }

    @Test fun headerVersion() {
        assertEquals(BackupFormat.VERSION, BackupFormat.version(BackupFormat.header()))
    }

    @Test fun unknownEnumsAreSkipped() {
        val json = BackupFormat.encode(note).replace("\"PEN\"", "\"FUTUR\"").replace("\"MONO\"", "\"FUTUR\"")
        val back = BackupFormat.decode(json) { it }!!
        assertEquals(1, back.pages[0].strokes.size)
        assertTrue(back.pages[0].texts.isEmpty())
        assertEquals(2, back.pages.size)
    }

    @Test fun unknownPaperDropsOnlyThatPage() {
        val back = BackupFormat.decode(BackupFormat.encode(note).replaceFirst("\"GRID\"", "\"FUTUR\"")) { it }!!
        assertEquals(1, back.pages.size)
    }

    @Test fun missingFilesAreDropped() {
        val back = BackupFormat.decode(BackupFormat.encode(note)) { null }!!
        assertTrue(back.pages[0].images.isEmpty())
        assertNull(back.pages[0].style.bg)
        assertEquals(-1, back.pages[0].style.bgIndex)
    }

    @Test fun renamedFilesAreUsed() {
        val back = BackupFormat.decode(BackupFormat.encode(note)) { "new-$it" }!!
        assertEquals("new-photo", back.pages[0].images[0].file)
        assertEquals("new-bg.pdf", back.pages[0].style.bg)
    }

    @Test fun damagedNoteThrows() {
        try { BackupFormat.decode("{pas du json") { it }; throw AssertionError("attendu une exception") } catch (e: Exception) {
            assertFalse(e is AssertionError)
        }
    }

    @Test fun streamRoundTripKeepsZipOpen() {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { z ->
            z.putNextEntry(ZipEntry("a.json")); BackupFormat.write(note, z); z.closeEntry()
            z.putNextEntry(ZipEntry("b.json")); z.write("{pas du json".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("c.json")); BackupFormat.write(note, z); z.closeEntry()
        }
        val zip = ZipInputStream(ByteArrayInputStream(bytes.toByteArray()))
        zip.nextEntry
        assertEquals(note.pages, BackupFormat.decode(zip) { it }!!.pages)
        zip.nextEntry
        try { BackupFormat.decode(zip) { it }; throw AssertionError("attendu une exception") } catch (e: Exception) { assertFalse(e is AssertionError) }
        assertEquals("c.json", zip.nextEntry.name) // le carnet abîmé n'empêche pas le suivant
        assertEquals("Maths", BackupFormat.decode(zip) { it }!!.title)
    }

    @Test fun damagedPointsSkipOnlyThatStroke() {
        val json = BackupFormat.encode(note).replaceFirst("\"pts\":\"", "\"pts\":\"@@")
        assertEquals(1, BackupFormat.decode(json) { it }!!.pages[0].strokes.size)
    }

    @Test fun bigNotebook() {
        val few = pts + pts + pts
        val strokes = List(250) { Stroke(0, ToolKind.PEN, 0xFF000000.toInt(), 3f, few, 0) }
        val big = BackupNote("Gros", "", 0, List(300) { Page(0, PageStyle(), strokes) })
        val out = ByteArrayOutputStream()
        BackupFormat.write(big, out)
        val back = BackupFormat.decode(ByteArrayInputStream(out.toByteArray())) { it }!!
        assertEquals(300, back.pages.size)
        assertEquals(250, back.pages[299].strokes.size)
        assertEquals(few, back.pages[299].strokes[249].points)
    }

    @Test fun filesOf() {
        assertEquals(setOf("bg.pdf", "photo"), BackupFormat.filesOf(note.pages))
    }

    @Test fun safeNames() {
        assertTrue(BackupFormat.isSafeName("3f2a-uuid.pdf"))
        for (bad in listOf("", ".", "..", "../x", "a/b", "a\\b", "/etc/passwd", "x\u0000")) assertFalse(bad, BackupFormat.isSafeName(bad))
    }

    @Test fun fileNames() {
        assertEquals("Maths_ cours_TD 1_", safeFileName("Maths: cours/TD 1?"))
        assertEquals("Élève à l'été", safeFileName("  Élève à l'été.. "))
        assertEquals("Carnet", safeFileName(" .. "))
        assertEquals("Carnet", safeFileName(""))
        assertEquals(10, safeFileName("a".repeat(100), 10).length)
    }
}
