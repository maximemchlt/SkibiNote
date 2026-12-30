package fr.plumier.notes.ui

import fr.plumier.notes.model.PAGE_H
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.PageStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageFormatTest {
    @Test fun a4PortraitIsExactlyPageH() {
        assertEquals(PAGE_H, PageFormat.A4.heightFor(false), 0f)
        assertEquals(PageFormat.A4 to false, detectFormat(PageStyle()))
    }

    @Test fun everyFormatIsDetectedBothWays() {
        for (f in PageFormat.entries) for (l in listOf(false, true)) {
            val d = detectFormat(f.styleFor(PageStyle(), l))!!
            assertEquals(f.heightFor(l), d.first.heightFor(d.second), 0.01f)
        }
        assertEquals(PageFormat.A5 to true, detectFormat(PageFormat.A5.styleFor(PageStyle(), true)))
    }

    @Test fun landscapeSwapsSizes() {
        val s = PageFormat.LETTER.styleFor(PageStyle(), true)
        assertEquals(792f, s.wPt, 0f)
        assertEquals(PAGE_W * 612f / 792f, s.h, 0.01f)
    }

    @Test fun a4PdfPageIsRecognisedAsA4() {
        assertEquals(PageFormat.A4 to false, detectFormat(PageStyle(h = PAGE_W * 842 / 595, wPt = 595f)))
    }

    @Test fun unknownIsCustomAndFlipKeepsRatio() {
        val s = PageStyle(h = 1500f, wPt = 500f)
        assertNull(detectFormat(s))
        val f = flipOrientation(s)
        assertEquals(PAGE_W * PAGE_W / 1500f, f.h, 0.01f)
        assertEquals(1500f, flipOrientation(f).h, 0.01f)
    }
}
