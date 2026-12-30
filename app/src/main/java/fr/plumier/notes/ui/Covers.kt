package fr.plumier.notes.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Couvertures dessinées, dans l'ordre Fougère, Aube, Lagon, Mosaïque, Kraft, Nuit. */
internal val drawnCovers = 1..6

private val drawnTints = intArrayOf(
    0xFF0F5A49.toInt(), 0xFFF4694F.toInt(), 0xFF4CC3D9.toInt(), 0xFFE2573F.toInt(), 0xFFC9A26D.toInt(), 0xFF17264D.toInt(),
)

fun isDrawnCover(cover: Int): Boolean = cover in drawnCovers

internal fun coverTintArgb(cover: Int, fallback: Int): Int = when {
    isDrawnCover(cover) -> drawnTints[cover - 1]
    cover ushr 24 == 0xFF -> cover
    else -> fallback
}

fun coverTint(cover: Int): Color = Color(coverTintArgb(cover, coverColors.first()))

/** Plus grande puissance de 2 qui laisse au moins [target] pixels au petit côté. */
internal fun sampleSize(width: Int, height: Int, target: Int): Int {
    var s = 1
    while (minOf(width, height) / (s * 2) >= target) s *= 2
    return s
}

// évite de redécoder (et de clignoter) à chaque défilement ; paresseux pour que les tests JVM n'y touchent pas
private val imageCache by lazy {
    object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
}

/** Image de filesDir/images, réduite et décodée hors du fil principal ; null tant qu'elle charge, ou si elle manque. */
@Composable
internal fun rememberStoredImage(name: String?): ImageBitmap? {
    val dir = File(LocalContext.current.filesDir, "images")
    val image by produceState(name?.let { imageCache.get(it) }, name) {
        value = name?.let { imageCache.get(it) }
        if (name != null && value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val path = File(dir, name).path
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, bounds)
                    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 400) }
                    BitmapFactory.decodeFile(path, options)?.asImageBitmap()
                }.getOrNull()
            }?.also { imageCache.put(name, it) }
        }
    }
    return image
}

/** Remplit son [modifier]. Une image absente ou illisible laisse voir le dessin ou la couleur. */
@Composable
fun CoverArt(cover: Int, coverFile: String?, modifier: Modifier) {
    val image = rememberStoredImage(coverFile)
    val tint = coverTint(cover)
    Box(modifier) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Canvas(Modifier.fillMaxSize()) {
            // repère 112 × 148 du SVG de la maquette, étiré comme lui
            scale(size.width / 112f, size.height / 148f, Offset.Zero) {
                if (image == null) drawCover(cover, tint)
                drawRect(Color(0x22000000), size = Size(9f, 148f))
            }
        }
    }
}

private fun DrawScope.rect(x: Float, y: Float, w: Float, h: Float, color: Long) =
    drawRect(Color(color), Offset(x, y), Size(w, h))

private fun DrawScope.path(d: String, color: Color) = drawPath(PathParser().parsePathString(d).toPath(), color)

private fun DrawScope.leaf(x: Float, y: Float, rx: Float, degrees: Float, color: Long) =
    rotate(degrees, Offset(x, y)) { drawOval(Color(color), Offset(x - rx, y - 5f), Size(2 * rx, 10f)) }

private fun DrawScope.drawCover(cover: Int, tint: Color) {
    fun background(color: Long) = rect(0f, 0f, 112f, 148f, color)
    when (cover) {
        1 -> {
            background(0xFF0F5A49)
            val stem = PathParser().parsePathString("M60 130Q50 70 74 22").toPath()
            drawPath(stem, Color(0xFFA9E2C9), style = Stroke(2.5f))
            for (i in 0..5) {
                leaf(44f + i * 2, 108f - i * 15, 15f - i, 28f, 0xFF6CC4A1)
                leaf(74f + i, 102f - i * 15, 15f - i, -32f, 0xFF8AD9B9)
            }
        }
        2 -> {
            background(0xFFFFC46B)
            drawCircle(Color(0xFFF4694F), 26f, Offset(60f, 78f))
            path("M0 96q30-22 58 0t54-6v58H0z", Color(0xFFA83D5C))
            path("M0 118q34-16 64 2t48-6v34H0z", Color(0xFF5D2448))
        }
        3 -> {
            background(0xFF4CC3D9)
            for (i in 0..4) path("M0 ${40 + i * 24}q14-12 28 0t28 0 28 0 28 0v148H0z", Color(0xFF0B6F96).copy(alpha = 0.28f))
        }
        4 -> {
            background(0xFFF6E7C8)
            val colors = longArrayOf(0xFFE2573F, 0xFF1F7A8C, 0xFFF0A830, 0xFF28465E)
            for (i in 0..11) {
                val end = if (i % 2 == 1) "h-38z" else "z"
                path("M${i % 3 * 38} ${i / 3 * 37}h38v37$end", Color(colors[i % 4]))
            }
        }
        5 -> {
            background(0xFFC9A26D)
            rect(24f, 34f, 70f, 34f, 0xFFFFF8E8)
            rect(32f, 46f, 54f, 2f, 0xFF7A5B34)
            rect(32f, 55f, 36f, 2f, 0xFF7A5B34)
            rect(98f, 0f, 5f, 148f, 0xFF2D2A26)
        }
        6 -> {
            background(0xFF17264D)
            drawCircle(Color(0xFFFFE7A3), 17f, Offset(74f, 42f))
            drawCircle(Color(0xFF17264D), 15f, Offset(81f, 37f))
            listOf(24f to 30f, 40f to 62f, 94f to 84f, 30f to 96f, 60f to 18f).forEach { (x, y) ->
                drawCircle(Color.White, 1.6f, Offset(x, y))
            }
            path("M0 124l30-26 24 20 26-32 32 30v32H0z", Color(0xFF0C1430))
        }
        else -> drawRect(tint, size = Size(112f, 148f))
    }
}
