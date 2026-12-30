package fr.plumier.notes.canvas

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import fr.plumier.notes.geometry.plotItems
import fr.plumier.notes.geometry.dashes
import fr.plumier.notes.geometry.isClosed
import fr.plumier.notes.model.AlignKind
import fr.plumier.notes.model.COMMENT_SIZE
import fr.plumier.notes.model.FontKind
import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Dessin d'une page en unités « page » (le canvas est déjà mis à l'échelle par l'appelant). */
object PageRenderer {
    private class Lay(val item: TextItem, val layout: StaticLayout)

    // Paint/Path/layouts par thread : le rendu des vignettes tourne en parallèle de l'UI, et un StaticLayout ne se partage pas.
    private class Tools {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val path = Path()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val pencil = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        var grain: Array<BitmapShader>? = null
        var grainColor = 0
        var pencilAsImage = false
        var grainFilter: PorterDuffColorFilter? = null
        val note = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
        val bmp = Paint(Paint.FILTER_BITMAP_FLAG)
        val rect = RectF()
        val layouts = object : LinkedHashMap<Long, Lay>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Lay>) = size > 300
        }
    }

    private val tools = ThreadLocal.withInitial { Tools() }
    private val HAND = Typeface.create("cursive", Typeface.NORMAL)

    private fun layoutOf(t: TextItem): StaticLayout {
        val cache = tools.get()!!.layouts
        cache[t.id]?.let { if (it.item == t) return it.layout }
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            textSize = t.size; color = t.color
            typeface = when (t.font) {
                FontKind.SANS -> Typeface.SANS_SERIF
                FontKind.SERIF -> Typeface.SERIF
                FontKind.MONO -> Typeface.MONOSPACE
                FontKind.HAND -> HAND
            }
        }
        val align = when (t.align) {
            AlignKind.LEFT -> Layout.Alignment.ALIGN_NORMAL
            AlignKind.CENTER -> Layout.Alignment.ALIGN_CENTER
            AlignKind.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val l = StaticLayout.Builder.obtain(t.text, 0, t.text.length, p, max(1, t.w.roundToInt())).setAlignment(align).build()
        cache[t.id] = Lay(t, l)
        return l
    }

    /** Hauteur du texte en unités page (utilisable comme TextHeight) ; sûr entre threads. */
    fun textHeight(t: TextItem): Float = when {
        t.comment -> COMMENT_SIZE
        t.latex -> LatexPainter.measure(t.text, t.size, t.color).second
        else -> layoutOf(t).height.toFloat()
    }

    /** Test de clip conservateur pour un rectangle tourné : on prend le cercle circonscrit. */
    private fun visible(clip: RectF?, cx: Float, cy: Float, w: Float, h: Float): Boolean {
        if (clip == null) return true
        val r = hypot(w, h) / 2f
        return clip.intersects(cx - r, cy - r, cx + r, cy + r)
    }

    /**
     * [clip] en unités page : les éléments hors de ce rectangle sont ignorés. [skip] vaut pour les trois sortes.
     * [toPdf] : le canvas est celui d'un PdfDocument, voir [graphiteImage].
     * [go] devient faux quand ce rendu ne sert plus : il s'arrête au trait suivant.
     * [paper] = false : annotations seules. [background] est étiré sur la page, ou sur [backgroundRect] s'il est donné.
     */
    fun draw(
        c: Canvas, page: Page, imageOf: (String) -> Bitmap?,
        skip: Set<Long> = emptySet(), clip: RectF? = null, background: Bitmap? = null,
        paper: Boolean = true, comments: Boolean = true, backgroundRect: RectF? = null, toPdf: Boolean = false,
        go: () -> Boolean = { true }, closed: Boolean = false,
    ) {
        c.save()
        c.clipRect(0f, 0f, PAGE_W, page.style.h)
        if (paper) PaperPainter.draw(c, page.style, clip, background, backgroundRect)
        val t = tools.get()!!
        t.pencilAsImage = toPdf
        try {
            drawItems(c, page.strokes, page.images, page.texts, imageOf, skip, clip, comments, closed, go)
        } finally {
            t.pencilAsImage = false
        }
        c.restore()
    }

    /** Éléments seuls, sans papier : aperçu de la sélection. Ordre : images, traits, textes. */
    fun drawItems(
        c: Canvas, items: Items, imageOf: (String) -> Bitmap?, skip: Set<Long> = emptySet(), clip: RectF? = null,
        closed: Boolean = false,
    ) = drawItems(c, items.strokes, items.images, items.texts, imageOf, skip, clip, true, closed) { true }

    private fun drawItems(
        c: Canvas, strokes: List<Stroke>, images: List<ImageItem>, texts: List<TextItem>,
        imageOf: (String) -> Bitmap?, skip: Set<Long>, clip: RectF?, comments: Boolean, closed: Boolean, go: () -> Boolean,
    ) {
        val t = tools.get()!!
        for (i in images.indices) {
            val im = images[i]
            if (im.id in skip || !visible(clip, im.x + im.w / 2f, im.y + im.h / 2f, im.w, im.h)) continue
            val bmp = imageOf(im.file) ?: continue
            t.rect.set(im.x, im.y, im.x + im.w, im.y + im.h)
            c.save()
            c.rotate(im.rotation, im.x + im.w / 2f, im.y + im.h / 2f)
            c.drawBitmap(bmp, null, t.rect, t.bmp)
            c.restore()
        }
        for (i in strokes.indices) {
            val s = strokes[i]
            if (s.id in skip) continue
            if (clip != null) {
                val b = inkBox(s)
                if (!clip.intersects(b.l, b.t, b.r, b.b)) continue
            }
            if (!go()) return
            drawStroke(c, s)
        }
        for (i in texts.indices) {
            val x = texts[i]
            if (x.id in skip || x.comment) continue
            val l = if (x.latex) null else layoutOf(x)
            val h = l?.height?.toFloat() ?: textHeight(x)
            if (!visible(clip, x.x + x.w / 2f, x.y + h / 2f, x.w, h)) continue
            c.save()
            c.translate(x.x, x.y)
            c.rotate(x.rotation, x.w / 2f, h / 2f)
            if (l != null) l.draw(c) else LatexPainter.draw(c, x.text, x.size, x.color)
            c.restore()
        }
        if (!comments) return
        for (i in texts.indices) { // par-dessus tout, sans rotation ni changement d'échelle
            val x = texts[i]
            if (x.comment && x.id !in skip && visible(clip, x.x + COMMENT_SIZE / 2f, x.y + COMMENT_SIZE / 2f, COMMENT_SIZE, COMMENT_SIZE)) {
                if (!x.closed) comment(c, t, x)
                else if (closed) { // réglé : atténué
                    c.saveLayerAlpha(x.x - 2f, x.y - 2f, x.x + COMMENT_SIZE + 2f, x.y + COMMENT_SIZE + 2f, CLOSED_ALPHA)
                    comment(c, t, x)
                    c.restore()
                }
            }
        }
    }

    /** Icône de note : papier jaune au coin plié, 2 ou 3 lignes selon la longueur du texte. */
    private fun comment(c: Canvas, t: Tools, x: TextItem) {
        val s = COMMENT_SIZE; val f = 9f; val p = t.note; val path = t.path
        val l = x.x; val top = x.y; val r = l + s; val b = top + s
        path.reset()
        path.moveTo(l, top); path.lineTo(r, top); path.lineTo(r, b - f); path.lineTo(r - f, b); path.lineTo(l, b); path.close()
        p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 2f; p.color = NOTE_EDGE; c.drawPath(path, p)
        p.strokeWidth = 0f; p.style = Paint.Style.FILL; p.color = NOTE_FILL; c.drawPath(path, p)
        path.reset()
        path.moveTo(r - f, b); path.lineTo(r, b - f); path.lineTo(r - f, b - f); path.close()
        p.color = NOTE_FOLD; c.drawPath(path, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f; p.strokeCap = Paint.Cap.ROUND; p.color = NOTE_INK
        val lines = if (x.text.length > 30) 3 else 2
        for (k in 0 until lines) {
            val y = top + (if (lines == 3) 9f else 11f) + k * (if (lines == 3) 6.5f else 8f)
            c.drawLine(l + 7f, y, r - 8f, y, p)
        }
        p.strokeCap = Paint.Cap.BUTT
    }

    private const val CLOSED_ALPHA = 0x66
    private const val NOTE_FILL = 0xFFFFE066.toInt()
    private const val NOTE_EDGE = 0xFFC9A227.toInt()
    private const val NOTE_FOLD = 0xFFE0B83A.toInt()
    private const val NOTE_INK = 0xFF8A6D12.toInt()

    fun drawStroke(c: Canvas, s: Stroke) {
        if (s.plot != null) drawPlot(c, s) // grille et courbes sous les axes
        drawStroke(c, s.tool, s.color, s.widthDp, s.points, null, s.line, s.fill, s.dash)
    }

    private fun drawPlot(c: Canvas, s: Stroke) {
        val items = plotItems(s)
        for (g in items.strokes) drawStroke(c, g)
        for (x in items.texts) {
            val l = layoutOf(x)
            c.save()
            c.translate(x.x, x.y)
            c.rotate(x.rotation, x.w / 2f, l.height / 2f)
            l.draw(c)
            c.restore()
        }
    }

    /** [fill] : fond posé sous le contour, seulement si le trait est fermé. L'alpha de [color] vaut pour le trait entier. */
    fun drawStroke(
        c: Canvas, tool: ToolKind, color: Int, widthDp: Float, pts: List<StrokePoint>, extra: StrokePoint?, line: LineStyle,
        fill: Int? = null, dash: Dash = Dash(),
    ) {
        if (pts.isEmpty()) return
        if (fill != null && extra == null && isClosed(pts)) fillShape(c, fill, pts)
        val a = color ushr 24
        // alpha 0 : couleur enregistrée sans opacité, dessinée pleine comme avant
        if (tool == ToolKind.HIGHLIGHTER || a == 0 || a == 0xFF) return outline(c, tool, color, widthDp, pts, extra, line, dash)
        // trait translucide : dessiné opaque dans un calque, sinon les segments se cumulent à chaque recouvrement
        var l = extra?.x ?: pts[0].x; var top = extra?.y ?: pts[0].y; var r = l; var b = top
        for (p in pts) { l = min(l, p.x); top = min(top, p.y); r = max(r, p.x); b = max(b, p.y) }
        val m = widthDp * 2.2f + 1f
        val save = c.saveLayerAlpha(l - m, top - m, r + m, b + m, a)
        outline(c, tool, color or (0xFF shl 24), widthDp, pts, extra, line, dash)
        c.restoreToCount(save)
    }

    private fun fillShape(c: Canvas, color: Int, pts: List<StrokePoint>) {
        val t = tools.get()!!
        val path = t.path
        path.reset()
        path.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
        path.close()
        t.fill.color = color
        c.drawPath(path, t.fill)
    }

    private fun outline(c: Canvas, tool: ToolKind, color: Int, widthDp: Float, pts: List<StrokePoint>, extra: StrokePoint?, line: LineStyle, dash: Dash) {
        if (line != LineStyle.SOLID && tool != ToolKind.HIGHLIGHTER) {
            // shortcut: découpage refait à chaque dessin, le mettre en cache si des pages pleines de tirets ralentissent
            val all = if (extra != null) pts + extra else pts
            for (d in dashes(all, line, widthDp, dash)) outline(c, tool, color, widthDp, d, null, LineStyle.SOLID, dash)
            return
        }
        val t = tools.get()!!
        val paint = t.stroke
        paint.color = color
        when (tool) {
            ToolKind.HIGHLIGHTER -> highlighter(c, t, color, widthDp, pts, extra)
            ToolKind.BALLPOINT -> constantPath(c, t, widthDp, pts, extra)
            ToolKind.PENCIL -> if (t.pencilAsImage) graphiteImage(c, t, color, widthDp, pts) else graphite(c, t, color, widthDp, pts, extra)
            else -> pen(c, paint, widthDp, pts, extra)
        }
    }

    private fun pen(c: Canvas, paint: Paint, widthDp: Float, pts: List<StrokePoint>, extra: StrokePoint?) {
        paint.alpha = 0xFF
        if (pts.size == 1 && extra == null) {
            paint.style = Paint.Style.FILL
            c.drawCircle(pts[0].x, pts[0].y, widthFor(widthDp, pts[0]) / 2f, paint)
            paint.style = Paint.Style.STROKE
            return
        }
        val n = pts.size + if (extra != null) 1 else 0
        var a = pts[0]
        for (i in 1 until n) {
            val b = if (i < pts.size) pts[i] else extra!!
            paint.strokeWidth = (widthFor(widthDp, a) + widthFor(widthDp, b)) / 2f
            c.drawLine(a.x, a.y, b.x, b.y, paint)
            a = b
        }
    }

    /** Un seul chemin, épaisseur constante : pas de points aux jointures, même avec une couleur translucide. */
    private fun constantPath(c: Canvas, t: Tools, widthDp: Float, pts: List<StrokePoint>, extra: StrokePoint?) {
        var p = 0f
        for (q in pts) p += q.pressure
        p /= pts.size
        val paint = t.stroke
        val w = widthDp * (0.85f + 0.15f * p)
        paint.alpha = 0xFF
        if (pts.size == 1 && extra == null) {
            paint.style = Paint.Style.FILL
            c.drawCircle(pts[0].x, pts[0].y, w / 2f, paint)
            paint.style = Paint.Style.STROKE
            return
        }
        paint.strokeWidth = w
        val path = t.path
        path.reset()
        path.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
        extra?.let { path.lineTo(it.x, it.y) }
        c.drawPath(path, paint)
    }

    // --- crayon : grain de graphite ---
    // Quelques tuiles de bruit ALPHA_8 (même bruit, seuils emboîtés : plus de pression = grain plus dense), générées une fois.
    // Trois couches : un voile gris d'un seul tenant, un grain clair sur toute la largeur, un grain dense au centre.
    // Grain opaque à bords courts : deux segments qui se recouvrent aux jointures ne se voient pas.
    // Le shader vit dans le repère page : le grain ne bouge pas avec le zoom ni avec le trait.
    private const val TILE = 256
    private const val TILE_UNITS = 0.5f // une unité page = deux pixels de tuile
    private val COVER = floatArrayOf(0.06f, 0.15f, 0.25f, 0.35f, 0.46f, 0.58f, 0.71f, 0.85f)

    private val tiles: Array<Bitmap> by lazy { makeTiles() }

    private fun makeTiles(): Array<Bitmap> {
        val rnd = Random(20240607L)
        val n = TILE * TILE
        val field = FloatArray(n)
        for ((cell, weight) in arrayOf(1 to 0.45f, 2 to 0.35f, 4 to 0.2f)) { // bruit de valeur bouclé, trois échelles
            val g = TILE / cell
            val lat = FloatArray(g * g) { rnd.nextFloat() }
            for (y in 0 until TILE) {
                val fy = y.toFloat() / cell; val y0 = fy.toInt(); val ty = fy - y0
                val sy = ty * ty * (3f - 2f * ty)
                val ra = (y0 % g) * g; val rb = ((y0 + 1) % g) * g
                for (x in 0 until TILE) {
                    val fx = x.toFloat() / cell; val x0 = fx.toInt(); val tx = fx - x0
                    val sx = tx * tx * (3f - 2f * tx)
                    val xa = x0 % g; val xb = (x0 + 1) % g
                    val top = lat[ra + xa] + (lat[ra + xb] - lat[ra + xa]) * sx
                    val bot = lat[rb + xa] + (lat[rb + xb] - lat[rb + xa]) * sx
                    field[y * TILE + x] += weight * (top + (bot - top) * sy)
                }
            }
        }
        // rang -> [0,1] uniforme : la couverture de chaque niveau est exactement celle voulue
        val sorted = field.copyOf().also { it.sort() }
        val rank = FloatArray(n) { java.util.Arrays.binarySearch(sorted, field[it]).toFloat() / (n - 1) }
        return Array(COVER.size) { k ->
            val bytes = ByteArray(n) { i -> (((COVER[k] - rank[i]) / GRAIN_EDGE + 0.5f).coerceIn(0f, 1f) * 255f).toInt().toByte() }
            Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ALPHA_8).also { it.copyPixelsFromBuffer(ByteBuffer.wrap(bytes)) }
        }
    }

    private const val GRAIN_EDGE = 0.25f

    private fun grainShaders(t: Tools): Array<BitmapShader> = t.grain ?: Array(COVER.size) { k ->
        BitmapShader(tiles[k], Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            setLocalMatrix(Matrix().apply { setScale(TILE_UNITS, TILE_UNITS) })
        }
    }.also { t.grain = it }

    /** Largeur : pression et surtout inclinaison l'élargissent. */
    private fun pencilWidth(base: Float, pressure: Float, tilt: Float) = base * (0.55f + 0.6f * pressure) * (1f + 2.4f * tilt)

    /** Niveau de grain : plus de pression = plus dense, plus d'inclinaison = plus clair ; [shift] décale la couverture. */
    private fun pencilLevel(pressure: Float, tilt: Float, shift: Float): Int {
        val cover = 0.25f + 0.6f * pressure - 0.35f * tilt + shift
        var k = 0 // couvertures croissantes : on avance tant que la suivante est plus proche
        while (k < COVER.size - 1 && abs(COVER[k + 1] - cover) < abs(COVER[k] - cover)) k++
        return k
    }

    /**
     * Voile puis grain. Le grain est tracé segment par segment : les voisins de même niveau et de même largeur
     * (au quart d'unité) forment un chemin, on ne change de shader ou d'épaisseur qu'aux frontières.
     */
    private fun graphite(c: Canvas, t: Tools, color: Int, widthDp: Float, pts: List<StrokePoint>, extra: StrokePoint?) {
        val paint = t.pencil
        val shaders = grainShaders(t)
        val n = pts.size + if (extra != null) 1 else 0
        fun at(i: Int) = if (i < pts.size) pts[i] else extra!!
        fun tiltOf(p: StrokePoint) = (p.tilt / 1.5708f).coerceIn(0f, 1f)
        val path = t.path
        path.reset()
        path.moveTo(pts[0].x, pts[0].y)
        var sumP = 0f; var sumT = 0f
        for (i in 0 until n) { val p = at(i); path.lineTo(p.x, p.y); sumP += p.pressure; sumT += tiltOf(p) }
        val avP = sumP / n; val avT = sumT / n
        val veil = 0.3f * (0.6f + 0.6f * avP) * (1f - 0.4f * avT)
        paint.shader = null; paint.colorFilter = null
        paint.color = (color and 0xFFFFFF) or ((veil * 255f).toInt().coerceIn(0, 255) shl 24)
        paint.strokeWidth = pencilWidth(widthDp, avP, avT) * 0.9f
        c.drawPath(path, paint) // un point seul : moveTo + lineTo au même endroit, l'extrémité ronde dessine un disque

        if (t.grainColor != color || t.grainFilter == null) {
            t.grainFilter = PorterDuffColorFilter(color or 0xFF000000.toInt(), PorterDuff.Mode.SRC_IN)
            t.grainColor = color
        }
        paint.color = 0xFF000000.toInt()
        paint.colorFilter = t.grainFilter
        for ((widthF, shift) in GRAIN_PASSES) {
            var key = -1
            var a = at(0)
            path.reset()
            for (i in min(1, n - 1) until n) {
                val b = at(i)
                val pr = (a.pressure + b.pressure) / 2f; val tl = (tiltOf(a) + tiltOf(b)) / 2f
                val k = pencilLevel(pr, tl, shift) shl 12 or (pencilWidth(widthDp, pr, tl) * widthF * 4f).roundToInt().coerceIn(1, 4095)
                if (k != key) {
                    if (key >= 0) flushGraphite(c, paint, shaders, path, key)
                    path.reset(); path.moveTo(a.x, a.y); key = k
                }
                path.lineTo(b.x, b.y)
                a = b
            }
            flushGraphite(c, paint, shaders, path, key)
        }
        paint.shader = null
    }

    /**
     * Dans un PDF, chaque morceau de grain deviendrait une image de toute la page : le trait entier est donc
     * dessiné dans une petite image, en transparence seule (un octet par pixel) teintée par la couleur.
     */
    private fun graphiteImage(c: Canvas, t: Tools, color: Int, widthDp: Float, pts: List<StrokePoint>) {
        val m = widthDp * 2f + 1f
        val l = pts.minOf { it.x } - m; val top = pts.minOf { it.y } - m
        val w = pts.maxOf { it.x } + m - l; val h = pts.maxOf { it.y } + m - top
        val ink = Bitmap.createBitmap(ceil(w * PDF_PX).toInt(), ceil(h * PDF_PX).toInt(), Bitmap.Config.ARGB_8888)
        val ic = Canvas(ink)
        ic.scale(PDF_PX, PDF_PX); ic.translate(-l, -top)
        graphite(ic, t, color, widthDp, pts, null)
        val alpha = ink.extractAlpha()
        t.rect.set(l, top, l + ink.width / PDF_PX, top + ink.height / PDF_PX)
        ink.recycle()
        c.drawBitmap(alpha, null, t.rect, Paint(Paint.FILTER_BITMAP_FLAG).apply { this.color = color or 0xFF000000.toInt() })
    }

    private const val PDF_PX = 2.5f // pixels par unité page : environ 240 points par pouce sur une page A4

    private val GRAIN_PASSES = arrayOf(1.1f to -0.25f, 0.65f to 0f)

    private fun flushGraphite(c: Canvas, paint: Paint, shaders: Array<BitmapShader>, path: Path, key: Int) {
        paint.shader = shaders[key shr 12]
        paint.strokeWidth = (key and 0xFFF) / 4f
        c.drawPath(path, paint)
    }

    private fun highlighter(c: Canvas, t: Tools, color: Int, widthDp: Float, pts: List<StrokePoint>, extra: StrokePoint?) {
        val paint = t.stroke
        val a = color ushr 24
        paint.alpha = if (a == 0xFF) 0x66 else a // anciens traits : alpha opaque dans la couleur
        paint.strokeWidth = widthDp
        paint.strokeCap = Paint.Cap.SQUARE
        // Une forme reconnue a peu de points très espacés et des angles vifs : le lissage les arrondirait.
        var gap = 0f
        for (i in 1 until pts.size) gap = max(gap, hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y))
        val smooth = gap <= SMOOTH_MAX_GAP
        val path = t.path
        path.reset()
        path.moveTo(pts[0].x, pts[0].y)
        if (smooth) {
            for (i in 1 until pts.size) {
                val p = pts[i - 1]; val q = pts[i]
                path.quadTo(p.x, p.y, (p.x + q.x) / 2f, (p.y + q.y) / 2f)
            }
            pts.last().let { path.lineTo(it.x, it.y) }
        } else {
            for (i in 1 until pts.size) path.lineTo(pts[i].x, pts[i].y)
            paint.strokeJoin = Paint.Join.MITER
        }
        extra?.let { path.lineTo(it.x, it.y) }
        if (pts.size == 1 && extra == null) path.lineTo(pts[0].x + 0.01f, pts[0].y)
        c.drawPath(path, paint)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }

    private const val SMOOTH_MAX_GAP = 12f

    /** Épaisseur selon la pression et l'inclinaison du stylet (tilt en radians, 0..π/2). */
    private fun widthFor(base: Float, p: StrokePoint): Float =
        base * (0.35f + 0.65f * p.pressure) * (1f + 0.6f * (p.tilt / 1.5708f).coerceIn(0f, 1f))

    /** Copie de la vignette [from] avec les traits [ink] en plus. */
    fun addInk(from: Bitmap, page: Page, ink: List<Stroke>): Bitmap {
        val bmp = from.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(bmp)
        c.scale(bmp.width / PAGE_W, bmp.height / page.style.h)
        for (s in ink) drawStroke(c, s)
        return bmp
    }

    /** [closed] : montre les commentaires réglés ; seul le canevas le demande, pour son aperçu pendant le défilement. */
    fun thumbnail(page: Page, widthPx: Int, imageOf: (String) -> Bitmap?, background: Bitmap? = null, closed: Boolean = false): Bitmap {
        val ph = page.style.h
        val h = (widthPx * ph / PAGE_W).roundToInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(widthPx / PAGE_W, h / ph)
        draw(c, page, imageOf, background = background, closed = closed)
        return bmp
    }
}
