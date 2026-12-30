package fr.plumier.notes.ai

import fr.plumier.notes.text.TextSearch
import kotlin.math.abs

/** Choix des pages à envoyer : pur, donc testable. */
object PagePick {
    const val TEXT_MAX = 200_000

    /** Les [n] indices les plus proches de [current] parmi [size] pages, du plus proche au plus loin (à égalité, le plus petit d'abord). */
    fun around(current: Int, size: Int, n: Int): List<Int> =
        (0 until size).sortedWith(compareBy({ abs(it - current) }, { it })).take(n)

    /**
     * Mots utiles de la question, 8 au plus : repliés, sans ponctuation ni pluriel, d'au moins 4 lettres
     * (à défaut les plus courts : « ADN », « pH »).
     */
    fun words(question: String): List<String> {
        val all = TextSearch.words(question.replace(NOT_WORD, " "))
            .map { if (it.length >= 5) it.trimEnd('s', 'x') else it }.filter { it.length >= 2 && it !in SMALL }.distinct()
        return all.filter { it.length >= 4 }.ifEmpty { all }.take(8)
    }

    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")
    private val SMALL = setOf("le", "la", "les", "un", "une", "des", "du", "de", "et", "ou", "au", "aux", "en", "est", "ce", "ces", "cet", "que", "qui", "qu", "il", "elle", "on", "je", "tu", "ma", "mes", "mon", "sa", "ses", "son", "sur", "par", "pas", "ne")

    /** [perWord] : pour chaque mot, les pages qui le contiennent. Classe par nombre de mots trouvés, puis par ordre d'apparition. */
    fun rank(perWord: List<List<Long>>, limit: Int): List<Long> {
        val score = LinkedHashMap<Long, Int>()
        for (pages in perWord) for (p in pages.distinct()) score[p] = (score[p] ?: 0) + 1
        return score.entries.sortedByDescending { it.value }.map { it.key }.take(limit)
    }

    /** Coupe [text] pour qu'il tienne dans [left] caractères. */
    fun cut(text: String, left: Int): String = if (text.length <= left) text else text.take(maxOf(0, left))
}
