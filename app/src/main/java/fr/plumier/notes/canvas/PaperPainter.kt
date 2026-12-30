package fr.plumier.notes.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import fr.plumier.notes.geometry.Box
import fr.plumier.notes.geometry.turnBox
import fr.plumier.notes.geometry.unturned
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.PageStyle
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Fond et motif d'une page, en unités « page » (le canvas est déjà mis à l'échelle). Appelable depuis plusieurs threads. */
object PaperPainter {
    private const val MIN_SPACING = 8f

    private const val CORNELL_TOP = 110f
    private const val CORNELL_FOOT = 200f // zone de résumé au-dessus du bord bas
    private const val CUE_X = 220f

    private const val MUSIC_TOP = 80f
    private const val MUSIC_GAP = 92f
    private const val STAFF_LINE_GAP = 9f
    private const val STAFF_H = 4 * STAFF_LINE_GAP
    private const val MUSIC_MARGIN = 50f

    private const val PLAN_TITLE_Y = 90f
    private const val PLAN_MARGIN = 40f
    private const val PLAN_TOP = PLAN_TITLE_Y + PLAN_MARGIN
    private const val PLAN_COLS = 2
    private const val PLAN_ROWS = 4
    private val PLAN_LABELS = arrayOf("Lundi", "Mardi", "Mercredi", "Jeudi", "Vendredi", "Samedi", "Dimanche", "Notes")

    // Papier clair : couleurs d'origine. Papier sombre : blanc translucide.
    private const val LINE_LIGHT = 0xFFD3DBE6.toInt()
    private const val STRONG_LIGHT = 0xFFB4BFCE.toInt()
    private const val DOT_LIGHT = 0xFFBBC6D4.toInt()
    private const val TEXT_LIGHT = 0xFF6B7585.toInt()
    private const val LINE_DARK = 0x30FFFFFF
    private const val STRONG_DARK = 0x50FFFFFF
    private const val DOT_DARK = 0x50FFFFFF
    private const val TEXT_DARK = 0xB0FFFFFF.toInt()
    private const val MARGIN_LIGHT = 0xFFEBA5A5.toInt()
    private const val MARGIN_DARK = 0x70FF8A80

