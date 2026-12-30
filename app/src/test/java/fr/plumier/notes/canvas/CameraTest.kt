package fr.plumier.notes.canvas

import fr.plumier.notes.model.PAGE_H
import fr.plumier.notes.model.PAGE_W
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraTest {
    private fun camera(w: Float = 800f, h: Float = 1000f, pages: Int = 3) = Camera().apply {
        setViewport(w, h); setPages(List(pages) { PAGE_H })
    }

    @Test fun zoomKeepsFocusFixed() {
        val c = camera()
        val wx = c.toWorldX(300f); val wy = c.toWorldY(400f)
        c.zoomAt(300f, 400f, 2f)
        assertEquals(2f, c.scale, 1e-4f)
        assertEquals(wx, c.toWorldX(300f), 1e-3f)
        assertEquals(wy, c.toWorldY(400f), 1e-3f)
    }

    @Test fun zoomIsClampedToFitRange() {
        val c = camera()
        c.zoomAt(0f, 0f, 100f)
        assertEquals(c.fit * 8f, c.scale, 1e-4f)
        c.zoomAt(0f, 0f, 0.0001f)
        assertEquals(c.fit * 0.5f, c.scale, 1e-4f)
    }

    @Test fun panIsClampedAndCentredWhenSmaller() {
        val c = camera()
        c.panBy(500f, 500f)
        assertEquals(0f, c.ty, 1e-3f)
        c.panBy(0f, -1e7f)
        assertEquals(c.vh - (3 * PAGE_H + 2 * PAGE_GAP) * c.scale, c.ty, 1e-2f)
        c.zoomAt(400f, 500f, 0.5f) // page plus étroite que la vue : centrée
        assertEquals((c.vw - PAGE_W * c.scale) / 2f, c.tx, 1e-3f)
    }

    @Test fun topInsetLeavesRoomAboveTheFirstPage() {
        val c = Camera().apply { topInset = 64f; setViewport(800f, 1000f); setPages(List(3) { PAGE_H }) }
        assertEquals(64f, c.ty, 1e-3f)
        c.scrollTo(1)
        assertEquals(64f, c.topOf(1) * c.scale + c.ty, 1e-2f)
        c.panBy(0f, 1e6f)
        assertEquals(64f, c.ty, 1e-3f)
    }

    @Test fun fractionDeDefilementAllerRetour() {
        val c = camera()
        c.zoomAt(400f, 500f, 2f)
        val tx = c.tx; val scale = c.scale
        for (f in listOf(0f, 0.3f, 1f)) {
            c.scrollToFraction(f)
            assertEquals(f, c.scrollFraction!!, 1e-4f)
        }
        assertEquals(c.minTy, c.ty, 1e-2f)
        assertEquals(tx, c.tx, 1e-3f)
        assertEquals(scale, c.scale, 1e-4f)
        assertEquals(1000f / ((3 * PAGE_H + 2 * PAGE_GAP) * scale), c.visibleFraction, 1e-4f)
    }

    @Test fun fractionDeDefilementBornee() {
        val c = camera()
        c.scrollToFraction(-2f)
        assertEquals(0f, c.scrollFraction!!, 1e-4f)
        c.scrollToFraction(5f)
        assertEquals(1f, c.scrollFraction!!, 1e-4f)
    }

    @Test fun rienADefiler() {
        val c = Camera().apply { setViewport(800f, 1000f); setPages(listOf(400f)) }
        assertNull(c.scrollFraction)
        assertEquals(1f, c.visibleFraction, 1e-4f)
        val ty = c.ty
        c.scrollToFraction(1f)
        assertEquals(ty, c.ty, 1e-3f)
        val h = sideways()
        assertNull(h.scrollFraction)
        h.zoomAt(800f, 500f, 2f)
        assertNotNull(h.scrollFraction)
    }

    @Test fun fractionAvecTopInset() {
        val c = Camera().apply { topInset = 64f; setViewport(800f, 1000f); setPages(List(3) { PAGE_H }) }
        assertEquals(0f, c.scrollFraction!!, 1e-4f)
        c.scrollToFraction(1f)
        assertEquals(c.vh - (3 * PAGE_H + 2 * PAGE_GAP) * c.scale, c.ty, 1e-2f)
        c.scrollToFraction(0f)
        assertEquals(64f, c.ty, 1e-3f)
        assertEquals((1000f - 64f) / ((3 * PAGE_H + 2 * PAGE_GAP) * c.scale), c.visibleFraction, 1e-4f)
    }

    @Test fun pageAtHandlesGaps() {
        val c = camera()
        assertEquals(0, c.pageAt(100f))
        assertEquals(-1, c.pageAt(PAGE_H + 10f))
        assertEquals(1, c.pageAt(PAGE_H + PAGE_GAP + 1f))
        assertEquals(-1, c.pageAt(-1f))
        assertEquals(-1, c.pageAt(3 * (PAGE_H + PAGE_GAP)))
        assertEquals(PAGE_H + PAGE_GAP, c.topOf(1), 1e-3f)
    }

    @Test fun resizeKeepsTopAndRelativeZoom() {
        val c = camera()
        c.zoomAt(0f, 0f, 2f)
        c.panBy(0f, -500f)
        val top = -c.ty / c.scale
        c.setViewport(1600f, 800f)
        assertEquals(c.fit * 2f, c.scale, 1e-4f)
        assertEquals(top, -c.ty / c.scale, 1e-3f)
    }

    @Test fun heightsVaryPerPage() {
        val c = Camera().apply { setViewport(800f, 1000f); setPages(listOf(566f, 1131f, 400f)) }
        assertEquals(566f + PAGE_GAP, c.topOf(1), 1e-3f)
        assertEquals(566f + PAGE_GAP + 1131f + PAGE_GAP, c.topOf(2), 1e-3f)
        assertEquals(0, c.pageAt(565f))
        assertEquals(-1, c.pageAt(570f))
        assertEquals(1, c.pageAt(600f))
        assertEquals(2, c.pageAt(c.topOf(2) + 399f))
        assertEquals(-1, c.pageAt(c.topOf(2) + 401f))
        c.panBy(0f, -1e7f)
        assertEquals(c.vh - (566f + 1131f + 400f + 2 * PAGE_GAP) * c.scale, c.ty, 1e-2f)
        assertEquals(2, c.lastVisible())
    }

    @Test fun heightChangeAboveKeepsTopPageInPlace() {
        val c = Camera().apply { setViewport(800f, 600f); setPages(listOf(500f, 500f, 500f)) }
        c.scrollTo(1); c.panBy(0f, -100f) // 100 unités dans la page 1
        c.setPages(listOf(900f, 500f, 500f))
        assertEquals(1, c.firstVisible())
        assertEquals(900f + PAGE_GAP + 100f, -c.ty / c.scale, 1e-2f)
    }

    private fun pinching(scale: Float) = camera().apply { zoomAt(400f, 500f, scale); pinchStart() } // fit = 1

    @Test fun pinchSnapsWhenCrossingFitThenReleasesWithoutJump() {
        val c = pinching(2f)
        assertEquals(true, c.pinchBy(400f, 500f, 0.49f))
        assertEquals(1f, c.scale, 1e-4f)
        assertEquals(false, c.pinchBy(400f, 500f, 1.05f))
        assertEquals(1f, c.scale, 1e-4f)
        c.pinchBy(400f, 500f, 1.1f)
        assertEquals(0.98f * 1.05f * 1.1f / 1.08f, c.scale, 1e-4f)
        val free = c.scale
        assertEquals(false, c.pinchBy(400f, 500f, 1.02f)) // pas de recalage sans traverser
        assertEquals(free * 1.02f, c.scale, 1e-4f)
    }

    @Test fun pinchSnapsUpwardsAndALargeStepGoesThrough() {
        val c = pinching(0.5f)
        assertEquals(true, c.pinchBy(400f, 500f, 2.04f))
        assertEquals(1f, c.scale, 1e-4f)
        val d = pinching(0.8f)
        assertEquals(true, d.pinchBy(400f, 500f, 2.5f))
        assertEquals(2f / 1.08f, d.scale, 1e-4f)
    }

    @Test fun pinchStartedAtFitIsAlreadySnapped() {
        val c = pinching(1f)
        assertEquals(false, c.pinchBy(400f, 500f, 0.95f))
        assertEquals(1f, c.scale, 1e-4f)
    }

    @Test fun twoFingersScrollOrZoomNeverBoth() {
        assertEquals(null, pinchKind(5f, 8f, 20f))
        assertEquals(PinchKind.SCROLL, pinchKind(25f, 6f, 20f))
        assertEquals(PinchKind.ZOOM, pinchKind(3f, 45f, 20f))
        assertEquals(PinchKind.ZOOM, pinchKind(20.5f, 41f, 20f)) // un doigt fixe, l'autre s'écarte
        assertEquals(null, pinchKind(10f, 20f, 20f)) // un doigt parti avant l'autre : on attend
        assertEquals(PinchKind.SCROLL, pinchKind(21f, 19f, 20f)) // le second a suivi
        assertEquals(null, pinchKind(3f, 80f, 20f, zoomLocked = true))
        assertEquals(PinchKind.SCROLL, pinchKind(21f, 80f, 20f, zoomLocked = true))
    }

    @Test fun releaseNearFitSnaps() {
        val near = pinching(1.03f).apply { pinchEnd(400f, 500f) }
        assertEquals(1f, near.scale, 1e-4f)
        val far = pinching(1.1f).apply { pinchEnd(400f, 500f) }
        assertEquals(1.1f, far.scale, 1e-4f)
    }

    private val step = PAGE_W + PAGE_GAP

    /** Vue paysage : la hauteur limite, la page est plus étroite que la vue. */
    private fun sideways(pages: Int = 3) = Camera().apply {
        horizontal = true; setViewport(1600f, 1000f); setPages(List(pages) { PAGE_H })
    }

    private fun Camera.centreX(i: Int) = tx + (leftOf(i) + PAGE_W / 2f) * scale

    @Test fun horizontalPagesSitSideBySideAndFitEntirely() {
        val c = sideways()
        assertEquals(2 * step, c.leftOf(2), 1e-3f)
        assertEquals(0f, c.topOf(2), 1e-3f)
        assertEquals(1000f / PAGE_H, c.fit, 1e-4f)
        assertEquals(c.fit, c.scale, 1e-4f)
        assertEquals(800f, c.centreX(0), 1e-2f)
        assertEquals(1, c.pageAt(step + 10f, 100f))
        assertEquals(-1, c.pageAt(PAGE_W + 10f, 100f))
        assertEquals(-1, c.pageAt(10f, PAGE_H + 1f))
    }

    @Test fun horizontalBoundsCentreTheEndPages() {
        val c = sideways()
        c.panBy(1e7f, 500f)
        assertEquals(800f, c.centreX(0), 1e-2f)
        assertEquals(0f, c.ty, 1e-2f)
        c.panBy(-1e7f, 0f)
        assertEquals(800f, c.centreX(2), 1e-2f)
        assertEquals(2, c.centerIndex())
        assertEquals(2, c.lastVisible())
        val one = sideways(1)
        one.panBy(300f, 0f)
        assertEquals(800f, one.centreX(0), 1e-2f)
    }

    @Test fun horizontalReachesTheSecondPageWhenBothFitInTheView() {
        val c = Camera().apply { horizontal = true; setViewport(1600f, 1000f); setPages(List(2) { PAGE_H }) }
        c.scrollTo(1)
        assertEquals(800f, c.centreX(1), 1e-2f)
        assertEquals(1, c.centerIndex())
    }

    @Test fun horizontalKeepsThePageOnResizeRotationAndToggle() {
        val c = sideways()
        c.scrollTo(1)
        assertEquals(1, c.centerIndex())
        c.setPages(List(4) { PAGE_H })
        assertEquals(800f, c.centreX(1), 1e-2f)
        c.setViewport(1000f, 1600f)
        assertEquals(c.fit, c.scale, 1e-4f)
        assertEquals(500f, c.centreX(1), 1e-2f)
        c.horizontal = false
        assertEquals(1, c.centerIndex())
        c.horizontal = true
        assertEquals(500f, c.centreX(1), 1e-2f)
    }

    @Test fun horizontalSnapsOnePagePerGesture() {
        val c = sideways()
        fun centred(i: Int) = 800f - (i * step + PAGE_W / 2f) * c.scale
        c.panBy(-0.7f * step * c.scale, 0f)
        assertEquals(centred(1), c.snapTx(0, 0f)!!, 1e-2f)
        c.panBy(0.5f * step * c.scale, 0f) // à peine déplacé
        assertEquals(centred(0), c.snapTx(0, 0f)!!, 1e-2f)
        assertEquals(centred(1), c.snapTx(0, -3000f)!!, 1e-2f) // un geste rapide passe quand même à la suivante
        c.panBy(-1e7f, 0f)
        assertEquals(centred(1), c.snapTx(0, -3000f)!!, 1e-2f) // jamais plus d'une page
        c.zoomAt(800f, 500f, 1.2f)
        assertEquals(null, c.snapTx(0, -3000f))
        assertEquals(null, camera().snapTx(0, -3000f))
    }

    @Test fun deuxPagesParRangee() {
        val c = Camera().apply { twoPages = true; setViewport(1624f, 1000f); setPages(listOf(400f, 600f, 500f)) }
        assertEquals(1f, c.scale, 1e-4f)
        assertEquals(0f, c.topOf(1), 0f); assertEquals(PAGE_W + PAGE_GAP, c.leftOf(1), 0f)
        assertEquals(600f + PAGE_GAP, c.topOf(2), 0f); assertEquals(0f, c.leftOf(2), 0f)
        assertEquals(0, c.pageAt(10f, 10f)); assertEquals(1, c.pageAt(PAGE_W + PAGE_GAP + 5f, 550f))
        assertEquals(-1, c.pageAt(10f, 450f)) // sous la page courte de la rangée
        assertEquals(-1, c.pageAt(PAGE_W + 5f, 10f)); assertEquals(-1, c.pageAt(PAGE_W + PAGE_GAP + 5f, 700f))
        assertEquals(0, c.firstVisible()); assertEquals(2, c.lastVisible())
        c.focus = 1
        assertEquals(1, c.centerIndex())
        c.focus = 2 // rangée qui n'est pas au centre
        assertEquals(0, c.centerIndex())
    }

    @Test fun deuxPagesUneSeulePagePleineLargeur() {
        val c = Camera().apply { twoPages = true; setViewport(1624f, 1000f); setPages(listOf(400f)) }
        assertEquals(1624f / PAGE_W, c.scale, 1e-4f)
        c.setPages(listOf(400f, 400f))
        assertEquals(1f, c.scale, 1e-4f)
        c.twoPages = false
        assertEquals(1624f / PAGE_W, c.scale, 1e-4f)
        assertEquals(0f, c.leftOf(1), 0f)
    }

    @Test fun seulUnEcartFrancTransformeLeDefilementEnZoom() {
        assertFalse(becomesZoom(60f, 20f, false))
        assertTrue(becomesZoom(80f, 20f, false))
        assertFalse(becomesZoom(500f, 20f, true))
    }
}
