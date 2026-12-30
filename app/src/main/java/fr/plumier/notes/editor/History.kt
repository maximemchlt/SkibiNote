package fr.plumier.notes.editor

import fr.plumier.notes.model.Change
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle

/** Sur une page : [removed] disparaît, [added] apparaît. Un id présent des deux côtés est une modification. */
data class PageEdit(val pageId: Long, val removed: Items = Items(), val added: Items = Items())

/** Action annulable : sait produire ses changements dans les deux sens. */
sealed interface Action {
    fun forward(): List<Change>
    fun backward(): List<Change>
    /** Version sans ce qui touche [pageId] ; null s'il ne reste rien. */
    fun without(pageId: Long): Action?
    /** Points de trait retenus en mémoire par cette action. */
    val weight: Int get() = 0

    /** Ajout, gomme, lasso, collage, texte, photo : tout est un remplacement d'éléments, sur une ou plusieurs pages. */
    data class Edit(val parts: List<PageEdit>) : Action {
        override fun forward() = parts.flatMap { swap(it.pageId, it.removed, it.added) }
        override fun backward() = parts.flatMap { swap(it.pageId, it.added, it.removed) }
        override fun without(pageId: Long) = parts.filter { it.pageId != pageId }.takeIf { it.isNotEmpty() }?.let { Edit(it) }
        override val weight: Int by lazy { parts.sumOf { p -> p.removed.strokes.sumOf { it.points.size } + p.added.strokes.sumOf { it.points.size } } }

        private fun swap(pageId: Long, out: Items, into: Items): List<Change> = buildList {
            val gone = out.ids - into.ids
            if (gone.isNotEmpty()) add(Change.Delete(pageId, gone))
            if (!into.isEmpty) add(Change.Put(pageId, into))
        }
    }

    data class Style(val pageId: Long, val old: PageStyle, val new: PageStyle) : Action {
        override fun forward() = listOf(Change.Style(pageId, new))
        override fun backward() = listOf(Change.Style(pageId, old))
        override fun without(pageId: Long) = if (pageId == this.pageId) null else this
    }
}

/** Nouvelles pages + ce qu'il faut écrire dans la base. */
class Applied(val pages: List<Page>, val changes: List<Change>)

/** Au plus [limit] actions et environ [maxPoints] points : de gros collages ne doivent pas remplir la mémoire. La dernière action reste toujours. */
class History(private val limit: Int = 200, private val maxPoints: Int = 2_000_000) {
    private val undos = ArrayDeque<Action>()
    private val redos = ArrayDeque<Action>()

    val canUndo get() = undos.isNotEmpty()
    val canRedo get() = redos.isNotEmpty()

    fun push(a: Action, pages: List<Page>): Applied {
        undos.addLast(a)
        var points = undos.sumOf { it.weight.toLong() }
        while (undos.size > 1 && (undos.size > limit || points > maxPoints)) points -= undos.removeFirst().weight
        redos.clear()
        return pages.applied(a.forward())
    }

    fun undo(pages: List<Page>): Applied? {
        val a = undos.removeLastOrNull() ?: return null
        redos.addLast(a)
        return pages.applied(a.backward())
    }

    fun redo(pages: List<Page>): Applied? {
        val a = redos.removeLastOrNull() ?: return null
        undos.addLast(a)
        return pages.applied(a.forward())
    }

    /** À appeler quand une page est supprimée : ses actions ne peuvent plus être rejouées. */
    fun purgePage(pageId: Long) {
        for (s in listOf(undos, redos)) {
            val kept = s.mapNotNull { it.without(pageId) }
            s.clear(); s.addAll(kept)
        }
    }
}

fun List<Page>.applied(changes: List<Change>) = Applied(changes.fold(this) { p, c -> p.applyChange(c) }, changes)

// Les pages inchangées gardent la même instance : l'interface ne recalcule que ce qui a bougé.
private fun List<Page>.applyChange(c: Change): List<Page> = when (c) {
    is Change.Put -> map { p ->
        if (p.id != c.pageId) p else p.copy(
            strokes = p.strokes.put(c.items.strokes, { it.id }, compareBy({ it.z }, { it.id })),
            images = p.images.put(c.items.images, { it.id }, compareBy { it.id }),
            texts = p.texts.put(c.items.texts, { it.id }, compareBy { it.id }),
        )
    }
    is Change.Delete -> map { p ->
        if (p.id != c.pageId) p else p.copy(
            strokes = p.strokes.drop(c.ids) { it.id },
            images = p.images.drop(c.ids) { it.id },
            texts = p.texts.drop(c.ids) { it.id },
        )
    }
    is Change.Style -> map { if (it.id == c.pageId) it.copy(style = c.style) else it }
}

// Listes sans changement rendues telles quelles : le canevas compare par référence.
private fun <T> List<T>.drop(ids: Set<Long>, id: (T) -> Long): List<T> = if (none { id(it) in ids }) this else filter { id(it) !in ids }

private fun <T> List<T>.put(items: List<T>, id: (T) -> Long, order: Comparator<T>): List<T> {
    if (items.isEmpty()) return this
    val kept = drop(items.mapTo(HashSet(), id), id)
    // cas courant : un nouveau trait se pose en dernier, sans tri
    if (items.size == 1 && (kept.isEmpty() || order.compare(kept.last(), items[0]) < 0)) return kept + items[0]
    return (kept + items).sortedWith(order)
}
