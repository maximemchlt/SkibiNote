package fr.plumier.notes.text

import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.isPen
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Repère un calcul écrit à la main, par la seule géométrie, avant de lancer la reconnaissance. Unités page. */
object InkCalc {
    /** [strokes] : ce qui précède le « = », dans l'ordre d'écriture. [left]..[bottom] : boîte du « = ». [height] : hauteur d'écriture. */
    class Found(
        val strokes: List<Stroke>, val left: Float, val top: Float, val right: Float, val bottom: Float, val height: Float,
        /** Non null : fraction, exposant, racine ou intégrale, à lire groupe par groupe. */
        val layout: List<InkLayout.Part>? = null,
    )

    private class Box(val s: Stroke) {
        private val b = s.bounds()
        val l = b[0]; val t = b[1]; val r = b[2]; val bot = b[3]
        val w get() = r - l
        val h get() = bot - t
        val cy get() = (t + bot) / 2
    }

    private fun isBar(b: Box): Boolean {
        if (b.w < MIN_BAR || b.w > MAX_BAR || b.h > FLAT * b.w) return false
        var length = 0f
        val p = b.s.points
        for (i in 1 until p.size) length += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return length <= STRAIGHT * b.w // un zigzag ou une rature plate n'est pas une barre
    }

    private fun isEquals(a: Box, b: Box): Boolean {
        val wide = max(a.w, b.w)
        return min(a.w, b.w) >= 0.5f * wide && min(a.r, b.r) - max(a.l, b.l) >= 0.5f * min(a.w, b.w) &&
            abs(a.cy - b.cy) in MIN_GAP..wide * 1.2f
    }

    fun find(strokes: List<Stroke>, last: Stroke): Found? {
        if (!last.tool.isPen || last.points.isEmpty()) return null
        val bar = Box(last)
        if (!isBar(bar)) return null
        val pen = strokes.filter { it.tool.isPen && it.points.isNotEmpty() && it.id != last.id }.map { Box(it) }
        val other = pen.sortedByDescending { it.s.id }.take(RECENT).firstOrNull { isBar(it) && isEquals(it, bar) } ?: return null

        val left = min(bar.l, other.l); val right = max(bar.r, other.r)
        val top = min(bar.t, other.t); val bottom = max(bar.bot, other.bot)
        val cy = (top + bottom) / 2
        val eqW = right - left
        val huge = max(6 * eqW, 120f)

        // de proche en proche vers la gauche ; la hauteur d'écriture se précise avec les traits trouvés
        var h = max(max(eqW * 1.2f, (bottom - top) * 2), 16f)
        var edge = left
        val rest = pen.filter { it !== other && it.h <= huge && it.w <= huge }.toMutableList()
        val line = ArrayList<Box>()
        while (true) {
            val next = rest.filter {
                (it.l + it.r) / 2 < left && edge - it.r <= GAP * max(h, it.h) && // un exposant peut séparer le « = » d'un grand chiffre
                    abs(it.cy - cy) <= BAND * h
            }
            if (next.isEmpty()) break
            rest.removeAll(next)
            line.addAll(next)
            edge = min(edge, next.minOf { it.l })
            h = max(h, next.maxOf { it.h })
        }
        if (line.isEmpty()) return null

        // numérateurs, dénominateurs, bornes et exposants débordent de la bande : on les rattache de proche en proche
        val u = InkLayout.unit(line.map { InkLayout.Box(it.s) }, h)
        while (true) {
            val more = rest.filter { s -> (s.l + s.r) / 2 < left && line.any { belongs(s, it, u) } }
            if (more.isEmpty()) break
            rest.removeAll(more)
            line.addAll(more)
        }
        val height = max(line.maxOf { it.h }, bottom - top)

        if (pen.any { it !== other && it.l >= right - 0.25f * eqW && it.l - right <= GAP * height && abs(it.cy - cy) <= BAND * height }) return null

        // barre avec de l'encre juste au-dessus et juste au-dessous : une fraction, que la lecture en ligne prendrait pour un « - »
        val fraction = line.any { f ->
            if (f.h > FLAT * f.w) return@any false
            val near = pen.filter { it !== f && min(it.r, f.r) > max(it.l, f.l) && max(it.w, it.h) > 0.25f * h } // les points d'un « ÷ » ne comptent pas
            near.any { it.bot < f.cy && f.cy - it.bot <= h } && near.any { it.t > f.cy && it.t - f.cy <= h }
        }
        val strokes = line.map { it.s }.sortedBy { it.id }
        val parts = InkLayout.analyze(strokes) ?: return null
        val structured = parts.any { it !is InkLayout.Part.Text }
        if (fraction && !structured) return null

        val writing = if (structured) InkLayout.unit(line.map { InkLayout.Box(it.s) }, height) else height
        return Found(strokes, left, top, right, bottom, writing, parts.takeIf { structured })
    }

    /** [s] fait-il partie de la même construction que [f] (fraction, intégrale, racine ou exposant) ? */
    private fun belongs(s: Box, f: Box, u: Float): Boolean {
        val cx = (s.l + s.r) / 2
        val apart = max(s.t, f.t) - min(s.bot, f.bot)
        val box = InkLayout.Box(f.s)
        if (f.h <= FLAT * f.w && f.w >= MIN_BAR && cx >= f.l && cx <= f.r && apart <= u) return true
        if (InkLayout.isIntegral(box, u) && cx >= f.l - 0.5f * f.w - 0.3f * u && cx <= f.r + 1.5f * u && apart <= u) return true
        if (InkLayout.radicalBar(box) != null && cx >= f.l && cx <= f.r && s.cy >= f.t && s.cy <= f.bot + 0.3f * u) return true
        return s.h <= 1.1f * u && f.h >= 0.5f * u && s.l >= (f.l + f.r) / 2 && s.l - f.r <= u &&
            s.bot >= f.t - 0.2f * u && s.bot <= f.cy
    }

    private const val MIN_BAR = 5f
    private const val MAX_BAR = 120f
    private const val FLAT = 0.35f
    private const val STRAIGHT = 1.3f
    private const val MIN_GAP = 2f
    private const val RECENT = 3
    private const val GAP = 1.5f
    private const val BAND = 0.8f
}
