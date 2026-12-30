package fr.plumier.notes.canvas

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

/** Bitmaps des images de page, bornés en octets. Un fichier illisible n'est pas retenté. */
class ImageCache(private val dir: File, private val scope: CoroutineScope, private val onLoaded: () -> Unit) {
    private val lru = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val loading = HashSet<String>()
    private val failed = HashSet<String>()

    /** Thread principal : null tant que le décodage tourne, puis [onLoaded]. */
    operator fun get(file: String): Bitmap? {
        lru.get(file)?.let { return it }
        synchronized(this) { if (file in failed || !loading.add(file)) return null }
        scope.launch(Dispatchers.Main) {
            val b = withContext(Dispatchers.IO) { decode(file) }
            synchronized(this@ImageCache) {
                loading.remove(file)
                if (b == null) failed.add(file)
            }
            if (b != null) {
                lru.put(file, b)
                onLoaded()
            }
        }
        return null
    }

    /** Bloquant, pour les threads de vignettes. */
    fun loadNow(file: String): Bitmap? {
        lru.get(file)?.let { return it }
        if (synchronized(this) { file in failed }) return null
        val b = decode(file)
        if (b == null) synchronized(this) { failed.add(file) } else lru.put(file, b)
        return b
    }

    // Côté max 2560 px : assez pour une tablette, évite de garder une photo de 50 Mpx entière.
    private fun decode(file: String): Bitmap? = try {
        val path = File(dir, file).path
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var s = 1
        while (max(o.outWidth, o.outHeight) / s > 2560) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    } catch (oom: OutOfMemoryError) {
        null
    }
}
