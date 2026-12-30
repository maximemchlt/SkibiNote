package fr.plumier.notes.model

import kotlinx.serialization.Serializable

/** PEN = plume (pression marquée), BALLPOINT = bille (trait régulier), PENCIL = crayon (grain léger, inclinaison). */
enum class ToolKind { PEN, BALLPOINT, PENCIL, HIGHLIGHTER, ERASER, LASSO, TEXT, SHAPE }

val ToolKind.isPen get() = this == ToolKind.PEN || this == ToolKind.BALLPOINT || this == ToolKind.PENCIL
val ToolKind.isInk get() = isPen || this == ToolKind.HIGHLIGHTER

enum class Paper { BLANK, LINED, GRID, DOTS, CORNELL, MUSIC, PLANNER }

/** AXES_XY et AXES_XYZ = repère fléché, posé avec ses lettres. FREE = tracé à main levée, redressé en forme au lever du stylet. */
enum class ShapeKind { FREE, LINE, ARROW, ARC, RECT, ELLIPSE, TRIANGLE, DIAMOND, PENTAGON, AXES_XY, AXES_XYZ }

/** Sorte d'élément, pour les filtres de la gomme et du lasso et pour « Supprimer par type ». INK = écriture au stylo. */
enum class ItemKind { INK, HIGHLIGHTER, SHAPE, IMAGE, TEXT, COMMENT }

/** Ce que fait un appui sur un bouton du stylet. ERASER : bascule gomme / stylo, ou gomme tant que le bouton est tenu si le stylet le permet. */
enum class PenAction { NONE, ERASER, LAST_TOOL, HIGHLIGHTER, LASSO, SHAPE, NEXT_COLOR, UNDO, REDO, FLOATING_BAR, READ_ONLY }

/** SOLID = continu, DASHED = tirets (arête cachée), DOTTED = points, AXIS = trait mixte long-court-long (axe de symétrie). */
enum class LineStyle { SOLID, DASHED, DOTTED, AXIS }

enum class FontKind { SANS, SERIF, MONO, HAND }
enum class AlignKind { LEFT, CENTER, RIGHT }

/** Toute page fait PAGE_W unités de large ; PAGE_H est la hauteur d'une page A4, celle par défaut. Tous les contenus sont dans ce repère. */
const val PAGE_W = 800f
const val PAGE_H = 1131f

const val DEFAULT_PAPER_COLOR = 0xFFFFFDF7.toInt()

/**
 * Apparence et format d'une page. [spacing] = pas des lignes, [margin] = position du trait de marge (0 = aucun).
 * [h] = hauteur en unités page, [wPt] = largeur réelle en points PDF (1/72 pouce), pour l'export et l'impression.
 * [bg] = fichier de fond dans filesDir/images : page [bgIndex] d'un PDF, ou image si [bgIndex] vaut -1.
 * [turn] = quarts de tour horaires (0 à 3) du papier et du fond ; [h] et [wPt] sont ceux de la page une fois tournée.
 */
@Serializable
data class PageStyle(
    val paper: Paper = Paper.LINED,
    val color: Int = DEFAULT_PAPER_COLOR,
    val spacing: Float = 32f,
    val margin: Float = 0f,
    val h: Float = PAGE_H,
    val wPt: Float = 595f,
    val bg: String? = null,
    val bgIndex: Int = -1,
    val turn: Int = 0,
) {
    val isPdf get() = bg != null && bgIndex >= 0
}

/** Réglage des tirets, pointillés et traits mixtes : longueur des traits et espacement, 1 = motif d'origine. */
data class Dash(val len: Float = 1f, val gap: Float = 1f) {
    /** Ramené aux bornes ; une valeur illisible redevient celle d'origine. */
    fun safe() = Dash(fit(len), fit(gap))
    private fun fit(v: Float) = if (v.isNaN()) 1f else v.coerceIn(RANGE)

    companion object { val RANGE = 0.25f..4f }
}

/** Point d'un tracé, en unités « page » (indépendant de l'écran et du zoom). */
data class StrokePoint(val x: Float, val y: Float, val pressure: Float, val tilt: Float)

/**
 * Un tracé vectoriel. Jamais rasterisé dans le modèle : on garde les points. Une forme reconnue est aussi un trait.
 * L'alpha de [color] donne la transparence. [z] = ordre de dessin (un fragment gommé garde celui du trait).
 * [shape] : posé par l'outil formes ou redressé en forme (faux pour les traits d'avant la 1.1). [fill] : couleur de fond d'une forme fermée.
 */
