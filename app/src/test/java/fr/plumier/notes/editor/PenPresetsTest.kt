package fr.plumier.notes.editor

import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.ToolKind
import org.junit.Assert.assertEquals
import org.junit.Test

class PenPresetsTest {
    private val box = PenBox(defaultPens, 0)

    @Test fun `les stylos survivent à l'enregistrement`() = assertEquals(defaultPens, decodePens(encodePens(defaultPens)))

    @Test fun `des données abîmées redonnent les stylos par défaut`() {
        listOf(null, "", "n'importe quoi", "PEN,abc,3.0,SOLID", "ERASER,1,3.0,SOLID", "PEN,1,NaN,SOLID").forEach {
            assertEquals(defaultPens, decodePens(it))
        }
        assertEquals(listOf(defaultPens[1]), decodePens("xx;" + encodePens(listOf(defaultPens[1]))))
    }

    @Test fun `l'ajout copie l'actif, le sélectionne et s'arrête à la limite`() {
        val more = box.select(1).add()
        assertEquals(defaultPens[1], more.current)
        assertEquals(defaultPens.size, more.active)
        var full = box
        repeat(20) { full = full.add() }
        assertEquals(MAX_PENS, full.pens.size)
    }

    @Test fun `on peut ajouter le stylo en main`() {
        val p = PenPreset(ToolKind.PEN, 0xFF112233.toInt(), 5f, LineStyle.DASHED)
        assertEquals(p, box.add(p).current)
    }

    @Test fun `la suppression garde le bon stylo actif`() {
        assertEquals(defaultPens[2], box.select(2).remove(0).current)
        assertEquals(defaultPens[2], box.select(2).remove(4).current)
        assertEquals(defaultPens[3], box.select(4).remove(4).current)
        val one = PenBox(listOf(defaultPens[0]), 0)
        assertEquals(one, one.remove(0))
    }

    @Test fun `seul le stylo en main suit les changements`() {
        val inHand = box.current.applyTo(ToolState())
        assertEquals(6f, box.follow(inHand, inHand.copy(penWidth = 6f)).current.widthDp)
        val eraser = inHand.copy(tool = ToolKind.ERASER)
        assertEquals(box, box.follow(eraser, eraser.copy(penColor = -1)))
        assertEquals(box, box.follow(inHand, eraser))
        val shape = inHand.copy(tool = ToolKind.SHAPE)
        assertEquals(box, box.follow(shape, shape.copy(penWidth = 6f)))
    }
}
