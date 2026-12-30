package fr.plumier.notes.ui

/** Où le curseur arrive (et où va le texte sélectionné) dans une touche rapide. */
private const val HERE = '§'

/** Remplace la sélection [start]..[end] de [text] par [snippet] ; renvoie le texte et la position du curseur. */
internal fun insertSnippet(text: String, start: Int, end: Int, snippet: String): Pair<String, Int> {
    val a = minOf(start, end)
    val b = maxOf(start, end)
    val picked = text.substring(a, b)
    val mark = snippet.indexOf(HERE)
    val piece = if (mark < 0) snippet else snippet.replace(HERE.toString(), picked)
    val cursor = a + if (mark < 0) piece.length else mark + picked.length
    return text.substring(0, a) + piece + text.substring(b) to cursor
}
