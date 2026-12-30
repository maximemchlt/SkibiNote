package fr.plumier.notes.data

import fr.plumier.notes.model.StrokePoint
import java.nio.ByteBuffer

/** Points d'un trait <-> octets : 4 flottants (x, y, pression, inclinaison) par point. */
object PointCodec {
    private const val BYTES_PER_POINT = 16

    fun encode(points: List<StrokePoint>): ByteArray {
        val b = ByteBuffer.allocate(points.size * BYTES_PER_POINT)
        for (p in points) b.putFloat(p.x).putFloat(p.y).putFloat(p.pressure).putFloat(p.tilt)
        return b.array()
    }

    fun decode(bytes: ByteArray): List<StrokePoint> {
        val b = ByteBuffer.wrap(bytes)
        return List(bytes.size / BYTES_PER_POINT) { StrokePoint(b.getFloat(), b.getFloat(), b.getFloat(), b.getFloat()) }
    }
}
