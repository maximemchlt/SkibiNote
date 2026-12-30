package fr.plumier.notes.canvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.SystemClock
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.input.motionprediction.MotionEventPredictor
import fr.plumier.notes.editor.PenButton
import fr.plumier.notes.editor.PenButtons
import fr.plumier.notes.geometry.Box
import fr.plumier.notes.geometry.Edge
import fr.plumier.notes.geometry.Instrument
import fr.plumier.notes.geometry.InstrumentPose
import fr.plumier.notes.geometry.SnapTargets
import fr.plumier.notes.geometry.Xf
import fr.plumier.notes.geometry.snap
import fr.plumier.notes.geometry.snapTargets
import fr.plumier.notes.geometry.boxOf
import fr.plumier.notes.geometry.onPage
import fr.plumier.notes.geometry.moveLineEnd
import fr.plumier.notes.geometry.moveCorner
import fr.plumier.notes.geometry.isTriangle
import fr.plumier.notes.geometry.anchoredToStart
import fr.plumier.notes.geometry.lineTips
import fr.plumier.notes.geometry.isStraightLine
import fr.plumier.notes.geometry.handleXf
import fr.plumier.notes.geometry.coreBox
import fr.plumier.notes.geometry.canStretch
import fr.plumier.notes.geometry.distToStroke
import fr.plumier.notes.geometry.eraseSegment
import fr.plumier.notes.geometry.itemAt
import fr.plumier.notes.geometry.lassoPick
import fr.plumier.notes.geometry.moveAnchor
import fr.plumier.notes.geometry.recognizeShape
import fr.plumier.notes.geometry.shapePoints
import fr.plumier.notes.geometry.isAxes
import fr.plumier.notes.geometry.isClosed
import fr.plumier.notes.geometry.straightPoints
import fr.plumier.notes.geometry.textAt
import fr.plumier.notes.geometry.transformed
import fr.plumier.notes.input.TwoFingerDoubleTapDetector
import fr.plumier.notes.model.DEFAULT_PAPER_COLOR
import fr.plumier.notes.model.ItemKind
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.PAGE_H
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.PageTint
import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.model.isInk
import fr.plumier.notes.model.isPen
import fr.plumier.notes.text.PdfWord
import fr.plumier.notes.text.nearestWord
import fr.plumier.notes.text.wordAt
import fr.plumier.notes.text.wordsBoxes
import fr.plumier.notes.text.wordsText
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Appui long en ([x], [y]), unités page. [item] : élément dessous. [text] et [boxes] : mots de PDF choisis, un rectangle par ligne.
 */
data class Pressed(val pageId: Long, val x: Float, val y: Float, val item: Long? = null, val text: String? = null, val boxes: List<Box> = emptyList())

/**
 * Pages empilées (ou côte à côte) avec défilement continu, zoom et dessin. Les traits sont en unités « page ».
 * Rendu : un bitmap net à la taille de la vue quand rien ne bouge ; pendant un geste, les vignettes
 * basse résolution des pages (fond de page seul tant qu'une vignette n'est pas prête).
 * Le bitmap net se refait hors du thread principal. Une petite modification (trait ajouté, gomme, annulation)
 * n'y redessine que sa zone, tout de suite.
 * Fonds (PDF, images) : un bitmap de page entière par page visible, et au repos, si le zoom le demande, un rendu net
 * de la région visible ; tout cela hors du thread principal.
 */
