package fr.plumier.notes.editor

import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.model.isInk

internal const val MAX_PENS = 12

/** Stylo tout prêt de la barre simple. [color] garde l'opacité du surligneur ; [line] ne le concerne pas. */
data class PenPreset(val tool: ToolKind, val color: Int, val widthDp: Float, val line: LineStyle) {
    /** Vrai si [t] est exactement ce stylo « en main ». */
    fun matches(t: ToolState) = t.tool == tool && t.color == color && t.widthDp == widthDp &&
        (tool == ToolKind.HIGHLIGHTER || t.line == line)

    fun applyTo(t: ToolState): ToolState =
        if (tool == ToolKind.HIGHLIGHTER) t.copy(tool = tool, hlColor = color, hlWidth = widthDp)
        else t.copy(tool = tool, pen = tool, penColor = color, penWidth = widthDp, line = line)
}

/** Les stylos préréglés et l'index de l'actif. */
data class PenBox(val pens: List<PenPreset>, val active: Int) {
    val current get() = pens[active]

    fun select(i: Int) = if (i in pens.indices) copy(active = i) else this

    /** Recopie dans l'actif ce qui a changé, seulement s'il était en main avant et reste un stylo après. */
    fun follow(old: ToolState, new: ToolState): PenBox {
        if (!current.matches(old) || !new.tool.isInk) return this
        val line = if (new.tool == ToolKind.HIGHLIGHTER) current.line else new.line
        val p = PenPreset(new.tool, new.color, new.widthDp, line)
        return if (p == current) this else copy(pens = pens.mapIndexed { i, x -> if (i == active) p else x })
    }

    fun add(p: PenPreset = current) = if (pens.size >= MAX_PENS) this else PenBox(pens + p, pens.size)

    fun remove(i: Int): PenBox {
        if (pens.size <= 1 || i !in pens.indices) return this
        val left = pens.filterIndexed { n, _ -> n != i }
        return PenBox(left, (if (i < active) active - 1 else active).coerceAtMost(left.lastIndex))
    }
}

internal val defaultPens = listOf(
    PenPreset(ToolKind.PEN, 0xFF1B1B1F.toInt(), 3f, LineStyle.SOLID),
    PenPreset(ToolKind.BALLPOINT, 0xFF1D4ED8.toInt(), 2f, LineStyle.SOLID),
    PenPreset(ToolKind.BALLPOINT, 0xFFDC2626.toInt(), 2f, LineStyle.SOLID),
    PenPreset(ToolKind.PENCIL, 0xFF6B7280.toInt(), 2f, LineStyle.SOLID),
    PenPreset(ToolKind.HIGHLIGHTER, 0x66FACC15, 14f, LineStyle.SOLID),
)

internal fun encodePens(pens: List<PenPreset>) = pens.joinToString(";") { "${it.tool.name},${it.color},${it.widthDp},${it.line.name}" }

/** Lecture tolérante : une entrée illisible est ignorée ; s'il ne reste rien, les stylos par défaut. */
internal fun decodePens(s: String?): List<PenPreset> = s.orEmpty().split(';').mapNotNull { entry ->
    runCatching {
        val (tool, color, width, line) = entry.split(',')
        PenPreset(ToolKind.valueOf(tool), color.toInt(), width.toFloat(), LineStyle.valueOf(line))
            .takeIf { it.tool.isInk && it.widthDp in 0.5f..60f }
    }.getOrNull()
}.take(MAX_PENS).ifEmpty { defaultPens }
