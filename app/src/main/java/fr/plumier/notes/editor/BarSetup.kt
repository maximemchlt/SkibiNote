package fr.plumier.notes.editor

/** Boutons que l'on peut retirer des barres ; retirés, ils restent dans le menu ⋯. */
enum class BarButton { ERASER, LASSO, SHAPE, PHOTO, TEXT, INSTRUMENT, REDO, ASSISTANT, SEARCH, PAGES, POPUP, UI, DISPLAY, SIDE, ADD_PAGE, EXPORT }

/** Outils du centre de la barre : les seuls dont l'ordre se choisit. */
val centreTools = BarButton.entries.take(6)

private fun names(s: String?) = s.orEmpty().split(',').mapNotNull { n -> BarButton.entries.firstOrNull { it.name == n } }

/** Lecture tolérante : les outils inconnus sont ignorés, les manquants ajoutés à la fin. */
internal fun decodeToolOrder(s: String?): List<BarButton> = (names(s).filter { it in centreTools } + centreTools).distinct()

internal fun decodeHidden(s: String?): Set<BarButton> = names(s).toSet()

internal fun <T> List<T>.moved(from: Int, to: Int): List<T> =
    if (from !in indices || to !in indices) this else toMutableList().apply { add(to, removeAt(from)) }
