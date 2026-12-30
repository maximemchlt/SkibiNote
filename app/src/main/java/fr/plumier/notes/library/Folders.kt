package fr.plumier.notes.library

import java.text.Collator
import java.util.Locale

/** Un dossier est un chemin « Maths/Algèbre » ; "" est la racine. */
object Folders {
    const val SEP = '/'

    /** Segments nettoyés (trim, vides ôtés), rejoints par '/'. */
    fun clean(path: String): String = path.split(SEP).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(SEP.toString())

    fun parent(path: String): String = path.substringBeforeLast(SEP, "")

    fun name(path: String): String = path.substringAfterLast(SEP)

    fun join(parent: String, name: String): String = clean("$parent$SEP$name")

    /** [path] est [root] ou dedans ; tout est dans "". */
    fun within(path: String, root: String): Boolean = root.isEmpty() || path == root || path.startsWith(root + SEP)

    /** Tous les dossiers, ancêtres compris, sans "" et sans doublon, triés (français, sans casse ni accents). */
    fun all(paths: Collection<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (p in paths) {
            var cur = clean(p)
            while (cur.isNotEmpty()) { out.add(cur); cur = parent(cur) }
        }
        val collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }
        return out.sortedWith(collator)
    }

    fun children(all: List<String>, parent: String): List<String> = all.filter { parent(it) == parent }

    /** Nouveau chemin de [path] quand [from] devient [to] ; inchangé si [path] n'est pas dans [from]. */
    fun moved(path: String, from: String, to: String): String = when {
        path == from -> to
        path.startsWith(from + SEP) -> join(to, path.substring(from.length + 1))
        else -> path
    }
}
