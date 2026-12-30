package fr.plumier.notes.editor

import fr.plumier.notes.geometry.unturned
import fr.plumier.notes.model.ItemKind
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.ui.InsertAt
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val RECENT_SHOWN = 4

/** Index où insérer, la page courante étant [current] sur [count]. */
internal fun insertionIndex(at: InsertAt, current: Int, count: Int) = when (at) {
    InsertAt.BEFORE -> current
    InsertAt.AFTER -> current + 1
    InsertAt.LAST -> count
}.coerceIn(0, count)

/** Éléments de la page des sortes [kinds]. */
internal fun Page.itemsOf(kinds: Set<ItemKind>) = Items(
    strokes.filter { it.kind in kinds },
    if (ItemKind.IMAGE in kinds) images else emptyList(),
    texts.filter { (if (it.comment) ItemKind.COMMENT else ItemKind.TEXT) in kinds },
)

/** Style d'une page neuve : sans rotation, et sans le fond d'une page de PDF. */
internal fun PageStyle.blankStyle(): PageStyle {
    val u = unturned()
    return if (u.isPdf) PageStyle(h = u.h, wPt = u.wPt) else u
}

/** Ce style posé sur une page de style [old] : la rotation n'est gardée que si le papier et le fond ne changent pas. */
internal fun PageStyle.replacing(old: PageStyle) =
    copy(turn = if (paper == old.paper && bg == old.bg && bgIndex == old.bgIndex) old.turn else 0)

/** [used] passe en tête. Un de plus que les [RECENT_SHOWN] affichés : le style courant est retiré à l'affichage. */
internal fun recentStyles(old: List<PageStyle>, used: PageStyle) =
    if (used.isPdf) old else (listOf(used.unturned()) + old).distinct().take(RECENT_SHOWN + 1)

private val json = Json { ignoreUnknownKeys = true }

internal fun encodeStyles(styles: List<PageStyle>) = json.encodeToString(styles)

/** Lecture tolérante : des données illisibles donnent une liste vide. */
internal fun decodeStyles(s: String?): List<PageStyle> =
    runCatching { json.decodeFromString<List<PageStyle>>(s!!) }.getOrDefault(emptyList()).filter { !it.isPdf }.take(RECENT_SHOWN + 1)
