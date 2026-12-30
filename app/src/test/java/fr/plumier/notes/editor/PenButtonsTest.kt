package fr.plumier.notes.editor

import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Test

class PenButtonsTest {
    @Test
    fun unAppuiRecuDeuxFoisNAgitQuUneFois() {
        val got = mutableListOf<PenButton>()
        PenButtons.handler = { got += it }
        PenButtons.press(PenButton.LOWER, 1000)
        PenButtons.press(PenButton.LOWER, 1150)
        PenButtons.press(PenButton.UPPER, 1150)
        PenButtons.press(PenButton.LOWER, 1300)
        PenButtons.handler = null
        assertEquals(listOf(PenButton.LOWER, PenButton.UPPER, PenButton.LOWER), got)
    }

    @Test
    fun laBasculeRevientALOutilPrecedent() {
        assertEquals(ToolKind.ERASER, toggledTool(ToolKind.PENCIL, ToolKind.ERASER, ToolKind.LASSO, ToolKind.PENCIL))
        assertEquals(ToolKind.LASSO, toggledTool(ToolKind.ERASER, ToolKind.ERASER, ToolKind.LASSO, ToolKind.PENCIL))
        assertEquals(ToolKind.PEN, toggledTool(ToolKind.ERASER, ToolKind.ERASER, ToolKind.ERASER, ToolKind.PEN))
        assertEquals(ToolKind.ERASER, toggledTool(ToolKind.PEN, ToolKind.PEN, ToolKind.PEN, ToolKind.PEN))
    }

    @Test
    fun laCouleurSuivanteBoucle() {
        val palette = listOf(0xFF000000.toInt(), 0xFFFF0000.toInt())
        assertEquals(palette[1], nextColor(palette, palette[0]))
        assertEquals(palette[0], nextColor(palette, palette[1]))
        assertEquals(palette[0], nextColor(palette, 0xFF00FF00.toInt()))
    }
}
