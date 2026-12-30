package fr.plumier.notes.text

import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.isPen
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * Regroupe les traits d'écriture en lignes, de haut en bas, puis de gauche à droite.
 * Le surligneur et les énormes tracés (dessins) sont ignorés. Tout est relatif à la hauteur médiane d'un trait.
 */
object InkLines {
    private class Box(val stroke: Stroke) {
        val minX: Float; val maxX: Float; val minY: Float; val maxY: Float
        init {
            var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
            for (p in stroke.points) { x0 = minOf(x0, p.x); x1 = max(x1, p.x); y0 = minOf(y0, p.y); y1 = max(y1, p.y) }
            minX = x0; maxX = x1; minY = y0; maxY = y1
        }
        val w get() = maxX - minX
        val h get() = maxY - minY
        val cx get() = (minX + maxX) / 2
        val cy get() = (minY + maxY) / 2
        var line = -1
        var mark = false

        /** Distance du point au rectangle du trait (0 s'il est dedans). */
        fun distance(px: Float, py: Float) = hypot(max(max(minX - px, px - maxX), 0f), max(max(minY - py, py - maxY), 0f))
    }

    private class Line(val index: Int) {
        val boxes = ArrayList<Box>()
        var right = -Float.MAX_VALUE
        /** Hauteur de référence : médiane des derniers traits, qui suit la pente de l'écriture sans suivre un jambage. */
        var ref = 0f
        fun add(b: Box) {
            boxes.add(b)
            right = max(right, b.maxX)
            ref = median(boxes.takeLast(RECENT).map { it.cy })
        }
    }

    fun group(strokes: List<Stroke>): List<List<Stroke>> {
        val pen = strokes.filter { it.tool.isPen && it.points.isNotEmpty() }.map { Box(it) }
        if (pen.isEmpty()) return emptyList()
        val med = median(pen.map { it.h })
        val boxes = pen.filter { !(it.h > HUGE_RATIO * med && it.h > HUGE_MIN) }
        if (boxes.isEmpty()) return emptyList()
        val unit = max(median(boxes.map { it.h }), MIN_UNIT)
        // petits traits (points des i, accents, virgules) : rattachés ensuite à la ligne la plus proche
        var (marks, body) = boxes.partition { max(it.w, it.h) < MARK_RATIO * unit }
        if (body.isEmpty()) { body = boxes; marks = emptyList() }
        for (m in marks) m.mark = true

        val lines = ArrayList<Line>()
        for (b in body.sortedBy { it.minX }) {
            // un trait appartient à la ligne dont la bande recouvre le mieux sa hauteur : un jambage garde sa ligne même s'il touche la suivante
            var best: Line? = null; var bestOv = 0f; var bestD = 0f
            for (l in lines) {
                if (b.minX - l.right > GAP_RATIO * unit) continue // trop loin à droite : autre colonne
                val band = BAND_RATIO * unit
                // ligne à peine commencée par une grande lettre (l, b, majuscule) : son centre est trop haut, on prend sa vraie hauteur
                val young = l.boxes.size <= YOUNG
                val low = if (young) max(l.ref + band, l.boxes.maxOf { it.maxY }) else l.ref + band
                val high = if (young) minOf(l.ref - band, l.boxes.minOf { it.minY }) else l.ref - band
                val ov = minOf(b.maxY, low) - max(b.minY, high)
                if (ov < OVERLAP_RATIO * minOf(b.h, unit)) continue
                val d = abs(b.cy - l.ref)
                if (best == null || ov > bestOv || (ov == bestOv && d < bestD)) { best = l; bestOv = ov; bestD = d }
            }
            val l = best ?: Line(lines.size).also { lines.add(it) }
            l.add(b)
            b.line = l.index
        }
        for (m in marks) {
            var best: Box? = null; var bestD = Float.MAX_VALUE
            for (b in body) {
                val d = b.distance(m.cx, m.cy)
                if (d < bestD) { best = b; bestD = d }
            }
            // sans toucher à ref ni right : seuls les vrais traits définissent la ligne
            lines[best!!.line].boxes.add(m)
        }

        // lignes de haut en bas ; deux lignes à la même hauteur (colonnes) de gauche à droite
        val rows = ArrayList<MutableList<Line>>()
        var anchor = 0f
        for (l in lines.sortedBy { it.ref }) {
            if (rows.isNotEmpty() && l.ref - anchor <= ROW_RATIO * unit) rows.last().add(l) else { rows.add(mutableListOf(l)); anchor = l.ref }
        }
        return rows.flatMap { row -> row.sortedBy { l -> l.boxes.minOf { it.minX } } }
            .map { l -> l.boxes.sortedWith(compareBy({ if (it.mark) it.cx else it.minX }, { it.stroke.id })).map { it.stroke } }
    }

    private fun median(v: List<Float>): Float = v.sorted().let { it[it.size / 2] }

    private const val RECENT = 5
    private const val YOUNG = 2
    private const val MIN_UNIT = 6f
    private const val HUGE_RATIO = 4f
    private const val HUGE_MIN = 200f
    private const val MARK_RATIO = 0.45f
    private const val BAND_RATIO = 0.6f
    private const val OVERLAP_RATIO = 0.4f
    private const val GAP_RATIO = 3f
    private const val ROW_RATIO = 0.5f
}
