package fr.plumier.notes.ai

/** Texte en ligne. [ref] > 0 : renvoi `[[p3]]` à la page de ref 3 (alors [text] est vide). */
data class Span(val text: String, val bold: Boolean = false, val italic: Boolean = false, val ref: Int = 0)

sealed interface Block {
    data class Heading(val level: Int, val spans: List<Span>) : Block
    data class Para(val spans: List<Span>) : Block
    /** [marker] : « • » ou « 3. » ; [depth] : 0 à 4. */
    data class Item(val depth: Int, val marker: String, val spans: List<Span>) : Block
    /** [header] : la première ligne est un en-tête. */
    data class Table(val header: Boolean, val rows: List<List<List<Span>>>) : Block
}

/** Nom d'un renvoi, par exemple « p. 3 ». */
typealias RefLabel = (Int) -> String

/** Markdown simple : titres #, listes, **gras**, *italique*, `code`, tableaux |, `[[p3]]`. Tout le reste reste du texte. */
object Markup {
    private val HEADING = Regex("""^(#{1,6})\s+(.*)$""")
    private val ITEM = Regex("""^(\s*)([-*+•]|\d+[.)])\s+(.*)$""")
    private val RULE = Regex("""^\s*([-*_])(\s*\1){2,}\s*$""")
    private val SEP = Regex("""^:?-+:?$""")
    private val INLINE = Regex("""\[\[p(\d+)]]|\*\*(\S(?:.*?\S)?)\*\*|\*(\S(?:.*?\S)?)\*|`([^`]+)`""")

    val defaultRef: RefLabel = { "p. $it" }

    fun parse(markdown: String): List<Block> {
        val out = ArrayList<Block>()
        val para = StringBuilder()
        fun flush() {
            if (para.isNotEmpty()) { out += Block.Para(inline(para.toString())); para.setLength(0) }
        }
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var fence = false
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trimEnd()
            val t = line.trim()
            if (t.startsWith("```")) { flush(); fence = !fence; i++; continue }
            if (fence) { if (t.isNotEmpty()) out += Block.Para(listOf(Span(line))); i++; continue }
            if (t.isEmpty() || RULE.matches(line)) { flush(); i++; continue }
            if (t.startsWith("|")) {
                flush()
                var j = i
                while (j < lines.size && lines[j].trim().startsWith("|")) j++
                out += table(lines.subList(i, j))
                i = j
                continue
            }
            val h = HEADING.find(t)
            val m = ITEM.find(line)
            when {
                h != null -> { flush(); out += Block.Heading(h.groupValues[1].length, inline(h.groupValues[2])) }
                m != null -> {
                    flush()
                    val depth = (m.groupValues[1].replace("\t", "    ").length / 2).coerceAtMost(4)
                    val mark = m.groupValues[2]
                    out += Block.Item(depth, if (mark[0].isDigit()) mark.trimEnd(')', '.') + "." else "•", inline(m.groupValues[3]))
                }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(t) }
            }
            i++
        }
        flush()
        return out
    }

    private fun table(lines: List<String>): Block.Table {
        var rows = lines.map { l -> l.trim().trim('|').split('|').map { it.trim() } }
        val header = rows.size >= 2 && rows[1].all { SEP.matches(it) }
        if (header) rows = listOf(rows[0]) + rows.drop(2)
        return Block.Table(header, rows.map { r -> r.map { inline(it) } })
    }

    fun inline(s: String): List<Span> {
        val out = ArrayList<Span>()
        var last = 0
        for (m in INLINE.findAll(s)) {
            if (m.range.first > last) out += Span(s.substring(last, m.range.first))
            val g = m.groupValues
            out += when {
                g[1].isNotEmpty() -> Span("", ref = g[1].toIntOrNull() ?: 0)
                g[2].isNotEmpty() -> Span(g[2], bold = true)
                g[3].isNotEmpty() -> Span(g[3], italic = true)
                else -> Span(g[4])
            }
            last = m.range.last + 1
        }
        if (last < s.length) out += Span(s.substring(last))
        return out
    }

    /** Texte brut : les renvois deviennent « (p. 3) » (ou ce que donne [refs]). */
    fun plain(spans: List<Span>, refs: RefLabel = defaultRef): String =
        spans.joinToString("") { if (it.ref > 0) "(${refs(it.ref)})" else it.text }
}
