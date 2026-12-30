package fr.plumier.notes.editor

import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.ItemKind
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.ui.InsertAt
import org.junit.Assert.assertEquals
import org.junit.Test

class PageOpsTest {
    @Test fun `l'index d'insertion suit Avant, Après et Dernière page`() {
        assertEquals(2, insertionIndex(InsertAt.BEFORE, 2, 5))
        assertEquals(3, insertionIndex(InsertAt.AFTER, 2, 5))
        assertEquals(5, insertionIndex(InsertAt.LAST, 2, 5))
        assertEquals(0, insertionIndex(InsertAt.AFTER, -1, 0))
    }

    @Test fun `la suppression par sorte ne prend que les éléments demandés`() {
        val page = Page(
            1,
            strokes = listOf(
                Stroke(1, ToolKind.PEN, 0, 1f, emptyList()), Stroke(2, ToolKind.HIGHLIGHTER, 0, 1f, emptyList()),
                Stroke(6, ToolKind.PEN, 0, 1f, emptyList(), shape = true),
            ),
            images = listOf(ImageItem(3, "a", 0f, 0f, 1f, 1f)),
            texts = listOf(TextItem(4, "t", 0f, 0f, 1f, 10f, 0), TextItem(5, "c", 0f, 0f, 1f, 10f, 0, comment = true)),
        )
        assertEquals(setOf(1L, 5L), page.itemsOf(setOf(ItemKind.INK, ItemKind.COMMENT)).ids)
        assertEquals(setOf(2L, 3L, 4L), page.itemsOf(setOf(ItemKind.HIGHLIGHTER, ItemKind.IMAGE, ItemKind.TEXT)).ids)
        assertEquals(setOf(6L), page.itemsOf(setOf(ItemKind.SHAPE)).ids)
        assertEquals(setOf(1L, 2L, 3L, 4L, 5L, 6L), page.itemsOf(ItemKind.entries.toSet()).ids)
    }

    @Test fun `les modèles récents sont sans doublon, sans PDF et limités`() {
        var list = emptyList<PageStyle>()
        repeat(8) { list = recentStyles(list, PageStyle(spacing = 20f + it)) }
        assertEquals(RECENT_SHOWN + 1, list.size)
        assertEquals(27f, list.first().spacing, 0f)
        assertEquals(list, recentStyles(list, PageStyle(bg = "a.pdf", bgIndex = 0)))
        val again = recentStyles(list, list[2])
        assertEquals(list[2], again.first())
        assertEquals(list.toSet(), again.toSet())
    }

    @Test fun `des modèles récents abîmés sont ignorés`() {
        val list = listOf(PageStyle(Paper.GRID))
        assertEquals(list, decodeStyles(encodeStyles(list)))
        assertEquals(emptyList<PageStyle>(), decodeStyles(null))
        assertEquals(emptyList<PageStyle>(), decodeStyles("{abîmé"))
    }

    @Test fun `la rotation reste seulement si le papier et le fond ne changent pas`() {
        val old = PageStyle(Paper.GRID, turn = 1)
        assertEquals(1, PageStyle(Paper.GRID, color = 0).replacing(old).turn)
        assertEquals(0, PageStyle(Paper.DOTS, turn = 1).replacing(old).turn)
    }
}