data class Stroke(
    val id: Long,
    val tool: ToolKind,
    val color: Int,
    val widthDp: Float,
    val points: List<StrokePoint>,
    val z: Long = id,
    val line: LineStyle = LineStyle.SOLID,
    val shape: Boolean = false,
    val fill: Int? = null,
    /** Fonctions tracées sur un repère ; null partout ailleurs. */
    val plot: Plot? = null,
    val dash: Dash = Dash(),
) {
    val kind get() = when { shape -> ItemKind.SHAPE; tool == ToolKind.HIGHLIGHTER -> ItemKind.HIGHLIGHTER; else -> ItemKind.INK }

    @Volatile private var box: FloatArray? = null

    /** Voir geometry/plotItems. */
    @Volatile internal var plotCache: Items? = null

    /** Gauche, haut, droite, bas des points, sans l'épaisseur. Gardé : le rendu le relit pour chaque trait. Ne pas modifier. */
    fun bounds(): FloatArray = box ?: run {
        val b = FloatArray(4)
        for (i in points.indices) {
            val p = points[i]
            if (i == 0 || p.x < b[0]) b[0] = p.x
            if (i == 0 || p.y < b[1]) b[1] = p.y
            if (i == 0 || p.x > b[2]) b[2] = p.x
            if (i == 0 || p.y > b[3]) b[3] = p.y
        }
        box = b
        b
    }
}

/** Photo posée sur une page, sous les traits. [file] est dans filesDir/images. [rotation] en degrés, autour du centre. */
data class ImageItem(
    val id: Long, val file: String, val x: Float, val y: Float, val w: Float, val h: Float, val rotation: Float = 0f,
)

/**
 * Zone de texte, dessinée au-dessus des traits. [w] fixe la largeur de retour à la ligne, la hauteur vient du contenu.
 * [size] en unités page, [rotation] en degrés autour du centre.
 * [latex] : [text] est du code LaTeX, dessiné comme une formule ; [w] est alors la largeur de la formule.
 * [comment] : note repliée, dessinée comme une icône de COMMENT_SIZE unités de côté en ([x], [y]) ; le texte s'ouvre au toucher.
 * [closed] : commentaire réglé, caché sauf si le réglage demande de l'afficher.
 */
data class TextItem(
    val id: Long, val text: String, val x: Float, val y: Float, val w: Float,
    val size: Float, val color: Int, val font: FontKind = FontKind.SANS, val align: AlignKind = AlignKind.LEFT,
    val rotation: Float = 0f, val comment: Boolean = false, val latex: Boolean = false,
    val closed: Boolean = false,
)

const val COMMENT_SIZE = 32f

/** Ensemble d'éléments d'une même page : sélection, presse-papiers, modification. */
data class Items(
    val strokes: List<Stroke> = emptyList(),
    val images: List<ImageItem> = emptyList(),
    val texts: List<TextItem> = emptyList(),
) {
    val isEmpty get() = strokes.isEmpty() && images.isEmpty() && texts.isEmpty()
    val ids: Set<Long> get() = buildSet { strokes.forEach { add(it.id) }; images.forEach { add(it.id) }; texts.forEach { add(it.id) } }
}

/** Strokes triés par (z, id), images et textes par id. Ordre de dessin : images, traits, textes. [outline] = titre de la page dans le plan. */
data class Page(
    val id: Long,
    val style: PageStyle = PageStyle(),
    val strokes: List<Stroke> = emptyList(),
    val images: List<ImageItem> = emptyList(),
    val texts: List<TextItem> = emptyList(),
    val bookmark: Boolean = false,
    val outline: String? = null,
) {
    fun pick(ids: Set<Long>) = Items(strokes.filter { it.id in ids }, images.filter { it.id in ids }, texts.filter { it.id in ids })
}

/** Écriture élémentaire : appliquée à la mémoire ET rejouée telle quelle sur la base, donc jamais de divergence. */
sealed interface Change {
    data class Put(val pageId: Long, val items: Items) : Change
    data class Delete(val pageId: Long, val ids: Set<Long>) : Change
    data class Style(val pageId: Long, val style: PageStyle) : Change
}
