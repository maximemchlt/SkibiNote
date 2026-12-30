package fr.plumier.notes.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.RenderParams
import android.os.Build
import android.os.ParcelFileDescriptor
import fr.plumier.notes.geometry.Box
import fr.plumier.notes.geometry.turnBox
import fr.plumier.notes.geometry.unturned
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.PageStyle
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fonds de page : page de PDF ou image. Bloquant, sûr entre threads : PdfRenderer n'est pas thread safe et
 * n'ouvre qu'une page à la fois, donc un seul verrou ; les deux derniers fichiers PDF restent ouverts.
 */
class PageBackgrounds(private val dir: File) {
    private class Pdf(val fd: ParcelFileDescriptor, val renderer: PdfRenderer) {
        fun close() {
            try { renderer.close() } catch (_: Exception) {}
            try { fd.close() } catch (_: Exception) {}
        }
    }

    private val lock = Any()
    private val pdfs = object : LinkedHashMap<String, Pdf>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pdf>): Boolean {
            if (size <= MAX_OPEN) return false
            eldest.value.close()
            return true
        }
    }
    private val bad = HashSet<String>() // fichiers illisibles : pas de nouvel essai
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Page entière à la largeur [widthPx] ; null si style.bg est null ou illisible. */
    fun render(style: PageStyle, widthPx: Int): Bitmap? =
        renderRegion(style, RectF(0f, 0f, PAGE_W, style.h), widthPx, (widthPx * style.h / PAGE_W).roundToInt())

    /** [region] en unités page, rendue dans un bitmap [widthPx] × [heightPx], tournée comme la page. */
    fun renderRegion(style: PageStyle, region: RectF, widthPx: Int, heightPx: Int): Bitmap? {
        val name = style.bg ?: return null
        if (widthPx < 1 || heightPx < 1 || region.width() <= 0f || region.height() <= 0f) return null
        if (style.turn != 0) return turnedRegion(style, region, widthPx, heightPx)
        return try {
            if (style.isPdf) pdf(name, style, region, widthPx, heightPx) else image(name, style, region, widthPx, heightPx)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /** Rend la région correspondante de la page non tournée, puis tourne l'image. */
    private fun turnedRegion(style: PageStyle, region: RectF, widthPx: Int, heightPx: Int): Bitmap? {
        val b = turnBox(Box(region.left, region.top, region.right, region.bottom), -style.turn, style.h)
        val side = style.turn % 2 == 1
        val src = renderRegion(style.unturned(), RectF(b.l, b.t, b.r, b.b), if (side) heightPx else widthPx, if (side) widthPx else heightPx)
            ?: return null
        return try {
            val m = Matrix().apply { setRotate(90f * style.turn) }
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true).also { if (it !== src) src.recycle() }
        } catch (e: OutOfMemoryError) {
            src.recycle(); null
        }
    }

    fun close() = synchronized(lock) {
        for (p in pdfs.values) p.close()
        pdfs.clear()
    }

    private fun pdf(name: String, style: PageStyle, region: RectF, w: Int, h: Int): Bitmap? = synchronized(lock) {
        if (name in bad) return null
        var pdf = pdfs[name]
        if (pdf == null) {
            pdf = try {
                val fd = ParcelFileDescriptor.open(File(dir, name), ParcelFileDescriptor.MODE_READ_ONLY)
                try { Pdf(fd, PdfRenderer(fd)) } catch (e: Exception) { fd.close(); throw e }
            } catch (e: Exception) {
                bad.add(name); return null
            }
            pdfs[name] = pdf
        }
        if (style.bgIndex !in 0 until pdf.renderer.pageCount) return null
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            bmp.eraseColor(Color.WHITE)
            val page = pdf.renderer.openPage(style.bgIndex)
            try {
                // points PDF -> pixels ; la page remplit exactement PAGE_W × style.h unités
                val kx = w / region.width(); val ky = h / region.height()
                val m = Matrix()
                m.setScale(kx * PAGE_W / page.width, ky * style.h / page.height)
                m.postTranslate(-region.left * kx, -region.top * ky)
                // shortcut: avant Android 15, surlignages et commentaires faits ailleurs ne s'affichent pas ; passer à un autre moteur PDF si besoin
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    val flags = RenderParams.FLAG_RENDER_TEXT_ANNOTATIONS or RenderParams.FLAG_RENDER_HIGHLIGHT_ANNOTATIONS
                    page.render(bmp, null, m, RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY).setRenderFlags(flags).build())
                } else {
                    page.render(bmp, null, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                }
            } finally {
                page.close()
            }
        } catch (e: Exception) {
            bmp.recycle(); return null
        }
        bmp
    }

    /** Image recadrée au centre au format de la page ; seule la région demandée est décodée, à la résolution utile. */
    private fun image(name: String, style: PageStyle, region: RectF, w: Int, h: Int): Bitmap? {
        val ph = style.h
        // la page entière devrait faire au moins fullW pixels de large pour que la région soit nette
        val fullW = w * PAGE_W / region.width()
        val src = ImageDecoder.createSource(File(dir, name))
        val img = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            val big = max(info.size.width, info.size.height); val small = min(info.size.width, info.size.height)
            var s = 1
            while (small / (s * 2) >= fullW) s *= 2
            while (big / s > MAX_SIDE) s *= 2
            // tailles données à la main : le recadrage se compte dans cette image réduite (orientation EXIF déjà appliquée)
            val bw = max(1, info.size.width / s); val bh = max(1, info.size.height / s)
            dec.setTargetSize(bw, bh)
            // rectangle de l'image qui couvre la page, puis sous-rectangle de la région
            val cw: Float; val ch: Float
            if (bw * ph > bh * PAGE_W) { ch = bh.toFloat(); cw = bh * PAGE_W / ph } else { cw = bw.toFloat(); ch = bw * ph / PAGE_W }
            val l = (bw - cw) / 2f; val t = (bh - ch) / 2f
            val x0 = (l + region.left / PAGE_W * cw).roundToInt().coerceIn(0, bw - 1)
            val y0 = (t + region.top / ph * ch).roundToInt().coerceIn(0, bh - 1)
            val x1 = (l + region.right / PAGE_W * cw).roundToInt().coerceIn(x0 + 1, bw)
            val y1 = (t + region.bottom / ph * ch).roundToInt().coerceIn(y0 + 1, bh)
            dec.setCrop(Rect(x0, y0, x1, y1))
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.eraseColor(Color.WHITE)
        synchronized(lock) { Canvas(out).drawBitmap(img, null, Rect(0, 0, w, h), paint) } // le Paint est partagé
        img.recycle()
        return out
    }

    private companion object {
        const val MAX_OPEN = 2
        const val MAX_SIDE = 4096
    }
}