class NoteCanvasView(context: Context) : View(context) {
    // --- état fourni par Compose ---
    private var source: List<Page> = emptyList() // les pages reçues ; [pages] est ce qu'on en montre
    var pages: List<Page> = emptyList()
        set(v) {
            if (source === v) return
            source = v
            // vidées ici : rendu, vignettes et touchers suivent sans autre test
            field = if (showAnnotations) v else v.map { it.copy(strokes = emptyList(), images = emptyList(), texts = emptyList()) }
            onPagesChanged(field)
        }
    var showAnnotations = true // false : papier et fonds seuls
        set(v) {
            if (field == v) return
            field = v
            cancelGesture()
            thumbs.evictAll(); thumbPending.clear(); shot = null; camGen++; look++ // rien d'ancien ne reste affiché
            val all = source
            source = emptyList()
            pages = all
        }
    var tint = PageTint.NONE // effet d'affichage seulement, sur toute la vue
        set(v) {
            if (field == v) return
            field = v
            if (v == PageTint.NONE) setLayerType(LAYER_TYPE_NONE, null)
            else setLayerType(LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = ColorMatrixColorFilter(tintMatrix(v)) })
            shot = null; camGen++ // le fond autour des pages change avec DARK
            invalidate()
        }
    var tool = ToolKind.PEN
        set(v) { if (field != v) { field = v; invalidate() } }
    var color = Color.BLACK
    var widthDp = 3f
    var fingerDraws = false
    var twoFingerUndo = true
    var lowerErases = true // le bouton tenu pendant le tracé gomme
    var upperErases = false
    var readOnly = false // stylet et doigt ne font que défiler et zoomer
        set(v) { if (field != v) { field = v; cancelGesture() } }
    private var pendingButton: PenButton? = null
    private var pendingSince = 0L
    var images: ImageCache? = null
        set(v) { if (field !== v) { field = v; thumbs.evictAll(); look++; invalidate() } }
    var partialErase = false
    var eraseKinds: Set<ItemKind> = ItemKind.entries.toSet() // la gomme ignore les traits des autres sortes
    var lassoKinds: Set<ItemKind> = ItemKind.entries.toSet() // idem pour le lasso et son tap
    var fill: Int? = null // fond des formes fermées de l'outil formes
    var straight = false // stylos et surligneur : une droite du départ à l'arrivée
    var eraserRadius = 12f // dp à l'écran, pour les deux gommes
    var recognizeShapes = true
    var backgrounds: PageBackgrounds? = null
        set(v) {
            if (field !== v) {
                field = v; bgCache.evictAll(); bgPending.clear(); bgFailed.clear(); regions.clear(); regionPending.clear()
                thumbs.evictAll(); look++; invalidate()
            }
        }
    var shapeKind = ShapeKind.RECT
    var shapePen = ToolKind.PEN // stylo qui trace les formes
    var comments = true // false : icônes de commentaire masquées
        set(v) { if (field != v) { field = v; look++; invalidate() } }
    var showClosed = false // commentaires réglés : visibles (atténués) et touchables
        set(v) { if (field != v) { field = v; look++; thumbs.evictAll(); thumbPending.clear(); recomputeSel(); invalidate() } }
    var alignObjects = true // le cadre déplacé s'accroche aux photos, textes et à la page
    var selection: Set<Long> = emptySet()
        set(v) { if (field != v) { field = v; recomputeSel(); invalidate() } }
    var newId: () -> Long = { 0L }
    var dark = false
        set(v) { if (field != v) { field = v; look++; invalidate() } }
    var line = LineStyle.SOLID // le surligneur reste continu
    var dash = Dash()
    var pressureSens = 0.5f // 0 = épaisseur constante, 0,5 = pression brute, 1 = double
    var smoothing = 0f // 0..1, stabilisation de l'encre
    var onStrokeFinished: (pageId: Long, tool: ToolKind, color: Int, width: Float, line: LineStyle, points: List<StrokePoint>) -> Unit =
        { _, _, _, _, _, _ -> }
    var onShapeFinished: (pageId: Long, tool: ToolKind, color: Int, width: Float, line: LineStyle, points: List<StrokePoint>, fill: Int?) -> Unit =
        { _, _, _, _, _, _, _ -> }
    var onEdit: (pageId: Long, removed: Set<Long>, added: Items) -> Unit = { _, _, _ -> }
    var onSelectionBox: (RectF?) -> Unit = {} // cadre de sélection à l'écran, poignées comprises ; null si rien
    var onErased: () -> Unit = {} // fin d'un geste de l'outil gomme (pas du bouton tenu) qui a effacé quelque chose
    var onSelect: (ids: Set<Long>) -> Unit = {}
    var onTextTap: (pageId: Long, x: Float, y: Float, existing: TextItem?) -> Unit = { _, _, _, _ -> }
    var onTwoFingerDoubleTap: () -> Unit = {}
    var onPressed: (Pressed?) -> Unit = {} // appui long, ou null dès qu'un autre geste commence
    var onPressedBox: (RectF?) -> Unit = {} // sa zone à l'écran, qui suit le défilement
    var wordsOf: (PageStyle) -> List<PdfWord>? = { null } // mots d'une page de PDF ; null tant qu'ils ne sont pas lus
    var onPageVisible: (index: Int) -> Unit = {}
    var onCameraMoved: () -> Unit = {}
    var onScrollBar: (ScrollPos?) -> Unit = {} // seulement quand la valeur change ; null : rien à défiler
        set(v) { field = v; v(scrollPos()) }
    private var barPosition = -1f
    private var barVisible = -1f

    private val density = resources.displayMetrics.density
    private val camera = Camera()
    var topInset: Float // haut du canevas recouvert par les pastilles
        get() = camera.topInset
        set(v) {
            if (camera.topInset == v) return
            camera.topInset = v
            if (horizontal && width > 0) cameraChanged() else scrollBarChanged()
        }
    var horizontal: Boolean // pages côte à côte
        get() = camera.horizontal
        set(v) { if (camera.horizontal != v) rearrange { camera.horizontal = v } }
    var twoPages: Boolean // rangées de deux pages
        get() = camera.twoPages
        set(v) { if (camera.twoPages != v) rearrange { camera.twoPages = v } }

    private fun rearrange(change: () -> Unit) {
        cancelGesture()
        scroller.abortAnimation(); flinging = false
        // l'instrument reste à la même place sur sa page
        val at = instr.pose?.let { p -> camera.pageAt(p.cx, p.cy).takeIf { it >= 0 } ?: camera.centerIndex() }
        val left = at?.let(camera::leftOf) ?: 0f; val top = at?.let(camera::topOf) ?: 0f
        change()
        if (at != null) instr.moveBy(camera.leftOf(at) - left, camera.topOf(at) - top)
        shot = null; regions.clear(); camGen++
        cameraChanged()
    }
    private val vc = ViewConfiguration.get(context)
    private val slop = vc.scaledTouchSlop.toFloat()
    private val pinchSlop = 20f * density
    private val textH = PageRenderer::textHeight

    private val detector = TwoFingerDoubleTapDetector(pinchSlop) {
        if (twoFingerUndo && !readOnly) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onTwoFingerDoubleTap()
        }
    }
    private val predictor = MotionEventPredictor.newInstance(this)
    private val scroller = OverScroller(context)

    // --- geste en cours ---
    private var mode = M_NONE
    private var activeId = -1
    private var activeIsStylus = false
    private var deselecting = false // ce geste vient de désélectionner : un simple tap ne laisse pas de point
    private val penBusy get() = mode in PEN_MODES && activeIsStylus

    // appui long : menu, ou mots d'un PDF que le geste étend ensuite
    private var pressed: Pressed? = null
    private var pressedBox: RectF? = null
    private var pressId = -1
    private var pressX = 0f
    private var pressY = 0f
    private var stylusAt = 0L // dernier signe du stylet, survol compris : un doigt posé alors est la paume
    private var words: List<PdfWord> = emptyList()
    private var wordA = 0 // mot fixe
    private var wordB = 0 // mot qui suit le geste
    private val press = Runnable { longPress() }

    // tracé / gomme
    private var erasing = false
    private var curPage = 0
    private var curTop = 0f
    private var curLeft = 0f
    private var curTool = ToolKind.PEN
    private val current = ArrayList<StrokePoint>()
    private var predicted: StrokePoint? = null
    private var rawTip: StrokePoint? = null // dernier point brut, sous la pointe quand le trait est stabilisé
    private var smoothFrom = StrokePoint(0f, 0f, 0f, 0f) // point brut du dernier ajout stabilisé
    private var nearX = 0f // stylet à la reconnaissance de la forme (unités page) : choisit le point d'ancrage
    private var nearY = 0f
    private val hidden = LinkedHashSet<Long>() // ids non dessinés dans le rendu net (gommés ou en cours de déplacement) ; reste jusqu'au prochain `pages`
    private val work = LinkedHashMap<Long, List<Stroke>>() // gomme partielle : trait d'origine -> fragments restants
    private var erasePartial = false
    private var erasePage = -1
    private var haveLast = false
    private var lastEx = 0f
    private var lastEy = 0f
    private var eraserX = 0f
    private var eraserY = 0f
    private class Kept(
        val page: Int, val tool: ToolKind, val color: Int, val width: Float, val line: LineStyle, val pts: List<StrokePoint>,
        val fill: Int? = null,
    )
    private var kept: Kept? = null // trait terminé, affiché jusqu'au prochain `pages`

    // forme reconnue : le stylet reste immobile en fin de trait, puis déplacer le stylet déplace son point d'ancrage
    private var shape: List<StrokePoint>? = null
    private var shapeBase: List<StrokePoint>? = null
    private var shapeMoving = false
    private var stillX = 0f // position écran du stylet à la dernière vraie pause ; sert d'ancre au déplacement de la forme
    private var stillY = 0f
    private val stabilized get() = smoothing > 0f && !ruled && edge == null && curTool.isInk
    private var liveShape: List<StrokePoint>? = null // outil SHAPE : forme en cours de glissement, null sous le seuil
    private var freeShape = false // outil SHAPE en tracé libre : se dessine comme au stylo, redressé au lever
    private var ruled = false // ce tracé est une droite
    private var ruledPressure = 0f
    private val hold = Runnable {
        if (mode == M_DRAW && !erasing && shape == null && current.size >= 2) {
            val drawn = withTip()
            recognizeShape(drawn)?.let { anchoredToStart(it, drawn) }?.let {
                shape = it; shapeBase = it; shapeMoving = false; predicted = null
                nearX = drawn.last().x; nearY = drawn.last().y
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                invalidate()
            }
        }
    }

    // défilement / pincement
    private var vt: VelocityTracker? = null
    private var scrolling = false
    private var flinging = false
    private var tapKind = TAP_NONE
    // défilement à deux doigts : vitesse du centre pour l'élan, sauf si le geste a zoomé
    private var pinchVx = 0f
    private var pinchVy = 0f
    private var pinchTime = 0L
    private var pinchKind: PinchKind? = null // choisi au premier mouvement net, gardé jusqu'au relevé
    private var pinchCx = 0f // milieu des doigts au départ
    private var pinchCy = 0f
    private var pinchDist = 0f
    /** Deux doigts ne font plus que défiler. */
    var zoomLocked = false
    private var scrollFrom = 0 // page au début du défilement, pour le calage horizontal
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var pinchActive = false
    private var pa = 0
    private var pb = 0
    private var pax = 0f
    private var pay = 0f
    private var pbx = 0f
    private var pby = 0f
    private var lastCx = 0f
    private var lastCy = 0f
    private var lastDist = 0f
    private val moving: Boolean get() = scrolling || pinchActive || flinging

    // latte, équerre, rapporteur : jamais dans le carnet, donc ni vignettes ni exports
    private val instr by lazy { InstrumentLayer(camera, density, slop) { performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }
    var instrument: Instrument? = null // en changer garde position et angle
        set(v) {
            if (field == v) return
            cancelGesture()
            field = v
            instr.setKind(v)
            invalidate()
        }
    var onInstrument: ((Instrument?) -> Unit)? = null // la croix de l'instrument l'a rangé
    private val instrumentShown get() = instrument != null && !readOnly && showAnnotations
    private var edge: Edge? = null // ce trait suit ce bord jusqu'au lever
    private var edgePose: InstrumentPose? = null
    private var edgeX = 0f // départ du trait, en monde
    private var edgeY = 0f

    // sélection : cache recalculé quand `pages` ou `selection` change
    private var selPage = -1
    private var selItems: Items? = null
    private var selBox: Box? = null

    // lasso / tap
    private var pickMoved = false

    // manipulation de la sélection ; l'aperçu (manXf) reste jusqu'au prochain `pages`
    private var manOp = OP_MOVE
    private var manPage = 0
    private var manBox: Box? = null
    private var manItems: Items? = null
    private var manMoved = false
    private var manPx = 0f
    private var manPy = 0f
    private var manXf: Xf? = null
    private var manPreview: Items? = null // étirement ou bout de ligne : le résultat lui-même, la matrice déformerait les épaisseurs
    private var manPreviewBox: Box? = null
    private var manCore: Box? = null
    private var selLine = false // la sélection est une seule droite ou flèche
    private var selTriangle = false // ou un seul triangle : ses sommets se déplacent
    private var selStretch = false
    private var selCore: Box? = null
    private var lastSelectionBox: RectF? = null
    private var dragX = 0f // départ du déplacement commandé par le bouton de la barre
    private var dragY = 0f
    private var manTargets: SnapTargets? = null // préparées au début du geste
    private var guideX: Float? = null // lignes guides, unités page
    private var guideY: Float? = null

    // géométrie écran du cadre de sélection
    private var gCx = 0f
    private var gCy = 0f
    private var gHw = 0f
    private var gHh = 0f
    private var gCos = 1f
    private var gSin = 0f
    private var gDeg = 0f
    private var gRx = 0f // x local du bouton de rotation : à droite, ou à gauche s'il sortirait de l'écran

    private var lastIndex = -1
    private var pendingScroll = -1

    // --- rendu ---
    /** Une page telle qu'elle est ou sera dans l'image nette ; [left] et [top] en pixels écran. */
    private class Plate(val page: Page, val left: Float, val top: Float, val bg: Bitmap?, val bgRect: RectF?)
    /** Ce que montre l'image nette. [look] : fonds, images, couleurs... tout ce qui n'est ni caméra ni contenu des pages. */
    private class Shot(
        val plates: List<Plate>, val first: Int, val pages: List<Page>, val hidden: Set<Long>,
        val look: Int, val scale: Float, val tx: Float, val ty: Float,
    )
    private var sharp: Bitmap? = null // image affichée, modifiée seulement par le thread principal
    private var spare: Bitmap? = null // l'autre tampon, pour le rendu en arrière-plan
    private var shot: Shot? = null
    private var look = 0
    private var sharpExec: ExecutorService? = null
    private var sharpPending = false
    private val overlay = ArrayList<Pair<Int, Items>>() // ajouts pas encore dans l'image nette, dessinés par-dessus
    private var camScale = 0f
    private var camTx = 0f
    private var camTy = 0f
    // fonds : bitmap de page entière par (fichier, page, hauteur), borné en octets
    private val bgCache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).coerceIn(24L shl 20, 64L shl 20).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val bgPending = HashSet<String>()
    private val bgFailed: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var bgExec: ExecutorService? = null
    // rendu net de la partie visible d'une page, valable pour une caméra et un fond donnés
    private class Region(val key: String, val rect: RectF, val scale: Float, val tx: Float, val ty: Float, val bmp: Bitmap)
    private val regions = HashMap<Long, Region>()
    private val regionPending = HashSet<Long>()
    @Volatile private var camGen = 0
    private val regionJob = Runnable { requestRegions() }
    private class Thumb(val page: Page, val bmp: Bitmap)
    private val thumbs = LruCache<Long, Thumb>(8)
    private val thumbPending = HashMap<Long, Page>()
    private var exec: ExecutorService? = null
    private val imageOf: (String) -> Bitmap? = { images?.get(it) }
    private val thumbImageOf: (String) -> Bitmap? = { images?.loadNow(it) }
    private fun ph(i: Int) = pages[i].style.h
    private val warm = Runnable {
        for (i in max(0, camera.firstVisible() - 1)..min(pages.size - 1, camera.lastVisible() + 1)) requestThumb(i)
    }

    // en DARK la vue est inversée : le fond clair ressort sombre
    private val bgColor get() = if (dark && tint != PageTint.DARK) 0xFF141414.toInt() else 0xFFE1E1E1.toInt()
    var accent: Int = Color.parseColor("#2F6FEB") // cadre et poignées
        set(v) {
            if (field == v) return
            field = v; selPaint.color = v; guidePaint.color = v; wordPaint.color = (v and 0xFFFFFF) or 0x55000000; handleFill.color = v; loopPaint.color = v
            invalidate()
        }
    private val shadowPx = 2f * density
    private val shadowPaint = Paint().apply { color = 0x26000000 }
    private val thumbPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = 0x99000000.toInt(); strokeWidth = 1.5f * density
    }
    private val selPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = accent; strokeWidth = 1.5f * density
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = accent; strokeWidth = 1.5f * density }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
    private val handleRim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xB0000000.toInt(); strokeWidth = 1.5f * density }
    private val wordPaint = Paint().apply { color = (accent and 0xFFFFFF) or 0x55000000 }
    private val arrowArc = RectF()
    private val loopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = accent; strokeWidth = 2f * density
        pathEffect = DashPathEffect(floatArrayOf(10f * density, 7f * density), 0f)
    }
    private val loopPath = Path()
    private val clipR = RectF()
    private val tmp = RectF()

    private val eraserRadiusPx get() = eraserRadius * density
    private val handleHitPx = 24f * density
    private val outlineHitPx = 16f * density
    private val selMargin = 4f * density

    // ------------------------------------------------------------------ API
    fun scrollToPage(index: Int) {
        scroller.abortAnimation(); flinging = false
        if (camera.vw == 0f) { pendingScroll = index; return }
        camera.scrollTo(index)
        cameraChanged()
    }

    fun scrollToFraction(f: Float) {
        scroller.abortAnimation(); flinging = false
        camera.scrollToFraction(f)
        cameraChanged()
    }

    private fun scrollPos() = if (barPosition < 0f) null else ScrollPos(barPosition, barVisible)

    private fun scrollBarChanged() {
        val p = camera.scrollFraction ?: -1f
        val s = camera.visibleFraction
        if (p == barPosition && s == barVisible) return
        barPosition = p; barVisible = s
        onScrollBar(scrollPos())
    }

    /** Partie visible de la page [index], en unités page. */
    fun visibleRect(index: Int): RectF {
        visibleClip(index)
        val h = pages.getOrNull(index)?.style?.h ?: PAGE_H
        return RectF(clipR).apply { if (!intersect(0f, 0f, PAGE_W, h)) set(0f, 0f, PAGE_W, h) }
    }

    /** Point d'une page (unités page) en pixels de la vue ; null si la page n'existe plus ou avant la mise en place. */
    fun toScreen(pageId: Long, x: Float, y: Float): PointF? {
        val i = pages.indexOfFirst { it.id == pageId }
        if (i < 0 || camera.vw == 0f) return null
        return PointF((camera.leftOf(i) + x) * camera.scale + camera.tx, (camera.topOf(i) + y) * camera.scale + camera.ty)
    }

    private fun tintMatrix(t: PageTint) = when (t) {
        PageTint.NONE -> ColorMatrix()
        // inversion puis rotation de teinte de 180° : la luminosité s'inverse, les teintes restent ; le blanc devient #202020
        PageTint.DARK -> ColorMatrix(
            floatArrayOf(
                0.502f, -1.251f, -0.126f, 0f, 255f,
                -0.373f, -0.376f, -0.126f, 0f, 255f,
                -0.373f, -1.251f, 0.749f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        PageTint.GREY -> ColorMatrix().apply { setSaturation(0f); postConcat(ColorMatrix().apply { setScale(0.88f, 0.88f, 0.88f, 1f) }) }
        PageTint.SEPIA -> ColorMatrix().apply { setScale(1f, 0.93f, 0.80f, 1f) }
    }

    /** Une image vient d'être décodée par l'ImageCache. */
    fun imagesChanged() {
        look++
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (horizontal) { scroller.abortAnimation(); flinging = false } // un calage en cours viserait l'ancienne taille
        camera.setViewport(w.toFloat(), h.toFloat())
        regions.clear() // rendus limités à l'ancienne taille : le bas du PDF manquerait
        if (pendingScroll >= 0) { camera.scrollTo(pendingScroll); pendingScroll = -1 }
        camGen++
        cameraChanged()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(warm); removeCallbacks(hold); removeCallbacks(press); removeCallbacks(regionJob)
        exec?.shutdownNow(); exec = null
        bgExec?.shutdownNow(); bgExec = null
        sharpExec?.shutdownNow(); sharpExec = null
        sharpPending = false; spare = null; camGen++
        thumbPending.clear(); bgPending.clear(); regionPending.clear()
    }

    private fun cameraChanged() {
        if (camera.scale != camScale || camera.tx != camTx || camera.ty != camTy) {
            camScale = camera.scale; camTx = camera.tx; camTy = camera.ty
            camGen++
        }
        pageShown()
        onCameraMoved()
        scrollBarChanged()
        invalidate()
    }

    private fun pageShown() {
        if (pages.isEmpty() || width == 0) return
        val i = camera.centerIndex()
        if (i != lastIndex) { lastIndex = i; onPageVisible(i) }
    }

    // ------------------------------------------------------------------ mise à jour des pages
    private fun onPagesChanged(v: List<Page>) {
        camera.setPages(v.map { it.style.h })
        kept = null
        if (!(mode == M_DRAW && erasing) && mode != M_MANIP) { hidden.clear(); work.clear(); clearPreview() }
        recomputeSel()
        if (mode == M_MANIP && selPage < 0) { // la sélection n'existe plus (annulation) : pas d'aperçu fantôme
            clearPreview(); hidden.clear(); mode = M_NONE; activeId = -1
        }
        removeCallbacks(warm); postDelayed(warm, 300)
        cameraChanged()
    }

    /** Page, éléments et cadre de la sélection ; vides si ses ids n'existent plus. */
    private fun recomputeSel() {
        selPage = -1; selItems = null; selBox = null; selLine = false; selTriangle = false; selStretch = false; selCore = null
        if (selection.isEmpty()) return
        for (i in pages.indices) {
            val sub = shown(pages[i]).pick(selection)
            if (sub.isEmpty) continue
            selBox = boxOf(sub, textH)
            if (selBox != null) {
                selPage = i; selItems = sub
                selLine = sub.images.isEmpty() && sub.texts.isEmpty() && sub.strokes.size == 1 && isStraightLine(sub.strokes[0])
                selTriangle = !selLine && sub.images.isEmpty() && sub.texts.isEmpty() && sub.strokes.size == 1 && isTriangle(sub.strokes[0])
                selStretch = canStretch(sub)
                selCore = if (selStretch) coreBox(sub, textH) else null
            }
            return
        }
    }

    /** La page telle qu'on peut la toucher : sans les commentaires réglés tant qu'ils sont cachés. */
    private fun shown(p: Page) =
        if (showClosed || p.texts.none { it.comment && it.closed }) p
        else p.copy(texts = p.texts.filterNot { it.comment && it.closed })

    /** Ce que le lasso et son tap peuvent prendre, selon [lassoKinds]. */
    private fun lassoable(p: Page) = p.copy(
        strokes = p.strokes.filter { it.kind in lassoKinds },
        images = if (ItemKind.IMAGE in lassoKinds) p.images else emptyList(),
        texts = p.texts.filter { (if (it.comment) ItemKind.COMMENT else ItemKind.TEXT) in lassoKinds },
    )

    // ------------------------------------------------------------------ toucher
    override fun onTouchEvent(e: MotionEvent): Boolean {
        feedDetector(e)
        noteStylus(e)
        if (mode == M_SCROLL) vt?.addMovement(e)
        if (e.actionMasked == MotionEvent.ACTION_MOVE) {
            val i = e.findPointerIndex(pressId)
            val far = if (activeIsStylus && mode == M_DRAW) PRESS_PEN_DP * density else slop
            if (i < 0 || hypot(e.getX(i) - pressX, e.getY(i) - pressY) > far) removeCallbacks(press)
        } else removeCallbacks(press)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                requestUnbufferedDispatch(e) // latence minimale
                scroller.abortAnimation(); flinging = false
                if (mode != M_NONE) cancelGesture()
                begin(e, 0)
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> pointerDown(e)
            MotionEvent.ACTION_MOVE -> when (mode) {
                M_DRAW -> e.findPointerIndex(activeId).let { if (it >= 0) extendDraw(e, it) }
                M_SCROLL -> moveScroll(e)
                M_PINCH -> movePinch(e)
                M_PICK -> movePick(e)
                M_MANIP -> moveManip(e)
                M_INSTR -> { instr.move(e); invalidate() }
                M_WORDS -> moveWords(e)
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(e.actionIndex)
                when (mode) {
                    M_DRAW -> if (id == activeId) finishDraw()
                    M_SCROLL -> if (id == activeId) finishScroll(true)
                    M_PINCH -> if (id == pa || id == pb) endPinch(e.eventTime)
                    M_PICK -> if (id == activeId) finishPick()
                    M_MANIP -> if (id == activeId) finishManip()
                    M_INSTR -> if (id == activeId || id == instr.secondId) finishInstrument(e)
                    M_WORDS -> if (id == activeId) finishWords()
                    M_HELD -> if (id == activeId) endGesture()
                }
            }
            MotionEvent.ACTION_UP -> {
                val i = e.findPointerIndex(activeId)
                when (mode) {
                    M_DRAW -> { if (i >= 0) extendDraw(e, i); finishDraw() }
                    M_SCROLL -> finishScroll(true)
                    M_PINCH -> endPinch(e.eventTime)
                    M_PICK -> { movePick(e); finishPick() }
                    M_MANIP -> { moveManip(e); finishManip() }
                    M_INSTR -> { instr.move(e); finishInstrument(e) }
                    M_WORDS -> { moveWords(e); finishWords() }
                    M_HELD -> endGesture()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                instr.revert()
                cancelGesture()
                scroller.abortAnimation(); flinging = false
                invalidate()
            }
        }
        return true
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        noteStylus(e)
        return super.onHoverEvent(e)
    }

    private fun noteStylus(e: MotionEvent) {
        for (i in 0 until e.pointerCount) if (e.getToolType(i) == MotionEvent.TOOL_TYPE_STYLUS) stylusAt = e.eventTime
    }

    // ------------------------------------------------------------------ appui long
    /** Le doigt ou le stylet n'a pas bougé : mots du PDF s'il y en a dessous, sinon menu. */
    private fun longPress() {
        if (mode == M_NONE || erasing || !activeIsStylus && SystemClock.uptimeMillis() - stylusAt < PALM_MS) return
        val id = activeId; val stylus = activeIsStylus
        val pg = pageAtScreen(pressX, pressY)
        if (pg !in pages.indices) return
        cancelGesture()
        activeId = id; activeIsStylus = stylus
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val page = shown(pages[pg])
        val x = camera.toWorldX(pressX) - camera.leftOf(pg); val y = camera.toWorldY(pressY) - camera.topOf(pg)
        val near = 12f * density / camera.scale
        val item = if (readOnly) null else itemAt(page, x, y, near, textH)
        val found = if (page.style.isPdf && item == null) wordsOf(page.style).orEmpty() else emptyList()
        val at = wordAt(found, x, y, near / 2f)
        if (at >= 0) {
            words = found; wordA = at; wordB = at
            pressed = Pressed(page.id, x, y)
            mode = M_WORDS
        } else {
            mode = M_HELD
            pressed = Pressed(page.id, x, y, item).also(onPressed)
        }
        invalidate()
    }

    /** Referme le menu de l'appui long et oublie les mots choisis. */
    fun clearPressed() {
        if (pressed == null) return
        pressed = null; words = emptyList()
        onPressed(null)
        invalidate()
    }

    private fun moveWords(e: MotionEvent) {
        val i = e.findPointerIndex(activeId)
        val pg = pages.indexOfFirst { it.id == pressed?.pageId }
        if (i < 0 || pg < 0) return
        val at = nearestWord(words, camera.toWorldX(e.getX(i)) - camera.leftOf(pg), camera.toWorldY(e.getY(i)) - camera.topOf(pg))
        if (at >= 0 && at != wordB) { wordB = at; invalidate() }
    }

    private fun finishWords() {
        endGesture()
        pressed = pressed?.copy(text = wordsText(words, wordA, wordB), boxes = wordsBoxes(words, wordA, wordB))
        onPressed(pressed)
    }

    /** Poignées des mots choisis, à l'écran : bas du premier mot, bas du dernier. */
    private fun wordHandles(): Pair<PointF, PointF>? {
        val p = pressed ?: return null
        if (words.isEmpty()) return null
        val a = words[min(wordA, wordB)].box; val b = words[max(wordA, wordB)].box
        return (toScreen(p.pageId, a.l, a.b) ?: return null) to (toScreen(p.pageId, b.r, b.b) ?: return null)
    }

    /** Reprend les mots choisis par une poignée ; false si le toucher n'en vise aucune. */
    private fun grabWords(sx: Float, sy: Float): Boolean {
        val (a, b) = wordHandles() ?: return false
        val da = hypot(sx - a.x, sy - a.y); val db = hypot(sx - b.x, sy - b.y)
        if (min(da, db) > handleHitPx) return false
        val lo = min(wordA, wordB); val hi = max(wordA, wordB)
        if (da < db) { wordA = hi; wordB = lo } else { wordA = lo; wordB = hi }
        mode = M_WORDS
        onPressed(null) // la barre revient au relevé
        return true
    }

    /** Dessine les mots choisis ; renvoie la zone de l'appui long à l'écran. */
    private fun drawPressed(c: Canvas): RectF? {
        val p = pressed ?: return null
        val pg = pages.indexOfFirst { it.id == p.pageId }
        if (pg < 0) return null
        if (words.isEmpty()) return toScreen(p.pageId, p.x, p.y)?.let { RectF(it.x, it.y, it.x, it.y) }
        val box = RectF()
        c.save(); clipToPage(c, pg); pageMatrix(c, pg)
        for (b in wordsBoxes(words, wordA, wordB)) {
            c.drawRect(b.l, b.t, b.r, b.b, wordPaint)
            box.union(b.l, b.t, b.r, b.b)
        }
        c.restore()
        val r = HANDLE_DP * density
        wordHandles()?.toList()?.forEach { c.drawCircle(it.x, it.y + r, r, handleFill); c.drawCircle(it.x, it.y + r, r, handleRim) }
        val from = toScreen(p.pageId, box.left, box.top) ?: return null
        val to = toScreen(p.pageId, box.right, box.bottom) ?: return null
        return RectF(from.x, from.y, to.x, to.y + 2 * r)
    }

    /** Bouton du stylet pressé en survol. */
    override fun onGenericMotionEvent(e: MotionEvent): Boolean {
        val button = when (e.actionButton) {
            MotionEvent.BUTTON_STYLUS_PRIMARY -> PenButton.LOWER
            MotionEvent.BUTTON_STYLUS_SECONDARY -> PenButton.UPPER
            else -> return super.onGenericMotionEvent(e)
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_BUTTON_PRESS -> when {
                penBusy -> pendingButton = null
                // gomme : on attend le relâchement, sinon « tenir pour gommer » basculerait aussi l'outil
                (if (button == PenButton.LOWER) lowerErases else upperErases) -> { pendingButton = button; pendingSince = e.eventTime }
                else -> PenButtons.press(button, e.eventTime)
            }
            MotionEvent.ACTION_BUTTON_RELEASE -> if (pendingButton == button) {
                pendingButton = null
                PenButtons.press(button, pendingSince)
            }
            else -> return super.onGenericMotionEvent(e)
        }
        return true
    }

    private fun feedDetector(e: MotionEvent) {
        val t = e.eventTime
        fun isFinger(i: Int) = e.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                if (isFinger(i)) detector.pointerDown(e.getPointerId(i), e.getX(i), e.getY(i), t)
            }
            MotionEvent.ACTION_MOVE ->
                for (i in 0 until e.pointerCount) if (isFinger(i)) detector.pointerMove(e.getPointerId(i), e.getX(i), e.getY(i), t)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                if (isFinger(i)) detector.pointerUp(e.getPointerId(i), t)
            }
            MotionEvent.ACTION_CANCEL -> detector.cancel()
        }
    }

    private fun begin(e: MotionEvent, idx: Int) {
        val type = e.getToolType(idx)
        val stylus = type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER
        activeId = e.getPointerId(idx)
        activeIsStylus = stylus
        // un nouveau geste abandonne les aperçus gardés : ils ne peuvent pas rester indéfiniment
        kept = null
        if (hidden.isNotEmpty() || work.isNotEmpty() || manXf != null) { hidden.clear(); work.clear(); clearPreview() }
        removeCallbacks(press)
        if (camera.twoPages) pageAtScreen(e.getX(idx), e.getY(idx)).let { if (it >= 0) { camera.focus = it; pageShown() } }
        if (grabWords(e.getX(idx), e.getY(idx))) return
        clearPressed()
        pressId = activeId; pressX = e.getX(idx); pressY = e.getY(idx)
        postDelayed(press, PRESS_MS)
        pendingButton = null // le stylet touche : le bouton tenu sert à gommer, pas à basculer
        // lecture seule : on défile ; un simple tap ouvre seulement un commentaire
        if (readOnly) { beginScroll(e, idx, TAP_FREE); return }
        val buttonDown = (lowerErases && e.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) ||
            (upperErases && e.buttonState and MotionEvent.BUTTON_STYLUS_SECONDARY != 0)
        erasing = tool == ToolKind.ERASER || type == MotionEvent.TOOL_TYPE_ERASER || (stylus && buttonDown)
        val lasso = !erasing && tool == ToolKind.LASSO
        val text = !erasing && tool == ToolKind.TEXT
        val framed = !erasing && !text && selection.isNotEmpty() // cadre de sélection visible avec tout outil sauf gomme et texte
        val op = if (framed) hitSel(e.getX(idx), e.getY(idx)) else -1
        // l'instrument est au-dessus de tout, cadre de sélection compris
        val pose = instrument?.takeIf { instrumentShown }?.let { instr.ensure(it, pages) }
        if (pose != null && instr.down(pose, activeId, e.getX(idx), e.getY(idx), stylus)) { mode = M_INSTR; return }
        when {
            op >= 0 -> beginManip(e, idx, op)
            !stylus && !fingerDraws -> beginScroll(e, idx, if (lasso) TAP_PICK else if (text) TAP_TEXT else TAP_FREE)
            text && !stylus -> beginScroll(e, idx, TAP_TEXT)
            lasso || text -> beginPick(e, idx)
            else -> {
                deselecting = framed
                if (framed) onSelect(emptySet()) // toucher ailleurs désélectionne, et le tracé commence dans le même geste
                beginDraw(e, idx)
            }
        }
    }

    private fun pointerDown(e: MotionEvent) {
        val idx = e.actionIndex
        val type = e.getToolType(idx)
        if (type == MotionEvent.TOOL_TYPE_STYLUS || type == MotionEvent.TOOL_TYPE_ERASER) {
            if (penBusy) return
            cancelGesture() // le stylet prend le dessus sur un doigt (rejet de la paume)
            begin(e, idx)
            return
        }
        if (penBusy || mode == M_PINCH) return
        if (mode == M_INSTR) {
            if (instr.twoFingers) return
            // deux doigts sur l'instrument le tournent ; le second ailleurs : pincement habituel
            if (type == MotionEvent.TOOL_TYPE_FINGER && instr.contains(e.getX(idx), e.getY(idx))) { instr.second(e, idx); return }
        }
        for (i in 0 until e.pointerCount) {
            if (i != idx && e.getToolType(i) == MotionEvent.TOOL_TYPE_FINGER) { startPinch(e, i, idx); return }
        }
    }

    /** Abandonne le geste en cours sans rien émettre ; les doigts restants sont ignorés jusqu'au relevé. */
    private fun cancelGesture() {
        removeCallbacks(hold); removeCallbacks(press); shape = null; shapeBase = null; shapeMoving = false; liveShape = null
        when (mode) {
            M_WORDS -> clearPressed()
            M_DRAW -> {
                current.clear()
                hidden.clear(); work.clear()
            }
            M_SCROLL -> { vt?.recycle(); vt = null; scrolling = false }
            M_PINCH -> releasePinch()
            M_PICK -> current.clear()
            M_MANIP -> { clearPreview(); hidden.clear() }
            M_INSTR -> instr.end()
        }
        edge = null
        predicted = null; mode = M_NONE; activeId = -1; erasing = false
        invalidate()
    }

    private fun endGesture() {
        mode = M_NONE; activeId = -1; erasing = false
        invalidate()
    }

    private fun finishInstrument(e: MotionEvent) {
        val close = instr.up(e)
        endGesture()
        if (close) { instrument = null; onInstrument?.invoke(null) }
    }

    /** Encre commencée près d'un bord : le trait le suivra. Le doigt ne compte que s'il écrit. */
    private fun grabEdge(sx: Float, sy: Float) {
        edge = null
        if (erasing || !tool.isInk || !(activeIsStylus || fingerDraws) || !instrumentShown) return
        val p = instrument?.let { instr.ensure(it, pages) } ?: return
        val x = camera.toWorldX(sx); val y = camera.toWorldY(sy)
        val hit = p.nearestEdge(x, y)
        if (hit.dist > InstrumentLayer.EDGE_DP * density / camera.scale) return
        edge = hit.edge; edgePose = p; edgeX = x; edgeY = y
    }

    /** Remplace le tracé en cours par le bord, du départ jusqu'à (sx, sy). */
    private fun alongEdge(sx: Float, sy: Float) {
        val e = edge ?: return
        val p = edgePose ?: return
        val tilt = current.firstOrNull()?.tilt ?: 0f
        val box = Box(curLeft, curTop, curLeft + PAGE_W, curTop + ph(curPage))
        val pts = p.trace(e, edgeX, edgeY, camera.toWorldX(sx), camera.toWorldY(sy), box, ruledPressure, tilt)
        current.clear()
        pts.forEach { current.add(it.copy(x = it.x - curLeft, y = it.y - curTop)) }
    }

    // ------------------------------------------------------------------ défilement et pincement
    private fun beginScroll(e: MotionEvent, idx: Int, tap: Int) {
        mode = M_SCROLL
        tapKind = tap
        scrollFrom = camera.centerIndex()
        scrolling = false
        downX = e.getX(idx); downY = e.getY(idx)
        lastX = downX; lastY = downY
        vt?.recycle()
        vt = VelocityTracker.obtain().also { it.addMovement(e) }
    }

    private fun moveScroll(e: MotionEvent) {
        val i = e.findPointerIndex(activeId)
        if (i < 0) return
        val x = e.getX(i); val y = e.getY(i)
        if (!scrolling) {
            if (hypot(x - downX, y - downY) < slop) return
            scrolling = true // repart d'ici : pas de saut
        } else if (readOnly) { // en écriture, seuls deux doigts défilent : une paume ou un doigt posé ne bouge pas la page
            camera.panBy(x - lastX, y - lastY)
            cameraChanged()
        }
        lastX = x; lastY = y
    }

    private fun finishScroll(fling: Boolean) {
        val t = vt
        if (readOnly && scrolling && fling && t != null) {
            t.computeCurrentVelocity(1000, vc.scaledMaximumFlingVelocity.toFloat())
            glide(t.xVelocity, t.yVelocity)
        } else {
            if (!scrolling && tapKind != TAP_NONE) tapAt(downX, downY, tapKind)
            snapPage(camera.centerIndex(), 0f) // un toucher a pu arrêter le calage à mi-chemin
        }
        t?.recycle(); vt = null
        scrolling = false
        endGesture()
    }

    /** Élan au relâchement d'un défilement, à un ou deux doigts. */
    private fun glide(vx: Float, vy: Float) {
        val fast = hypot(vx, vy) > vc.scaledMinimumFlingVelocity
        if (camera.snaps) snapPage(scrollFrom, if (fast && abs(vx) > abs(vy)) vx else 0f)
        else if (fast) {
            scroller.fling(
                camera.tx.roundToInt(), camera.ty.roundToInt(), vx.roundToInt(), vy.roundToInt(),
                camera.minTx.roundToInt(), camera.maxTx.roundToInt(), camera.minTy.roundToInt(), camera.maxTy.roundToInt(),
            )
            flinging = true
        }
    }

    /** Horizontal : glisse jusqu'à une page entière centrée ; sans effet en vertical ou zoomé. */
    private fun snapPage(from: Int, vx: Float) {
        val dx = ((camera.snapTx(from, vx) ?: return) - camera.tx).roundToInt()
        if (dx == 0) return
        scroller.startScroll(camera.tx.roundToInt(), camera.ty.roundToInt(), dx, 0, SNAP_MS)
        flinging = true
    }

    override fun computeScroll() {
        if (!flinging) return
        if (scroller.computeScrollOffset()) {
            camera.moveTo(scroller.currX.toFloat(), scroller.currY.toFloat())
            cameraChanged()
        } else {
            flinging = false // fin du mouvement : on reconstruit le rendu net
            invalidate()
        }
    }

    private fun startPinch(e: MotionEvent, i0: Int, i1: Int) {
        cancelGesture()
        mode = M_PINCH
        pa = e.getPointerId(i0); pb = e.getPointerId(i1)
        pax = e.getX(i0); pay = e.getY(i0); pbx = e.getX(i1); pby = e.getY(i1)
        lastCx = (pax + pbx) / 2f; lastCy = (pay + pby) / 2f
        lastDist = hypot(pbx - pax, pby - pay)
        pinchActive = false
        scrollFrom = camera.centerIndex()
        pinchKind = null; pinchCx = lastCx; pinchCy = lastCy; pinchDist = lastDist; pinchVx = 0f; pinchVy = 0f; pinchTime = e.eventTime
        camera.pinchStart()
    }

    private fun movePinch(e: MotionEvent) {
        val ia = e.findPointerIndex(pa); val ib = e.findPointerIndex(pb)
        if (ia < 0 || ib < 0) return
        val ax = e.getX(ia); val ay = e.getY(ia); val bx = e.getX(ib); val byy = e.getY(ib)
        val cx = (ax + bx) / 2f; val cy = (ay + byy) / 2f
        val d = hypot(bx - ax, byy - ay)
        if (!pinchActive) {
            // en dessous de la tolérance, le double tap à deux doigts ne bouge rien
            pinchKind = pinchKind(hypot(cx - pinchCx, cy - pinchCy), abs(d - pinchDist), pinchSlop, zoomLocked) ?: return
            pinchActive = true
        } else if (lastDist > 0f) {
            val dt = e.eventTime - pinchTime
            if (dt > 0) { // vitesse lissée du centre des deux doigts, en px/s
                pinchVx += 0.5f * ((cx - lastCx) * 1000f / dt - pinchVx)
                pinchVy += 0.5f * ((cy - lastCy) * 1000f / dt - pinchVy)
            }
            if (pinchKind == PinchKind.SCROLL && becomesZoom(abs(d - pinchDist), pinchSlop, zoomLocked)) { pinchKind = PinchKind.ZOOM; camera.pinchStart() }
            camera.panBy(cx - lastCx, cy - lastCy)
            // un zoom suit aussi les doigts ; un défilement, lui, ne zoome jamais
            if (pinchKind == PinchKind.ZOOM && camera.pinchBy(cx, cy, d / lastDist)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            cameraChanged()
        }
        lastCx = cx; lastCy = cy; lastDist = d; pinchTime = e.eventTime
    }

    /** Un doigt levé après un pincement : l'autre ne défile ni ne dessine jusqu'au relevé. */
    private fun endPinch(time: Long) {
        val moved = pinchActive
        releasePinch()
        // pas dans releasePinch : la page ne doit pas glisser sous le stylet
        if (moved && pinchKind == PinchKind.SCROLL && time - pinchTime < 60) glide(pinchVx, pinchVy)
        else if (moved) snapPage(camera.centerIndex(), 0f)
        endGesture()
    }

    private fun releasePinch() {
        if (!pinchActive) return
        pinchActive = false
        if (pinchKind == PinchKind.ZOOM) {
            val before = camera.scale
            camera.pinchEnd(lastCx, lastCy)
            if (camera.scale != before) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        cameraChanged()
    }

    // ------------------------------------------------------------------ tracé et gomme
    private fun pageAtScreen(sx: Float, sy: Float): Int {
        return camera.pageAt(camera.toWorldX(sx), camera.toWorldY(sy))
    }

    private fun beginDraw(e: MotionEvent, idx: Int) {
        val sx = e.getX(idx); val sy = e.getY(idx)
        if (erasing) {
            curTool = ToolKind.ERASER
            erasePartial = partialErase; erasePage = -1; haveLast = false
        } else {
            val pg = pageAtScreen(sx, sy)
            if (pg < 0) { activeId = -1; return } // départ hors page : rien
            curPage = pg; curTop = camera.topOf(pg); curLeft = camera.leftOf(pg)
        }
        freeShape = !erasing && tool == ToolKind.SHAPE && shapeKind == ShapeKind.FREE
        grabEdge(sx, sy)
        ruled = !erasing && edge == null && straight && tool.isInk
        if (!erasing) curTool = if (freeShape) shapePen else tool
        mode = M_DRAW
        current.clear(); predicted = null; shape = null; shapeBase = null; shapeMoving = false; liveShape = null
        predictor.record(e)
        if (erasing) {
            eraserX = sx; eraserY = sy; eraseTo(sx, sy)
        } else {
            addPoint(e, idx, -1)
            downX = sx; downY = sy
            if (ruled || edge != null) ruledPressure = current[0].pressure
            if (edge != null) alongEdge(sx, sy)
            if (recognizeShapes && !ruled && edge == null && curTool.isInk) { stillX = sx; stillY = sy; postDelayed(hold, HOLD_MS) }
        }
        invalidate()
    }

    private fun extendDraw(e: MotionEvent, idx: Int) {
        predictor.record(e)
        if (erasing) {
            for (h in 0 until e.historySize) eraseTo(e.getHistoricalX(idx, h), e.getHistoricalY(idx, h))
            eraserX = e.getX(idx); eraserY = e.getY(idx)
            eraseTo(eraserX, eraserY)
        } else if (edge != null) {
            if (activeIsStylus) ruledPressure = max(ruledPressure, pressureOf(e.getPressure(idx)))
            alongEdge(e.getX(idx), e.getY(idx))
        } else if (ruled) {
            val x = camera.toWorldX(e.getX(idx)) - curLeft; val y = camera.toWorldY(e.getY(idx)) - curTop
            // pression la plus forte du geste : au contact et au lever elle est presque nulle
            if (activeIsStylus) ruledPressure = max(ruledPressure, pressureOf(e.getPressure(idx)))
            val from = current[0]
            if (current.size > 1 || hypot(x - from.x, y - from.y) >= 0.3f) {
                val seg = straightPoints(from, x.coerceIn(0f, PAGE_W), y.coerceIn(0f, ph(curPage)), ruledPressure)
                current.clear(); current.addAll(seg)
            }
        } else if (curTool == ToolKind.SHAPE) {
            val x = e.getX(idx); val y = e.getY(idx)
            val s = current[0]
            liveShape = if (hypot(x - downX, y - downY) < SHAPE_MIN_DP * density) null else shapePoints(
                shapeKind, s.x, s.y, (camera.toWorldX(x) - curLeft).coerceIn(0f, PAGE_W), (camera.toWorldY(y) - curTop).coerceIn(0f, ph(curPage)),
            )
        } else {
            val base = shapeBase
            if (base != null) { // forme reconnue : au-delà de 6 dp, son point d'ancrage suit le stylet
                val x = e.getX(idx); val y = e.getY(idx)
                if (hypot(x - stillX, y - stillY) > SHAPE_MOVE_DP * density) shapeMoving = true
                if (shapeMoving) shape = moveAnchor(base, nearX, nearY, (x - stillX) / camera.scale, (y - stillY) / camera.scale, ph(curPage))
                invalidate(); return
            }
            for (h in 0 until e.historySize) addPoint(e, idx, h)
            addPoint(e, idx, -1)
            // le jitter du capteur continue d'envoyer des moves : seul un vrai déplacement relance l'attente
            if (recognizeShapes && curTool.isInk && hypot(e.getX(idx) - stillX, e.getY(idx) - stillY) > STILL_DP * density) {
                stillX = e.getX(idx); stillY = e.getY(idx)
                removeCallbacks(hold); postDelayed(hold, HOLD_MS)
            }
            predicted = null
            if (stabilized) predicted = rawTip // relie le trait lissé à la pointe
            else if (activeIsStylus) {
                val pe = predictor.predict()
                if (pe != null) {
                    predicted = StrokePoint(
                        camera.toWorldX(pe.x) - curLeft, camera.toWorldY(pe.y) - curTop, current.last().pressure, current.last().tilt,
                    )
                    pe.recycle()
                }
            }
        }
        invalidate()
    }

    private fun addPoint(e: MotionEvent, idx: Int, h: Int) {
        val x: Float; val y: Float; val p: Float; val tilt: Float
        if (h < 0) {
            x = e.getX(idx); y = e.getY(idx); p = e.getPressure(idx); tilt = e.getAxisValue(MotionEvent.AXIS_TILT, idx)
        } else {
            x = e.getHistoricalX(idx, h); y = e.getHistoricalY(idx, h)
            p = e.getHistoricalPressure(idx, h); tilt = e.getHistoricalAxisValue(MotionEvent.AXIS_TILT, idx, h)
        }
        val pressure = if (activeIsStylus) pressureOf(p) else 0.6f
        val px = camera.toWorldX(x) - curLeft; val py = camera.toWorldY(y) - curTop
        val raw = StrokePoint(px, py, pressure, tilt)
        rawTip = raw
        val last = current.lastOrNull() ?: run { current.add(raw); smoothFrom = raw; return }
        val dx = px - last.x; val dy = py - last.y
        if (dx * dx + dy * dy < 0.09f) return // < 0.3 unité : inutile
        if (stabilized) {
            // selon la distance parcourue, pas le nombre de points : même effet quelle que soit la cadence du stylet
            val step = hypot(px - smoothFrom.x, py - smoothFrom.y)
            if (step < 0.3f) return
            smoothFrom = raw
            val k = 1f - exp(-step / (SMOOTH_LAG * smoothing))
            current.add(StrokePoint(last.x + dx * k, last.y + dy * k, pressure, tilt))
        } else current.add(raw)
    }

    /** Pression du stylet après le réglage de sensibilité (stylos seulement). */
    private fun pressureOf(raw: Float): Float {
        val p = raw.coerceIn(0.05f, 1f)
        return if (curTool.isPen) (0.6f + (p - 0.6f) * 2f * pressureSens).coerceIn(0.05f, 1f) else p
    }

    /** Points du trait en cours ; stabilisé, il finit sur le dernier point brut. */
    private fun withTip(): List<StrokePoint> {
        val tip = rawTip
        val last = current.lastOrNull()
        if (!stabilized || tip == null || last == null) return current.toList()
        val dx = tip.x - last.x; val dy = tip.y - last.y
        // au lever, le stylet n'appuie plus : sans la pression d'avant, le trait finirait en fil
        return if (dx * dx + dy * dy < 0.09f) current.toList() else current + tip.copy(pressure = last.pressure)
    }

    // un repère repasse sur lui-même : en tirets il serait illisible
    private fun lineFor(t: ToolKind) =
        if (t == ToolKind.HIGHLIGHTER || curTool == ToolKind.SHAPE && shapeKind.isAxes) LineStyle.SOLID else line

    private fun fillFor(pts: List<StrokePoint>) = fill?.takeIf { isClosed(pts) }

    private fun finishDraw() {
        if (mode != M_DRAW) return
        removeCallbacks(hold)
        if (erasing) {
            if (erasePage in pages.indices) {
                val pid = pages[erasePage].id
                if (erasePartial) {
                    if (work.isNotEmpty()) {
                        val out = ArrayList<Stroke>()
                        for (l in work.values) for (f in l) out.add(f.copy(id = newId()))
                        onEdit(pid, work.keys.toSet(), Items(strokes = out))
                    }
                } else if (hidden.isNotEmpty()) onEdit(pid, hidden.toSet(), Items())
                if (tool == ToolKind.ERASER && (work.isNotEmpty() || hidden.isNotEmpty())) onErased()
            }
        } else if (curTool == ToolKind.SHAPE) {
            val pts = liveShape
            if (pts != null && curPage < pages.size) {
                val f = fillFor(pts)
                kept = Kept(curPage, shapePen, color, widthDp, lineFor(shapePen), pts, f)
                onShapeFinished(pages[curPage].id, shapePen, color, widthDp, lineFor(shapePen), pts, f)
            }
        } else if (curPage < pages.size && (current.size >= 2 || activeIsStylus && !deselecting && !freeShape)) {
            val w = widthDp
            val drawn = withTip()
            // tracé libre : redressé au lever ; non reconnu, il reste tel quel et n'est pas une forme
            val found = shape ?: if (freeShape) recognizeShape(drawn)?.let { anchoredToStart(it, drawn) } else null
            val pts = found ?: drawn
            val l = lineFor(curTool)
            val f = if (freeShape && found != null) fillFor(pts) else null
            kept = Kept(curPage, curTool, color, w, l, pts, f)
            if (found != null) onShapeFinished(pages[curPage].id, curTool, color, w, l, pts, f)
            else onStrokeFinished(pages[curPage].id, curTool, color, w, l, pts)
        }
        current.clear(); predicted = null; shape = null; shapeBase = null; shapeMoving = false; liveShape = null
        edge = null
        endGesture()
    }

    /** Gomme du segment entre le dernier point et (sx, sy), sur la page du premier point touché. */
    private fun eraseTo(sx: Float, sy: Float) {
        if (erasePage < 0) {
            val pg = pageAtScreen(sx, sy)
            if (pg < 0 || pg >= pages.size) return
            erasePage = pg; haveLast = false
        }
        if (erasePage >= pages.size) return
        val x = camera.toWorldX(sx) - camera.leftOf(erasePage); val y = camera.toWorldY(sy) - camera.topOf(erasePage)
        if (!haveLast) { lastEx = x; lastEy = y; haveLast = true }
        eraseSeg(lastEx, lastEy, x, y)
        lastEx = x; lastEy = y
    }

    private fun eraseSeg(x0: Float, y0: Float, x1: Float, y1: Float) {
        val r = eraserRadiusPx / camera.scale // rayon constant à l'écran
        val minX = min(x0, x1); val maxX = max(x0, x1); val minY = min(y0, y1); val maxY = max(y0, y1)
        for (s in pages[erasePage].strokes) {
            if (s.kind !in eraseKinds) continue
            val reach = r + s.widthDp / 2f
            val cut = work[s.id]
            if (cut == null) {
                if (s.id in hidden) continue
                val b = s.bounds()
                if (b[2] < minX - reach || b[0] > maxX + reach || b[3] < minY - reach || b[1] > maxY + reach) continue
                val res = eraseSegment(s.points, x0, y0, x1, y1, reach) ?: continue
                hidden.add(s.id)
                // un morceau n'est plus une forme : ni fond ni sorte « forme »
                // un repère à courbes s'efface en entier : des fragments n'auraient plus de fenêtre
                if (erasePartial) work[s.id] = if (s.plot != null) emptyList() else res.filter { it.isNotEmpty() }.map { s.copy(points = it, shape = false, fill = null) }
            } else { // déjà coupé dans ce geste : on recoupe ses fragments
                var changed = false
                val next = ArrayList<Stroke>()
                for (f in cut) {
                    val res = eraseSegment(f.points, x0, y0, x1, y1, reach)
                    if (res == null) next.add(f) else { changed = true; for (p in res) if (p.isNotEmpty()) next.add(f.copy(points = p)) }
                }
                if (changed) work[s.id] = next
            }
        }
    }

    // ------------------------------------------------------------------ lasso, tap texte
    private fun tapAt(sx: Float, sy: Float, kind: Int) {
        val pg = pageAtScreen(sx, sy)
        val deselect = kind == TAP_PICK || (kind == TAP_FREE && selection.isNotEmpty() && tool != ToolKind.ERASER)
        if (pg < 0 || pg >= pages.size) { if (deselect) onSelect(emptySet()); return }
        val px = camera.toWorldX(sx) - camera.leftOf(pg); val py = camera.toWorldY(sy) - camera.topOf(pg)
        val page = shown(pages[pg])
        when (kind) {
            TAP_PICK -> onSelect(itemAt(lassoable(page), px, py, 12f * density / camera.scale, textH)?.let { setOf(it) } ?: emptySet())
            TAP_TEXT -> onTextTap(page.id, px, py, textAt(if (comments) page else page.copy(texts = page.texts.filter { !it.comment }), px, py, textH))
            else -> { // doigt avec un outil d'écriture : ouvre un commentaire, sinon désélectionne
                val note = if (comments) textAt(page.copy(texts = page.texts.filter { it.comment }), px, py, textH) else null
                if (note != null) onTextTap(page.id, px, py, note) else if (deselect) onSelect(emptySet())
            }
        }
    }

    private fun beginPick(e: MotionEvent, idx: Int) {
        val sx = e.getX(idx); val sy = e.getY(idx)
        mode = M_PICK
        pickMoved = false
        downX = sx; downY = sy
        curPage = pageAtScreen(sx, sy)
        curTop = if (curPage >= 0) camera.topOf(curPage) else 0f
        curLeft = if (curPage >= 0) camera.leftOf(curPage) else 0f
        current.clear()
        if (curPage >= 0) current.add(StrokePoint(camera.toWorldX(sx) - curLeft, camera.toWorldY(sy) - curTop, 1f, 0f))
    }

    private fun movePick(e: MotionEvent) {
        val i = e.findPointerIndex(activeId)
        if (i < 0) return
        fun add(x: Float, y: Float) {
            if (!pickMoved && hypot(x - downX, y - downY) > slop) pickMoved = true
            if (pickMoved && tool == ToolKind.LASSO && curPage >= 0) current.add(StrokePoint(camera.toWorldX(x) - curLeft, camera.toWorldY(y) - curTop, 1f, 0f))
        }
        for (h in 0 until e.historySize) add(e.getHistoricalX(i, h), e.getHistoricalY(i, h))
        add(e.getX(i), e.getY(i))
        invalidate()
    }

    private fun finishPick() {
        if (mode != M_PICK) return
        if (!pickMoved) tapAt(downX, downY, if (tool == ToolKind.LASSO) TAP_PICK else TAP_TEXT)
        else if (tool == ToolKind.LASSO && curPage in pages.indices && current.size >= 3) onSelect(lassoPick(lassoable(shown(pages[curPage])), current.toList(), textH))
        current.clear()
        endGesture()
    }

    // ------------------------------------------------------------------ manipulation de la sélection
    private fun clearPreview() {
        manXf = null; manPreview = null; manPreviewBox = null
    }

    /** Calcule le cadre de sélection à l'écran (avec l'aperçu en cours) ; false s'il n'y a rien à montrer. */
    private fun selGeom(): Boolean {
        val box = selBox ?: return false
        if (selPage !in pages.indices) return false
        val preview = manPreviewBox
        val b = preview ?: box
        val xf = if (preview != null) null else manXf
        val s = camera.scale
        val f = xf?.scale ?: 1f
        gDeg = xf?.degrees ?: 0f
        val a = Math.toRadians(gDeg.toDouble())
        gCos = cos(a).toFloat(); gSin = sin(a).toFloat()
        gCx = pageL(selPage) + (b.cx + (xf?.dx ?: 0f)) * s
        gCy = camera.ty + (camera.topOf(selPage) + b.cy + (xf?.dy ?: 0f)) * s
        gHw = b.w / 2f * f * s + selMargin; gHh = b.h / 2f * f * s + selMargin
        val off = gHw + ROTATE_GAP_DP * density
        gRx = if (gCx + gCos * off > width - 16f * density) -off else off
        return true
    }

    /** Bout [end] de la ligne sélectionnée, à l'écran, aperçu compris. */
    private fun lineEndOnScreen(end: Int): PointF? = onScreen { s -> lineTips(s).let { if (end == 0) it.first else it.second } }

    /** Les trois sommets du triangle sélectionné, à l'écran. */
    private fun cornersOnScreen(): List<PointF> = if (selTriangle) (0..2).mapNotNull { k -> onScreen { it.points[k] } } else emptyList()

    private fun onScreen(point: (Stroke) -> StrokePoint): PointF? {
        val p = point((manPreview ?: selItems)?.strokes?.firstOrNull() ?: return null)
        val xf = if (manPreview == null) manXf else null
        val x = xf?.x(p.x, p.y) ?: p.x; val y = xf?.y(p.x, p.y) ?: p.y
        return PointF(pageL(selPage) + x * camera.scale, camera.ty + (camera.topOf(selPage) + y) * camera.scale)
    }

    /** Places des poignées carrées (-1, 0, 1) : les coins, puis les côtés si l'étirement est permis et le cadre assez grand. */
    private fun handles(): List<Pair<Int, Int>> {
        val out = arrayListOf(-1 to -1, 1 to -1, -1 to 1, 1 to 1)
        val core = selCore
        if (selStretch && core != null) {
            val min = SIDE_HANDLES_DP * density / 2f
            if (gHh >= min && core.w >= 1f) { out.add(-1 to 0); out.add(1 to 0) }
            if (gHw >= min && core.h >= 1f) { out.add(0 to -1); out.add(0 to 1) }
        }
        // les sommets d'un triangle passent avant les poignées qu'ils recouvrent
        for (p in cornersOnScreen()) {
            val dx = p.x - gCx; val dy = p.y - gCy
            val lx = dx * gCos + dy * gSin; val ly = -dx * gSin + dy * gCos
            out.removeAll { (hx, hy) -> hypot(lx - hx * gHw, ly - hy * gHh) < handleHitPx }
        }
        return out
    }

    /**
     * Opération sous le point écran, ou -1. Lasso : tout le cadre déplace. Autres outils : seulement le contour du cadre
     * ou d'un trait sélectionné (à 16 dp), pour pouvoir écrire dans une forme.
     */
    private fun hitSel(sx: Float, sy: Float): Int {
        if (selection.isEmpty() || !selGeom()) return -1
        val items = selItems ?: return -1
        val dx = sx - gCx; val dy = sy - gCy
        val lx = dx * gCos + dy * gSin; val ly = -dx * gSin + dy * gCos
        val lasso = tool == ToolKind.LASSO
        val r = outlineHitPx; val ax = abs(lx); val ay = abs(ly)
        val px = camera.toWorldX(sx) - camera.leftOf(selPage); val py = camera.toWorldY(sy) - camera.topOf(selPage)
        fun onStroke() = items.strokes.any { distToStroke(it.points, px, py) <= r / camera.scale + it.widthDp / 2f }
        // poignée la plus proche dans la zone de toucher
        var best = -1; var bd = handleHitPx
        if (selLine) {
            for (end in 0..1) {
                val p = lineEndOnScreen(end) ?: continue
                hypot(sx - p.x, sy - p.y).let { if (it <= bd) { best = OP_END + end; bd = it } }
            }
        } else {
            hypot(lx - gRx, ly).let { if (it <= bd) { best = OP_ROT; bd = it } }
            for ((hx, hy) in handles()) {
                hypot(lx - hx * gHw, ly - hy * gHh).let { if (it <= bd) { best = OP_HANDLE + (hx + 1) * 3 + (hy + 1); bd = it } }
            }
            cornersOnScreen().forEachIndexed { k, p -> hypot(sx - p.x, sy - p.y).let { if (it <= bd) { best = OP_CORNER + k; bd = it } } }
        }
        val inside = ax <= gHw && ay <= gHh
        val move = when {
            selLine -> lasso && inside || onStroke()
            lasso -> inside
            else -> ax <= gHw + r && ay <= gHh + r && (ax >= gHw - r || ay >= gHh - r) || onStroke()
        }
        // petit cadre : près du centre on déplace, même si une poignée est à portée
        return if (move && (best < 0 || hypot(lx, ly) < bd)) OP_MOVE else best
    }

    private fun beginManip(e: MotionEvent, idx: Int, op: Int) = beginManip(e.getX(idx), e.getY(idx), op)

    private fun beginManip(sx: Float, sy: Float, op: Int) {
        mode = M_MANIP
        manOp = op; manPage = selPage; manBox = selBox; manItems = selItems; manCore = selCore
        manMoved = false
        clearPreview()
        downX = sx; downY = sy
        manPx = camera.toWorldX(sx) - camera.leftOf(manPage); manPy = camera.toWorldY(sy) - camera.topOf(manPage)
        guideX = null; guideY = null
        manTargets = if (op != OP_MOVE || !alignObjects || manPage !in pages.indices) null else {
            val p = shown(pages[manPage])
            val others = p.images.filter { it.id !in selection }.map { boxOf(it) } +
                p.texts.filter { !it.comment && it.id !in selection }.map { boxOf(it, textH) }
            snapTargets(others, PAGE_W, p.style.h)
        }
    }

    /**
     * Déplacement de la sélection commandé hors du canevas (bouton de la barre). [phase] : 0 début, 1 déplacement
     * [dx], [dy] cumulé en pixels, 2 fin, 3 annulé.
     */
    fun dragSelection(phase: Int, dx: Float, dy: Float) {
        val dragging = mode == M_MANIP && activeId == DRAG_ID
        when (phase) {
            0 -> {
                if (readOnly || mode != M_NONE || !selGeom()) return
                clearPreview(); hidden.clear()
                dragX = gCx; dragY = gCy
                beginManip(dragX, dragY, OP_MOVE)
                activeId = DRAG_ID; activeIsStylus = false
            }
            1 -> if (dragging) manipTo(dragX + dx, dragY + dy)
            2 -> if (dragging) finishManip()
            3 -> if (dragging) cancelGesture()
        }
        invalidate()
    }

    private fun moveManip(e: MotionEvent) {
        val i = e.findPointerIndex(activeId)
        if (i >= 0) manipTo(e.getX(i), e.getY(i))
    }

    private fun manipTo(sx: Float, sy: Float) {
        val b = manBox ?: return
        val items = manItems ?: return
        if (!manMoved) {
            if (hypot(sx - downX, sy - downY) < slop) return
            manMoved = true
            hidden.addAll(items.ids) // le rendu net n'inclut plus la sélection, elle est dessinée en aperçu
        }
        var px = camera.toWorldX(sx) - camera.leftOf(manPage); var py = camera.toWorldY(sy) - camera.topOf(manPage)
        if (manOp >= OP_END && manOp < OP_HANDLE) {
            val end = manOp - OP_END; val corner = manOp - OP_CORNER
            val st = items.strokes[0]
            val from = if (corner >= 0) st.points[corner] else lineTips(st).let { if (end == 0) it.first else it.second }
            // le bout suit le stylet sans sauter sous la pointe au départ
            val (x, y) = onPage(from.x + px - manPx, from.y + py - manPy, ph(manPage))
            manPreview = Items(strokes = listOf(if (corner >= 0) moveCorner(st, corner, x, y) else moveLineEnd(st, end, x, y)))
            manPreviewBox = boxOf(manPreview!!, textH)
            invalidate()
            return
        }
        var dx = 0f; var dy = 0f; var deg = 0f
        when {
            manOp >= OP_HANDLE -> {
                val (x, y) = onPage(px, py, ph(manPage))
                px = x; py = y
                val hx = (manOp - OP_HANDLE) / 3 - 1; val hy = (manOp - OP_HANDLE) % 3 - 1
                val xf = handleXf(b, manCore ?: b, hx, hy, px - manPx, py - manPy, MIN_SEL, MAX_SEL)
                manXf = xf
                if (xf.scale != 1f || xf.sx != 1f || xf.sy != 1f) { // l'épaisseur ne change pas : la matrice seule ne suffit pas
                    // shortcut: tous les points recopiés à chaque image ; à alléger si étirer une page entière saccade
                    val out = items.transformed(xf, textH)
                    manPreview = out; manPreviewBox = boxOf(out, textH)
                } else { manPreview = null; manPreviewBox = null }
                invalidate()
                return
            }
            manOp == OP_MOVE -> { dx = px - manPx; dy = py - manPy }
            else -> {
                var d = Math.toDegrees((atan2(py - b.cy, px - b.cx) - atan2(manPy - b.cy, manPx - b.cx)).toDouble()).toFloat()
                while (d > 180f) d -= 360f
                while (d < -180f) d += 360f
                val k = (d / 45f).roundToInt() * 45f
                deg = if (abs(d - k) < 4f) k else d
            }
        }
        // accroche calculée depuis la position du stylet : continuer le geste libère le cadre
        manTargets?.let {
            val s = snap(b, dx, dy, it, SNAP_DP * density / camera.scale)
            dx = s.dx; dy = s.dy; guideX = s.x; guideY = s.y
        }
        // le centre reste sur la page
        dx = (b.cx + dx).coerceIn(0f, PAGE_W) - b.cx; dy = (b.cy + dy).coerceIn(0f, ph(manPage)) - b.cy
        manXf = Xf(b.cx, b.cy, 1f, deg, dx, dy)
        invalidate()
    }

    private fun finishManip() {
        if (mode != M_MANIP) return
        val items = manItems
        val out = manPreview ?: manXf?.let { xf -> items?.transformed(xf, textH) }
        if (manMoved && out != null && items != null && manPage in pages.indices) {
            onEdit(pages[manPage].id, items.ids, out)
        } else if (manMoved) {
            clearPreview(); hidden.clear()
        } else if (tool == ToolKind.LASSO && activeId != DRAG_ID) {
            tapAt(downX, downY, TAP_PICK) // simple tap dans le cadre : sélectionne l'élément touché
        }
        endGesture()
    }

    // ------------------------------------------------------------------ dessin
    private fun pageT(i: Int) = camera.ty + camera.topOf(i) * camera.scale

    private fun pageL(i: Int) = camera.tx + camera.leftOf(i) * camera.scale

    private fun pageMatrix(c: Canvas, i: Int) {
        c.translate(pageL(i), pageT(i))
        c.scale(camera.scale, camera.scale)
    }

    private fun clipToPage(c: Canvas, i: Int) {
        val l = pageL(i); val t = pageT(i)
        c.clipRect(l, t, l + PAGE_W * camera.scale, t + ph(i) * camera.scale)
    }

    private fun drawFrame(c: Canvas, i: Int) {
        val l = pageL(i); val t = pageT(i)
        c.drawRect(l - shadowPx, t - shadowPx / 2f, l + PAGE_W * camera.scale + shadowPx, t + ph(i) * camera.scale + shadowPx * 1.5f, shadowPaint)
    }

    /** Zone visible de la page [i], en unités page. */
    private fun visibleClip(i: Int) {
        val s = camera.scale; val left = camera.leftOf(i); val top = camera.topOf(i)
        clipR.set(-camera.tx / s - left, -camera.ty / s - top, (width - camera.tx) / s - left, (height - camera.ty) / s - top)
    }

    /** Image nette pour la caméra actuelle (les pages ont pu changer depuis). */
    private fun snapshotMatches() = shot.let { it != null && it.scale == camera.scale && it.tx == camera.tx && it.ty == camera.ty }

    /**
     * Met l'image nette à jour : sur place si c'est peu de travail, sinon en arrière-plan ; l'ancienne reste alors
     * affichée, avec les ajouts par-dessus. false s'il n'y a pas d'image pour la caméra actuelle.
     */
    private fun refreshSharp(): Boolean {
        val s = shot; val b = sharp
        if (s == null || b == null || b.width != width || b.height != height || !snapshotMatches()) { requestSharp(); return false }
        val first = camera.firstVisible()
        val same = s.first == first && s.plates.size == camera.lastVisible() - first + 1 && s.plates.withIndex().all { (k, q) ->
            val p = pages[first + k]
            q.page.id == p.id && q.left == pageL(first + k) && q.top == pageT(first + k) && q.page.style == p.style
        }
        if (!same) { requestSharp(); return true }
        if (s.look == look && s.pages === pages && s.hidden == hidden) return true
        val diffs = s.plates.mapIndexed { k, q -> pageDiff(q.page, s.hidden, pages[first + k], hidden, textH) }
        val cost = diffs.withIndex().sumOf { (k, d) -> if (d == null || d.onTop) 0 else redrawCost(pages[first + k], hidden, d.damage) }
        if (s.look != look || cost > LIGHT) {
            for ((k, d) in diffs.withIndex()) if (d != null) overlay.add(first + k to d.added)
            requestSharp()
            return true
        }
        val c = Canvas(b)
        val plates = s.plates.mapIndexed { k, q -> Plate(pages[first + k], q.left, q.top, q.bg, q.bgRect) }
        for ((k, d) in diffs.withIndex()) {
            if (d == null) continue
            val q = plates[k]
            if (d.onTop) {
                c.save(); c.translate(q.left, q.top); c.scale(s.scale, s.scale); c.clipRect(0f, 0f, PAGE_W, q.page.style.h)
                for (st in d.added.strokes) PageRenderer.drawStroke(c, st)
                c.restore()
            } else for (z in d.damage) {
                // pixels entiers : la zone redessinée se raccorde exactement au reste
                val l = floor(q.left + z.l * s.scale).coerceAtLeast(0f); val t = floor(q.top + z.t * s.scale).coerceAtLeast(0f)
                val r = ceil(q.left + z.r * s.scale).coerceAtMost(width.toFloat()); val bt = ceil(q.top + z.b * s.scale).coerceAtMost(height.toFloat())
                if (l >= r || t >= bt) continue
                c.save(); c.clipRect(l, t, r, bt)
                drawPlate(c, q, s.scale, RectF(l, t, r, bt), hidden, comments, imageOf) { true }
                c.restore()
            }
        }
        shot = Shot(plates, first, pages, HashSet(hidden), look, s.scale, s.tx, s.ty)
        return true
    }

    /** Dessine une page de l'image nette, limitée à [area] (pixels écran). Appelable hors du thread principal. */
    private fun drawPlate(
        c: Canvas, q: Plate, scale: Float, area: RectF, skip: Set<Long>, notes: Boolean,
        imgs: (String) -> Bitmap?, go: () -> Boolean,
    ) {
        c.save(); c.translate(q.left, q.top); c.scale(scale, scale)
        val clip = RectF((area.left - q.left) / scale, (area.top - q.top) / scale, (area.right - q.left) / scale, (area.bottom - q.top) / scale)
        clip.inset(-3f, -3f) // ce tri ignore l'épaisseur des lignes du papier : sans marge, une ligne au bord de la zone manquerait
        PageRenderer.draw(c, q.page, imgs, skip, clip, q.bg, true, notes, q.bgRect, go = go, closed = showClosed)
        c.restore()
    }

    /** Lance le rendu complet de l'image nette en arrière-plan ; un seul à la fois, abandonné si la caméra bouge. */
    private fun requestSharp() {
        if (sharpPending) return
        sharpPending = true
        if (!snapshotMatches()) regions.clear() // un rendu net ne vaut que pour la caméra qui l'a demandé
        val w = width; val h = height; val gen = camGen; val bgc = bgColor; val notes = comments
        val first = camera.firstVisible()
        val plates = (first..camera.lastVisible()).map { i ->
            val p = pages[i]; val reg = regionFor(i)
            Plate(p, pageL(i), pageT(i), reg?.bmp ?: bgOf(p.style), reg?.rect)
        }
        val s = Shot(plates, first, pages, HashSet(hidden), look, camera.scale, camera.tx, camera.ty)
        val ex = sharpExec ?: Executors.newSingleThreadExecutor().also { sharpExec = it }
        val buf = spare?.takeIf { it.width == w && it.height == h }
        ex.execute {
            val bmp = try {
                (buf ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)).also { b ->
                    b.eraseColor(bgc)
                    val c = Canvas(b)
                    for (q in plates) {
                        c.drawRect(
                            q.left - shadowPx, q.top - shadowPx / 2f,
                            q.left + PAGE_W * s.scale + shadowPx, q.top + q.page.style.h * s.scale + shadowPx * 1.5f, shadowPaint,
                        )
                        drawPlate(c, q, s.scale, RectF(0f, 0f, w.toFloat(), h.toFloat()), s.hidden, notes, thumbImageOf) { gen == camGen }
                    }
                }
            } catch (oom: OutOfMemoryError) { null }
            post {
                if (sharpExec !== ex) return@post // vue détachée entre-temps
                sharpPending = false
                if (bmp == null) return@post // mémoire pleine : les vignettes restent affichées, nouvel essai au prochain dessin
                if (gen == camGen) {
                    spare = sharp; sharp = bmp; shot = s
                    removeCallbacks(warm); postDelayed(warm, 300)
                    removeCallbacks(regionJob); postDelayed(regionJob, 150)
                } else spare = bmp
                invalidate()
            }
        }
    }

    private fun drawMoving(c: Canvas) {
        c.drawColor(bgColor)
        val i0 = camera.firstVisible(); val i1 = camera.lastVisible()
        for (i in i0..i1) {
            drawFrame(c, i)
            c.save(); pageMatrix(c, i)
            val p = pages[i]
            val tb = thumbs.get(p.id)
            if (tb == null || tb.page.style.turn != p.style.turn) { // une vignette d'avant la rotation serait déformée
                visibleClip(i)
                PaperPainter.draw(c, p.style, clipR, bgOf(p.style))
                requestThumb(i)
            } else {
                tmp.set(0f, 0f, PAGE_W, p.style.h)
                c.drawBitmap(tb.bmp, null, tmp, thumbPaint)
                if (tb.page !== p) { // périmée : affichée en attendant la nouvelle, avec les traits écrits depuis
                    newInk(tb.page, p)?.forEach { PageRenderer.drawStroke(c, it) }
                    requestThumb(i)
                }
            }
            c.restore()
        }
        if (i0 > 0) requestThumb(i0 - 1)
        if (i1 < pages.size - 1) requestThumb(i1 + 1)
    }

    /** Traits écrits sur la page depuis l'état [a], ou null si autre chose a changé. */
    private fun newInk(a: Page, b: Page): List<Stroke>? =
        if (a.style != b.style) null else pageDiff(a, emptySet(), b, emptySet(), textH)?.takeIf { it.onTop }?.added?.strokes

    private fun requestThumb(i: Int) {
        val p = pages[i]
        if (thumbs.get(p.id)?.page === p || thumbPending[p.id] === p) return
        thumbPending[p.id] = p
        val old = thumbs.get(p.id)
        val ink = old?.let { newInk(it.page, p) }
        val closed = showClosed
        val ex = exec ?: Executors.newSingleThreadExecutor().also { exec = it }
        try {
            ex.execute {
                val bmp = try {
                    if (ink != null) PageRenderer.addInk(old.bmp, p, ink) else PageRenderer.thumbnail(p, THUMB_W, thumbImageOf, backgrounds?.let { bgBlocking(it, p.style) }, closed)
                } catch (oom: OutOfMemoryError) { null }
                post {
                    if (thumbPending[p.id] === p) {
                        thumbPending.remove(p.id)
                        if (bmp != null) { thumbs.put(p.id, Thumb(p, bmp)); invalidate() }
                    }
                }
            }
        } catch (rej: java.util.concurrent.RejectedExecutionException) {
            thumbPending.remove(p.id)
        }
    }

    // ------------------------------------------------------------------ fonds
    private fun bgKey(s: PageStyle): String? = s.bg?.let { "$it|${s.bgIndex}|${s.h}|${s.turn}" }

    /** Thread principal : le fond de page entière s'il est prêt ; sinon null et un rendu est lancé, puis invalidate. */
    private fun bgOf(style: PageStyle): Bitmap? {
        val k = bgKey(style) ?: return null
        bgCache.get(k)?.let { return it }
        val bk = backgrounds ?: return null
        if (k in bgFailed || !bgPending.add(k)) return null
        bgRun {
            val bmp = bgBlocking(bk, style)
            post {
                bgPending.remove(k)
                if (backgrounds === bk && bmp != null) { look++; invalidate() }
            }
        }
        return null
    }

    /** Hors thread principal : fond de page entière, rendu s'il n'est pas déjà en cache. */
    private fun bgBlocking(bk: PageBackgrounds, style: PageStyle): Bitmap? {
        val k = bgKey(style) ?: return null
        bgCache.get(k)?.let { return it }
        if (k in bgFailed) return null
        val bmp = try { bk.render(style, BG_W) } catch (oom: OutOfMemoryError) { null }
        if (backgrounds === bk) { if (bmp == null) bgFailed.add(k) else bgCache.put(k, bmp) }
        return bmp
    }

    private fun bgRun(job: () -> Unit) {
        val ex = bgExec ?: Executors.newSingleThreadExecutor().also { bgExec = it }
        try { ex.execute(job) } catch (rej: java.util.concurrent.RejectedExecutionException) {}
    }

    /** Rendu net de la page [i] s'il correspond à la caméra et au fond actuels, sinon oublié. */
    private fun regionFor(i: Int): Region? {
        val p = pages[i]
        val r = regions[p.id] ?: return null
        if (r.key == bgKey(p.style) && r.scale == camera.scale && r.tx == camera.tx && r.ty == camera.ty) return r
        regions.remove(p.id)
        return null
    }

    /** Au repos : pour chaque page visible dont le zoom dépasse la résolution du fond entier, rend la partie visible. */
    private fun requestRegions() {
        val bk = backgrounds ?: return
        if (moving || width == 0 || pages.isEmpty() || !snapshotMatches() || camera.scale <= BG_W / PAGE_W * 0.9f) return
        val gen = camGen; val sc = camera.scale; val tx = camera.tx; val ty = camera.ty
        for (i in camera.firstVisible()..camera.lastVisible()) {
            val p = pages[i]
            val key = bgKey(p.style) ?: continue
            if (regionFor(i) != null || !regionPending.add(p.id)) continue
            visibleClip(i)
            val rect = RectF(clipR)
            if (!rect.intersect(0f, 0f, PAGE_W, p.style.h)) { regionPending.remove(p.id); continue }
            val w = ceil(rect.width() * sc).toInt().coerceAtLeast(1); val h = ceil(rect.height() * sc).toInt().coerceAtLeast(1)
            val style = p.style
            bgRun {
                val bmp = if (gen != camGen) null else try { bk.renderRegion(style, rect, w, h) } catch (oom: OutOfMemoryError) { null }
                post {
                    regionPending.remove(p.id)
                    val cur = pages.firstOrNull { it.id == p.id }
                    if (bmp != null && backgrounds === bk && gen == camGen && cur != null && bgKey(cur.style) == key) {
                        regions[p.id] = Region(key, rect, sc, tx, ty, bmp)
                        look++; invalidate()
                    }
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        overlay.clear()
        if (!moving && pages.isNotEmpty() && refreshSharp()) canvas.drawBitmap(sharp!!, 0f, 0f, null) else drawMoving(canvas)
        for ((i, items) in overlay) {
            canvas.save(); clipToPage(canvas, i); pageMatrix(canvas, i)
            PageRenderer.drawItems(canvas, items, imageOf, closed = showClosed)
            canvas.restore()
        }
        drawFragments(canvas)
        drawManipPreview(canvas)
        val selectionBox = drawSelection(canvas)
        if (selectionBox != lastSelectionBox) { lastSelectionBox = selectionBox; onSelectionBox(selectionBox) }
        val pressBox = drawPressed(canvas)
        if (pressBox != pressedBox) { pressedBox = pressBox; onPressedBox(pressBox) }
        kept?.let { if (it.page < pages.size) drawLive(canvas, it.page, it.tool, it.color, it.width, it.line, it.pts, null, it.fill) }
        if (mode == M_DRAW) {
            if (erasing) canvas.drawCircle(eraserX, eraserY, eraserRadiusPx, eraserPaint)
            else if (curTool == ToolKind.SHAPE) liveShape?.let { drawLive(canvas, curPage, shapePen, color, widthDp, lineFor(shapePen), it, null, fillFor(it)) }
            else drawLive(
                canvas, curPage, curTool, color, widthDp, lineFor(curTool), shape ?: current, if (shape != null) null else predicted,
                if (freeShape) shape?.let(::fillFor) else null,
            )
        } else if (mode == M_PICK && tool == ToolKind.LASSO) drawLoop(canvas)
        if (instrumentShown) instrument?.let { kind ->
            instr.ensure(kind, pages)?.let { p ->
                val i = camera.pageAt(p.cx, p.cy).takeIf { it >= 0 } ?: camera.centerIndex()
                instr.draw(canvas, p, pages.getOrNull(i)?.style?.color ?: DEFAULT_PAPER_COLOR, accent)
            }
        }
    }

    private fun drawLive(
        c: Canvas, page: Int, tool: ToolKind, color: Int, width: Float, line: LineStyle, pts: List<StrokePoint>, extra: StrokePoint?,
        fill: Int?,
    ) {
        c.save(); clipToPage(c, page); pageMatrix(c, page)
        PageRenderer.drawStroke(c, tool, color, width, pts, extra, line, fill, dash)
        c.restore()
    }

    /** Gomme partielle : fragments restants des traits touchés, dessinés à la place. */
    private fun drawFragments(c: Canvas) {
        if (work.isEmpty() || erasePage !in pages.indices) return
        c.save(); clipToPage(c, erasePage); pageMatrix(c, erasePage)
        for (l in work.values) for (f in l) PageRenderer.drawStroke(c, f)
        c.restore()
    }

    /** Sélection en cours de déplacement : la matrice du canvas applique la transformation, rien n'est recalculé. */
    private fun drawManipPreview(c: Canvas) {
        val preview = manPreview
        val xf = manXf; val b = manBox; val items = manItems
        if (preview != null && manPage in pages.indices) {
            c.save(); clipToPage(c, manPage); pageMatrix(c, manPage)
            PageRenderer.drawItems(c, preview, imageOf, closed = showClosed)
            c.restore()
            return
        }
        if (xf == null || b == null || items == null || manPage !in pages.indices) return
        c.save(); clipToPage(c, manPage); pageMatrix(c, manPage)
        c.translate(b.cx + xf.dx, b.cy + xf.dy); c.rotate(xf.degrees); c.scale(xf.scale, xf.scale); c.translate(-b.cx, -b.cy)
        PageRenderer.drawItems(c, items, imageOf, closed = showClosed)
        c.restore()
        if (mode == M_MANIP) drawGuides(c)
    }

    private fun drawGuides(c: Canvas) {
        val left = pageL(manPage); val top = pageT(manPage)
        guideX?.let { val x = left + it * camera.scale; c.drawLine(x, top, x, top + ph(manPage) * camera.scale, guidePaint) }
        guideY?.let { val y = top + it * camera.scale; c.drawLine(left, y, left + PAGE_W * camera.scale, y, guidePaint) }
    }

    /** Dessine cadre et poignées ; renvoie la zone occupée à l'écran, null si rien n'est montré. */
    private fun drawSelection(c: Canvas): RectF? {
        if (selection.isEmpty() || tool == ToolKind.ERASER || tool == ToolKind.TEXT || !selGeom()) return null
        val r = HANDLE_DP * density
        val box = RectF()
        if (selLine) {
            val a = lineEndOnScreen(0) ?: return null
            val b = lineEndOnScreen(1) ?: return null
            for (p in arrayOf(a, b)) { c.drawCircle(p.x, p.y, r, handleFill); c.drawCircle(p.x, p.y, r, handleRim) }
            box.set(min(a.x, b.x) - r, min(a.y, b.y) - r, max(a.x, b.x) + r, max(a.y, b.y) + r)
        } else {
            val rr = ROTATE_DP * density
            c.save(); c.translate(gCx, gCy); c.rotate(gDeg)
            c.drawRect(-gHw, -gHh, gHw, gHh, selPaint)
            c.drawLine(if (gRx < 0f) -gHw else gHw, 0f, gRx, 0f, guidePaint)
            for ((hx, hy) in handles()) {
                val x = hx * gHw; val y = hy * gHh
                c.drawRect(x - r, y - r, x + r, y + r, handleFill); c.drawRect(x - r, y - r, x + r, y + r, handleRim)
            }
            drawRotateButton(c, gRx, rr)
            c.restore()
            for (p in cornersOnScreen()) { c.drawCircle(p.x, p.y, r, handleFill); c.drawCircle(p.x, p.y, r, handleRim) }
            // zone : les quatre coins tournés et le bouton de rotation
            val ex = abs(gCos) * gHw + abs(gSin) * gHh + r; val ey = abs(gSin) * gHw + abs(gCos) * gHh + r
            box.set(gCx - ex, gCy - ey, gCx + ex, gCy + ey)
            val bx = gCx + gCos * gRx; val by = gCy + gSin * gRx
            box.union(bx - rr, by - rr, bx + rr, by + rr)
        }
        return box.takeIf { it.right > 0f && it.bottom > 0f && it.left < width && it.top < height }
    }

    /** Disque avec deux flèches en cercle. */
    private fun drawRotateButton(c: Canvas, x: Float, r: Float) {
        c.drawCircle(x, 0f, r, handleFill); c.drawCircle(x, 0f, r, handleRim)
        val q = r * 0.55f; val head = r * 0.28f
        arrowArc.set(x - q, -q, x + q, q)
        for (k in 0..1) {
            c.save(); c.rotate(180f * k, x, 0f)
            c.drawArc(arrowArc, 200f, 130f, false, handleRim)
            // pointe au bout de l'arc, à 330°
            val ex = x + q * 0.866f; val ey = -q * 0.5f
            c.drawLine(ex, ey, ex - head, ey - head * 0.3f, handleRim)
            c.drawLine(ex, ey, ex + head * 0.25f, ey - head, handleRim)
            c.restore()
        }
    }

    private fun drawLoop(c: Canvas) {
        if (current.size < 2) return
        loopPath.rewind()
        for (k in current.indices) {
            val p = current[k]
            val x = camera.tx + (curLeft + p.x) * camera.scale; val y = camera.ty + (curTop + p.y) * camera.scale
            if (k == 0) loopPath.moveTo(x, y) else loopPath.lineTo(x, y)
        }
        c.drawPath(loopPath, loopPaint)
    }

    private companion object {
        const val M_NONE = 0
        const val M_DRAW = 1
        const val M_SCROLL = 2
        const val M_PINCH = 3
        const val M_PICK = 4
        const val M_MANIP = 5
        const val M_INSTR = 6
        const val M_WORDS = 7 // appui long sur un PDF : étend les mots choisis
        const val M_HELD = 8 // menu de l'appui long ouvert : rien jusqu'au relevé
        val PEN_MODES = setOf(M_DRAW, M_PICK, M_MANIP, M_INSTR, M_WORDS, M_HELD)
        const val PRESS_MS = 550L
        const val PRESS_PEN_DP = 3f // au stylet : une petite lettre tracée lentement ne doit pas ouvrir le menu
        const val PALM_MS = 1500L
        const val OP_MOVE = 0
        const val OP_ROT = 2
        const val OP_END = 3 // puis 4 : les deux bouts d'une ligne
        const val OP_CORNER = 5 // puis 6 et 7 : les sommets d'un triangle
        const val OP_HANDLE = 10 // puis + (hx + 1) * 3 + (hy + 1)
        const val DRAG_ID = -2 // faux pointeur du déplacement commandé par la barre
        const val HANDLE_DP = 7f
        const val ROTATE_DP = 13f
        const val ROTATE_GAP_DP = 32f
        const val SIDE_HANDLES_DP = 72f
        const val TAP_NONE = 0
        const val TAP_PICK = 1
        const val TAP_TEXT = 2
        const val TAP_FREE = 3 // doigt avec un outil d'écriture : commentaire ou désélection
        const val MIN_SEL = 12f
        const val MAX_SEL = 3f * PAGE_H
        const val THUMB_W = 1000
        const val HOLD_MS = 450L
        const val SMOOTH_LAG = 20f // unités page : retard du trait sur le stylet à 100 % de stabilisation
        const val STILL_DP = 4f
        const val SHAPE_MOVE_DP = 6f // au-delà, une forme reconnue suit le stylet
        const val SHAPE_MIN_DP = 12f // en dessous, l'outil SHAPE ne crée rien
        const val SNAP_DP = 6f
        const val SNAP_MS = 250 // glissement jusqu'à la page
        const val BG_W = 1200 // largeur du fond de page entière
        const val LIGHT = 1500 // points de trait redessinés sans attendre sur le thread principal : quelques millisecondes
    }
}
