package fr.plumier.notes.text

import java.text.Normalizer

/** Recherche dans le texte des pages : tout est replié (sans accents ni casse) avant de comparer. */
object TextSearch {
    /** Sans accents ni casse, un caractère replié par caractère d'origine : les positions restent valables. */
    fun fold(s: String): String {
        val out = StringBuilder(s.length)
        for (c in s) out.append(foldChar(c))
        return out.toString()
    }

    private fun foldChar(c: Char): Char {
        if (c.code < 128) return c.lowercaseChar()
        // un caractère accentué se décompose en lettre + marques ; on garde la lettre seule
        val base = Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0]
        return if (Character.getType(base) == Character.NON_SPACING_MARK.toInt()) c.lowercaseChar() else base.lowercaseChar()
    }

    /** Mots de [query] repliés, sans vide ni doublon. */
    fun words(query: String): List<String> =
        query.split(SPACES).map { fold(it) }.filter { it.isNotEmpty() }.distinct()

    /** Tous les mots sont présents ; une liste vide donne vrai. */
    fun matches(folded: String, words: List<String>): Boolean = words.all { folded.contains(it) }

    class Snippet(val text: String, val ranges: List<IntRange>)

    /** Extrait d'environ [size] caractères autour du premier mot trouvé, retours à la ligne aplatis, « … » si coupé ; null si aucun mot n'y est. */
    fun snippet(text: String, words: List<String>, size: Int = 90): Snippet? {
        val folded = fold(text)
        var first = -1; var firstLen = 0
        for (w in words) {
            if (w.isEmpty()) continue
            val i = folded.indexOf(w)
            if (i >= 0 && (first < 0 || i < first)) { first = i; firstLen = w.length }
        }
        if (first < 0) return null
        var start = minOf(first, (first - (size - firstLen) / 2).coerceIn(0, maxOf(0, text.length - size)))
        var end = minOf(text.length, maxOf(start + size, first + firstLen))
        // pas d'espaces en bordure, sans jamais rogner le mot trouvé
        while (start < first && text[start].isWhitespace()) start++
        while (end > first + firstLen && text[end - 1].isWhitespace()) end--
        val head = if (start > 0) "…" else ""
        val flat = text.substring(start, end).map { if (it.isWhitespace()) ' ' else it }.joinToString("")
        val tail = if (end < text.length) "…" else ""
        val window = folded.substring(start, end)
        val ranges = ArrayList<IntRange>()
        for (w in words) {
            if (w.isEmpty()) continue
            var i = window.indexOf(w)
            while (i >= 0) {
                ranges.add(head.length + i until head.length + i + w.length)
                i = window.indexOf(w, i + w.length)
            }
        }
        return Snippet(head + flat + tail, merge(ranges))
    }

    /** Ordonne les zones et fusionne celles qui se touchent ou se chevauchent (deux mots côte à côte, ou l'un dans l'autre). */
    private fun merge(ranges: List<IntRange>): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (r in ranges.sortedBy { it.first }) {
            val last = out.lastOrNull()
            if (last != null && r.first <= last.last + 1) out[out.lastIndex] = last.first..maxOf(last.last, r.last) else out.add(r)
        }
        return out
    }

    private val SPACES = Regex("\\s+")
}
