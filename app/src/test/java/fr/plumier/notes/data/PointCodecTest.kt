package fr.plumier.notes.data

import fr.plumier.notes.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Test

class PointCodecTest {
    @Test fun roundTrip() {
        val points = listOf(StrokePoint(1.5f, -2f, 0.3f, 0.7f), StrokePoint(799.9f, 1131f, 1f, 0f))
        assertEquals(points, PointCodec.decode(PointCodec.encode(points)))
        assertEquals(emptyList<StrokePoint>(), PointCodec.decode(PointCodec.encode(emptyList())))
    }
}
