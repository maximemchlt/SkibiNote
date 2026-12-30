package fr.plumier.notes.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoFingerDoubleTapDetectorTest {
    private var count = 0
    private val d = TwoFingerDoubleTapDetector(20f) { count++ }

    /** Tap à deux doigts : pose à t, 2e pose à t+gap, relevés à t+hold. */
    private fun tap(t: Long, gap: Long = 20, hold: Long = 100) {
        d.pointerDown(0, 100f, 100f, t)
        d.pointerDown(1, 200f, 100f, t + gap)
        d.pointerUp(0, t + hold)
        d.pointerUp(1, t + hold + 5)
    }

    @Test fun nominal() {
        tap(0)
        assertEquals(0, count)
        tap(200)
        assertEquals(1, count)
    }

    @Test fun landingGapTooLarge() {
        tap(0, gap = 150)
        tap(400)
        assertEquals(0, count)
    }

    @Test fun landingGapTooLargeOnSecondTap() {
        tap(0)
        tap(200, gap = 150, hold = 200)
        assertEquals(0, count)
    }

    @Test fun pressTooLong() {
        tap(0, hold = 300)
        tap(400)
        assertEquals(0, count)
    }

    @Test fun movementBeyondSlop() {
        d.pointerDown(0, 0f, 0f, 0)
        d.pointerDown(1, 100f, 0f, 10)
        d.pointerMove(0, 25f, 0f, 50)
        d.pointerUp(0, 100)
        d.pointerUp(1, 100)
        tap(200)
        assertEquals(0, count)
    }

    @Test fun smallMovementTolerated() {
        d.pointerDown(0, 0f, 0f, 0)
        d.pointerDown(1, 100f, 0f, 10)
        d.pointerMove(0, 10f, 5f, 50)
        d.pointerUp(0, 100)
        d.pointerUp(1, 100)
        tap(200)
        assertEquals(1, count)
    }

    @Test fun secondTapTooLate() {
        tap(0) // dernier relevé à 105
        tap(105 + 301)
        assertEquals(0, count)
    }

    @Test fun secondTapJustInTime() {
        tap(0)
        tap(105 + 300)
        assertEquals(1, count)
    }

    @Test fun threeFingers() {
        d.pointerDown(0, 0f, 0f, 0)
        d.pointerDown(1, 50f, 0f, 10)
        d.pointerDown(2, 100f, 0f, 20)
        assertFalse(d.isCandidate)
        d.pointerUp(0, 80); d.pointerUp(1, 80); d.pointerUp(2, 80)
        tap(150)
        assertEquals(0, count)
    }

    @Test fun threeFingersInSecondTap() {
        tap(0)
        d.pointerDown(0, 0f, 0f, 200)
        d.pointerDown(1, 50f, 0f, 210)
        d.pointerDown(2, 100f, 0f, 220)
        d.pointerUp(0, 280); d.pointerUp(1, 280); d.pointerUp(2, 280)
        assertEquals(0, count)
    }

    @Test fun cancelInvalidates() {
        tap(0)
        d.pointerDown(0, 0f, 0f, 200)
        d.pointerDown(1, 50f, 0f, 210)
        d.cancel()
        assertFalse(d.isCandidate)
        d.pointerUp(0, 250); d.pointerUp(1, 250)
        assertEquals(0, count)
        tap(300)
        assertEquals(0, count)
    }

    @Test fun slowFingers() {
        d.pointerDown(0, 0f, 0f, 0)
        d.pointerDown(1, 50f, 0f, 10)
        d.pointerUp(0, 600)
        d.pointerUp(1, 610)
        tap(700)
        assertEquals(0, count)
    }

    @Test fun resetAfterTrigger() {
        tap(0)
        tap(200)
        assertEquals(1, count)
        assertFalse(d.isCandidate)
        tap(400) // ne doit pas déclencher (triple tap)
        assertEquals(1, count)
        tap(600) // 2e tap d'une nouvelle paire
        assertEquals(2, count)
    }

    @Test fun candidateState() {
        assertFalse(d.isCandidate)
        d.pointerDown(0, 0f, 0f, 0)
        d.pointerDown(1, 50f, 0f, 10)
        assertTrue(d.isCandidate)
        d.pointerUp(0, 60); d.pointerUp(1, 60)
        assertTrue(d.isCandidate) // attente du 2e tap
    }
}
