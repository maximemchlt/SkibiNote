package fr.plumier.notes.canvas

import fr.plumier.notes.geometry.Box
import fr.plumier.notes.geometry.TextHeight
import fr.plumier.notes.geometry.boxOf
import fr.plumier.notes.geometry.plotCorners
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.ToolKind

/** Zone couverte par l'encre d'un trait : un crayon très incliné déborde de plus de deux fois son épaisseur. */
fun inkBox(s: Stroke): Box {
    val b = s.bounds(); val m = s.widthDp * 2.2f + 1f
    val box = Box(b[0] - m, b[1] - m, b[2] + m, b[3] + m)
    val frame = if (s.plot == null) null else plotCorners(s)
    return if (frame == null) box else box.union(Box(frame.l - m, frame.t - m, frame.r + m, frame.b + m))
}

/**
 * Écart entre une page déjà dessinée et son état actuel.
 * [damage] : zones à redessiner. [added] : éléments nouveaux ou modifiés, absents de l'image déjà dessinée.
 * [onTop] : il n'y a que des traits ajoutés par-dessus tout le reste, les dessiner suffit.
 */
class PageDiff(val damage: List<Box>, val added: Items, val onTop: Boolean)

/** De [a] (sans les ids [skipA]) vers [b] (sans [skipB]), de même style. null si rien ne change à l'écran. */
fun pageDiff(a: Page, skipA: Set<Long>, b: Page, skipB: Set<Long>, height: TextHeight): PageDiff? {
    if (a === b && skipA == skipB) return null
    val damage = ArrayList<Box>()

    /** Éléments de [new] absents de [old] ou différents ; marque les deux emplacements. */
    fun <T> compare(old: List<T>, new: List<T>, id: (T) -> Long, box: (T) -> Box): List<T> {
        if (old === new && skipA == skipB) return emptyList()
        val left = HashMap<Long, T>(old.size * 2)
        for (e in old) if (id(e) !in skipA) left[id(e)] = e
        val added = ArrayList<T>()
        for (e in new) {
            if (id(e) in skipB) continue
            val was = left.remove(id(e))
            if (was === e || was == e) continue
            if (was != null) damage.add(box(was))
            damage.add(box(e)); added.add(e)
        }
        for (e in left.values) damage.add(box(e))
        return added
    }

    val images = compare(a.images, b.images, { it.id }, { boxOf(it) })
    val texts = compare(a.texts, b.texts, { it.id }, { boxOf(it, height) })
    val clean = damage.isEmpty()
    val strokes = compare(a.strokes, b.strokes, { it.id }, ::inkBox)
    if (damage.isEmpty()) return null
    // une seule zone par trait ajouté : ni retrait ni modification ; et les ajouts sont les derniers traits visibles
    val onTop = clean && damage.size == strokes.size && b.texts.all { it.id in skipB } &&
        b.strokes.asReversed().asSequence().filter { it.id !in skipB }.take(strokes.size).toList().asReversed() == strokes
    return PageDiff(damage, Items(strokes, images, texts), onTop)
}

/** Travail pour redessiner ces zones, en points de trait à tracer (le grain du crayon compte triple). */
fun redrawCost(p: Page, skip: Set<Long>, zones: List<Box>): Int {
    var n = 0
    for (s in p.strokes) {
        if (s.id in skip) continue
        val b = inkBox(s)
        for (z in zones) if (b.l < z.r && b.r > z.l && b.t < z.b && b.b > z.t) n += s.points.size * if (s.tool == ToolKind.PENCIL) 3 else 1
    }
    return n
}