    // Paint par thread : le rendu des vignettes tourne en parallèle de l'UI.
    private class Tools {
        val fill = Paint()
        val line = Paint().apply { strokeWidth = 1f; style = Paint.Style.STROKE }
        val strong = Paint().apply { strokeWidth = 1.6f; style = Paint.Style.STROKE }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 2.6f; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 18f }
        val margin = Paint().apply { strokeWidth = 1.4f; style = Paint.Style.STROKE }
        val bmp = Paint(Paint.FILTER_BITMAP_FLAG)
        val rect = RectF()
    }

    private val tools = ThreadLocal.withInitial { Tools() }

    /**
     * [clip] en unités page : seul ce qui le touche est dessiné. [background] est étiré sur la page (ou sur [backgroundRect],
     * pour un fond rendu seulement sur la partie visible), entre la couleur et le motif.
     */
    fun draw(c: Canvas, style: PageStyle, clip: RectF? = null, background: Bitmap? = null, backgroundRect: RectF? = null, stroke: Float = 1f) {
        val t = tools.get()!!
        // [stroke] épaissit les traits pour les aperçus réduits ; réglé à chaque appel car les pinceaux sont réutilisés
        t.line.strokeWidth = stroke; t.strong.strokeWidth = 1.6f * stroke
        t.dot.strokeWidth = 2.6f * stroke; t.margin.strokeWidth = 1.4f * stroke
        t.fill.color = style.color
        c.drawRect(0f, 0f, PAGE_W, style.h, t.fill)
        if (background != null) { // PageBackgrounds le rend déjà tourné : il est posé tel quel
            t.rect.set(backgroundRect ?: RectF(0f, 0f, PAGE_W, style.h))
            c.drawBitmap(background, null, t.rect, t.bmp)
        }
        if (style.turn == 0) return motif(c, t, style, clip)

        // page tournée : le motif est tracé comme sur la page d'origine, puis tourné
        val page = style.unturned()
        val part = clip?.let {
            val b = turnBox(Box(it.left, it.top, it.right, it.bottom), -style.turn, style.h)
            RectF(b.l, b.t, b.r, b.b)
        }
        val save = c.save()
        when (style.turn) {
            1 -> { c.scale(PAGE_W / page.h, PAGE_W / page.h); c.translate(page.h, 0f) }
            2 -> c.translate(PAGE_W, page.h)
            else -> { c.scale(PAGE_W / page.h, PAGE_W / page.h); c.translate(0f, PAGE_W) }
        }
        c.rotate(90f * style.turn)
        motif(c, t, page, part)
        c.restoreToCount(save)
    }

    private fun motif(c: Canvas, t: Tools, style: PageStyle, clip: RectF?) {
        val h = style.h
        val dark = isDark(style.color)
        t.line.color = if (dark) LINE_DARK else LINE_LIGHT
        t.strong.color = if (dark) STRONG_DARK else STRONG_LIGHT
        t.dot.color = if (dark) DOT_DARK else DOT_LIGHT
        t.text.color = if (dark) TEXT_DARK else TEXT_LIGHT
        t.margin.color = if (dark) MARGIN_DARK else MARGIN_LIGHT

        val sp = max(style.spacing, MIN_SPACING)
        val y0 = max(0f, clip?.top ?: 0f); val y1 = min(h, clip?.bottom ?: h)
        val x0 = max(0f, clip?.left ?: 0f); val x1 = min(PAGE_W, clip?.right ?: PAGE_W)
        val r0 = max(1, ceil(y0 / sp).toInt()); val r1 = min(floor(y1 / sp).toInt(), ((h - 0.01f) / sp).toInt())
        val c0 = max(1, ceil(x0 / sp).toInt()); val c1 = min(floor(x1 / sp).toInt(), ((PAGE_W - 0.01f) / sp).toInt())
        when (style.paper) {
            Paper.BLANK -> {}
            Paper.LINED -> for (r in r0..r1) c.drawLine(0f, r * sp, PAGE_W, r * sp, t.line)
            Paper.GRID -> {
                for (r in r0..r1) c.drawLine(0f, r * sp, PAGE_W, r * sp, t.line)
                for (k in c0..c1) c.drawLine(k * sp, 0f, k * sp, h, t.line)
            }
            Paper.CORNELL -> drawCornell(c, clip, t, h, sp)
            Paper.MUSIC -> drawMusic(c, clip, t, h)
            Paper.PLANNER -> drawPlanner(c, clip, t, h)
            Paper.DOTS -> for (r in r0..r1) for (k in c0..c1) c.drawPoint(k * sp, r * sp, t.dot)
        }
        if (style.margin > 0f) vline(c, clip, style.margin, 0f, h, t.margin)
    }

    private fun drawCornell(c: Canvas, clip: RectF?, t: Tools, h: Float, sp: Float) {
        val bottom = min(max(h - CORNELL_FOOT, CORNELL_TOP + 3 * sp), h - 4f)
        hline(c, clip, CORNELL_TOP, 0f, PAGE_W, t.strong)
        hline(c, clip, bottom, 0f, PAGE_W, t.strong)
        vline(c, clip, CUE_X, CORNELL_TOP, bottom, t.strong)
        // Lignes de notes : pas sur le bandeau titre ni sur la ligne de résumé.
        var y = CORNELL_TOP + sp
        while (y < bottom) {
            hline(c, clip, y, CUE_X, PAGE_W, t.line)
            y += sp
        }
    }

    /** Seules les portées complètes sont dessinées. */
    private fun drawMusic(c: Canvas, clip: RectF?, t: Tools, h: Float) {
        var top = MUSIC_TOP
        while (top + STAFF_H <= h - 20f) {
            for (j in 0..4) hline(c, clip, top + j * STAFF_LINE_GAP, MUSIC_MARGIN, PAGE_W - MUSIC_MARGIN, t.line)
            top += MUSIC_GAP
        }
    }

    private fun drawPlanner(c: Canvas, clip: RectF?, t: Tools, h: Float) {
        hline(c, clip, PLAN_TITLE_Y, 0f, PAGE_W, t.strong)
        val cw = (PAGE_W - 2 * PLAN_MARGIN) / PLAN_COLS
        val ch = (h - PLAN_MARGIN - PLAN_TOP) / PLAN_ROWS
        for (row in 0 until PLAN_ROWS) for (col in 0 until PLAN_COLS) {
            val l = PLAN_MARGIN + col * cw; val top = PLAN_TOP + row * ch
            val r = l + cw; val b = top + ch
            if (clip != null && !clip.intersects(l, top, r, b)) continue
            c.drawRect(l, top, r, b, t.line)
            c.drawText(PLAN_LABELS[row * PLAN_COLS + col], l + 12f, top + 26f, t.text)
            hline(c, clip, top + 34f, l + 12f, r - 12f, t.line)
        }
    }

    private fun hline(c: Canvas, clip: RectF?, y: Float, x0: Float, x1: Float, p: Paint) {
        if (clip != null && (y < clip.top - 2f || y > clip.bottom + 2f || x1 < clip.left || x0 > clip.right)) return
        c.drawLine(x0, y, x1, y, p)
    }

    private fun vline(c: Canvas, clip: RectF?, x: Float, y0: Float, y1: Float, p: Paint) {
        if (clip != null && (x < clip.left - 2f || x > clip.right + 2f || y1 < clip.top || y0 > clip.bottom)) return
        c.drawLine(x, y0, x, y1, p)
    }

    /** Luminance perçue : papier sombre si la moyenne pondérée est sous 128. */
    private fun isDark(color: Int): Boolean =
        0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color) < 128f
}
