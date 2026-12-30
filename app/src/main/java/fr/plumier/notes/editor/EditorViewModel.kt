package fr.plumier.notes.editor

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteFullException
import android.graphics.RectF
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.plumier.notes.R
import fr.plumier.notes.canvas.LatexPainter
import fr.plumier.notes.canvas.PageRenderer
import fr.plumier.notes.data.NotesRepository
import fr.plumier.notes.data.PageTemplate
import fr.plumier.notes.geometry.TextHeight
import fr.plumier.notes.geometry.Xf
import fr.plumier.notes.geometry.axisLabelSize
import fr.plumier.notes.geometry.Box
import fr.plumier.notes.geometry.axisLabels
import fr.plumier.notes.geometry.axisLetters
import fr.plumier.notes.geometry.isAxes
import fr.plumier.notes.geometry.boxOf
import fr.plumier.notes.geometry.isPlottable
import fr.plumier.notes.geometry.movedAxisLetters
import fr.plumier.notes.geometry.plotted
import fr.plumier.notes.model.Plot
import fr.plumier.notes.geometry.transformed
import fr.plumier.notes.geometry.turned
import fr.plumier.notes.geometry.unturned
import fr.plumier.notes.model.AlignKind
import fr.plumier.notes.model.COMMENT_SIZE
import fr.plumier.notes.model.FontKind
import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.ItemKind
import fr.plumier.notes.model.Items
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.PageTint
import fr.plumier.notes.model.PenAction
import fr.plumier.notes.model.ShapeKind
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import fr.plumier.notes.model.isInk
import fr.plumier.notes.model.isPen
import fr.plumier.notes.text.Calc
import fr.plumier.notes.text.InkCalc
import fr.plumier.notes.text.InkLayout
import fr.plumier.notes.text.InkModel
import fr.plumier.notes.text.TextIndexer
import fr.plumier.notes.ui.InsertAt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import kotlin.math.min
import kotlin.math.roundToInt

private const val OPAQUE = 0xFF000000.toInt()
private const val MAX_RECENT_COLORS = 12
private const val RGB = 0xFFFFFF
private const val TEXT_MARGIN = 40f
private const val CALC_WAIT_MS = 600L
private var calcDownloadOffered = false // une seule proposition de téléchargement par ouverture de l'appli

/** Suggestion affichée à droite d'un « = » écrit à la main, en unités page. [answer] null : la lecture de l'écriture reste à télécharger. */
data class CalcHint(
    val pageId: Long, val x: Float, val y: Float, val bottom: Float, val height: Float, val color: Int,
    val expression: String = "", val answer: String? = null, val downloading: Boolean = false,
)

/** Presse-papiers de l'appli : vit autant que le processus, donc d'une page et d'une note à l'autre. */
private object Clip {
    val items = MutableStateFlow<Items?>(null) // observé : copier dans la fenêtre flottante, coller dans l'écran principal
    @Volatile var pages: List<Page> = emptyList()
}

/** Chaque outil garde ses réglages. [tool] est PEN, BALLPOINT ou PENCIL pour l'écriture ; [pen] retient le dernier des trois. */
data class ToolState(
    val tool: ToolKind = ToolKind.PEN,
    val pen: ToolKind = ToolKind.PEN,
    val penColor: Int = 0xFF1B1B1F.toInt(),
    val penWidth: Float = 3f,
    val hlColor: Int = 0x66FACC15,
    val hlWidth: Float = 14f,
    val eraserRadius: Float = 12f,
    val partialErase: Boolean = false,
    val eraseKinds: Set<ItemKind> = ItemKind.entries.toSet(), // sortes que la gomme efface
    val eraserAutoReturn: Boolean = false, // reprendre l'outil précédent après un coup de gomme
    val lassoKinds: Set<ItemKind> = ItemKind.entries.toSet(),
    val straight: Boolean = false, // stylos et surligneur : tout trait est une droite
    val shapeFill: Int? = null,
    val shapeAlpha: Float = 1f, // opacité du contour des formes, à part de celle des stylos
    val recentColors: List<Int> = emptyList(),
    val textSize: Float = 22f,
    val textColor: Int = 0xFF1B1B1F.toInt(),
    val textFont: FontKind = FontKind.SANS,
    val textAlign: AlignKind = AlignKind.LEFT,
    val comment: Boolean = false,
    val shapeKind: ShapeKind = ShapeKind.LINE,
    val customColors: List<Int> = emptyList(),
    val line: LineStyle = LineStyle.SOLID, // stylos et formes, pas le surligneur
    val dash: Dash = Dash(), // commun à tous les stylos et aux formes
    val pressureSens: Float = 0.5f, // 0 = épaisseur constante, 0,5 = pression telle quelle, 1 = très marquée
    val smoothing: Float = 0f, // stabilisation du tracé, de 0 à 1
) {
    val color get() = when (tool) {
        ToolKind.HIGHLIGHTER -> hlColor
        ToolKind.TEXT -> textColor
        ToolKind.SHAPE -> (penColor and RGB) or ((shapeAlpha * 255).roundToInt() shl 24)
        else -> penColor
    }
    val widthDp get() = if (tool == ToolKind.HIGHLIGHTER) hlWidth else penWidth
}

data class Settings(
    val fingerDraws: Boolean = false,
    val twoFingerUndo: Boolean = true,
    val lowerButton: PenAction = PenAction.ERASER, // bouton du stylet le plus proche de la pointe
    val upperButton: PenAction = PenAction.FLOATING_BAR,
    val floatingBar: Boolean = false,
    val simpleBar: Boolean = true, // une seule barre en haut, avec des stylos préréglés
    val horizontal: Boolean = false, // les pages défilent de gauche à droite
    val twoPages: Boolean = false, // deux pages côte à côte, sans effet en horizontal
    val tint: PageTint = PageTint.NONE,
    val showAnnotations: Boolean = true, // faux : on ne voit que le papier, les PDF et les images de fond
    val calc: Boolean = true, // propose le résultat des calculs écrits
    val recognizeShapes: Boolean = true,
    val alignObjects: Boolean = true, // le cadre d'une sélection déplacée s'accroche aux autres objets
    val showClosed: Boolean = false, // commentaires réglés visibles, atténués
    val zoomLocked: Boolean = false, // deux doigts défilent, sans jamais zoomer
    val scrollBar: ScrollSide = ScrollSide.RIGHT,
    val pagePill: Boolean = true, // pastille « 3 / 12 » en bas
    val barBottom: Boolean = false, // barres d'outils en bas de l'écran
    val barThemed: Boolean = false, // barre simple à la couleur du thème, au lieu du noir
    val toolOrder: List<BarButton> = centreTools, // toujours les six, une fois chacun
    val hiddenButtons: Set<BarButton> = emptySet(), // rangés dans le menu ⋯
)

enum class ScrollSide { RIGHT, LEFT, OFF }

/** Contenu d'un bloc de texte tel que saisi dans la boîte de dialogue. */
data class TextSpec(val text: String, val size: Float, val color: Int, val font: FontKind, val align: AlignKind)

data class EditorState(
    val title: String = "",
    val pages: List<Page> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val loading: Boolean = true,
    val missing: Boolean = false,
    val selection: Set<Long> = emptySet(),
    val canPaste: Boolean = false,
    val error: String? = null,
    val busy: Boolean = false,
    val canPastePages: Boolean = false,
    val trashUndo: TrashUndo? = null,
)

/** Pages qui viennent d'aller à la corbeille, et l'ordre d'avant pour « Annuler ». */
data class TrashUndo(val ids: List<Long>, val order: List<Long>)

/** Plusieurs actions en un seul pas d'annulation (style sur toutes les pages, rotation). */
private data class Group(val all: List<Action>) : Action {
    override fun forward() = all.flatMap { it.forward() }
    override fun backward() = all.asReversed().flatMap { it.backward() }
    override fun without(pageId: Long) = all.mapNotNull { it.without(pageId) }.takeIf { it.isNotEmpty() }?.let { Group(it) }
    override val weight: Int get() = all.sumOf { it.weight }
}

class EditorViewModel(private val app: Application) : AndroidViewModel(app) {
    private val repo = NotesRepository.get(app)
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val imagesDir get() = repo.imagesDir

    private var noteId = -1L
    private var openJob: Job? = null
    private var history = History()
    private val structure = Mutex() // sérialise insertions/déplacements/suppressions de pages
    private val textHeight: TextHeight = { PageRenderer.textHeight(it) }

    private fun fresh() = EditorState(canPaste = Clip.items.value != null, canPastePages = Clip.pages.isNotEmpty())

    private val _state = MutableStateFlow(fresh())
    val state: StateFlow<EditorState> = _state
    private val pages get() = _state.value.pages

    init {
        // drop(1) : seules les écritures qui échouent pendant que l'éditeur vit comptent
        viewModelScope.launch {
            repo.writeFailures.drop(1).collect {
                _state.update { s -> s.copy(error = app.getString(R.string.editor_write_failed)) }
            }
        }
    }

    private inline fun <reified E : Enum<E>> enumPref(key: String, def: E) =
        runCatching { enumValueOf<E>(prefs.getString(key, null)!!) }.getOrDefault(def)

    /** Au moins une sorte reste toujours active. */
    private fun kindsPref(key: String): Set<ItemKind> {
        val saved = prefs.getString(key, "")!!.split(',').mapNotNull { name -> ItemKind.entries.firstOrNull { it.name == name } }
        return saved.ifEmpty { ItemKind.entries }.toSet()
    }

    private fun savedTool() = ToolState().let { d ->
        val pen = enumPref("pen", ToolKind.PEN).takeIf { it.isPen } ?: ToolKind.PEN
        ToolState(
            tool = enumPref("tool", ToolKind.PEN).let { if (it.isPen) pen else it }, // une préférence « IMAGE » retombe sur le stylo
            pen = pen,
            penColor = prefs.getInt("penColor", d.penColor),
            penWidth = prefs.getFloat("penWidth", d.penWidth),
            // ancien surligneur opaque : on lui rend sa transparence
            hlColor = prefs.getInt("hlColor", d.hlColor).let { if (it ushr 24 == 0xFF) (it and RGB) or 0x66000000 else it },
            hlWidth = prefs.getFloat("hlWidth", d.hlWidth),
            eraserRadius = prefs.getFloat("eraserRadius", d.eraserRadius).coerceIn(4f, 40f),
            partialErase = prefs.getBoolean("partialErase", false),
            eraseKinds = kindsPref("eraseKinds"),
            eraserAutoReturn = prefs.getBoolean("eraserAutoReturn", false),
            lassoKinds = kindsPref("lassoKinds"),
            straight = prefs.getBoolean("straight", false),
            shapeFill = if (prefs.contains("shapeFill")) prefs.getInt("shapeFill", 0) else null,
            shapeAlpha = prefs.getFloat("shapeAlpha", 1f).coerceIn(0.05f, 1f),
            recentColors = prefs.getString("recentColors", "")!!.split(',').mapNotNull { it.toIntOrNull() }.take(MAX_RECENT_COLORS),
            textSize = prefs.getFloat("textSize", d.textSize).coerceIn(10f, 96f),
            textColor = prefs.getInt("textColor", d.textColor),
            textFont = enumPref("textFont", FontKind.SANS),
            textAlign = enumPref("textAlign", AlignKind.LEFT),
            comment = prefs.getBoolean("comment", false),
            shapeKind = enumPref("shapeKind", ShapeKind.LINE),
            customColors = prefs.getString("customColors", "")!!.split(',').mapNotNull { it.toIntOrNull() }.take(5),
            line = enumPref("line", LineStyle.SOLID),
            dash = Dash(prefs.getFloat("dashLen", 1f), prefs.getFloat("dashGap", 1f)).safe(),
            pressureSens = prefs.getFloat("pressureSens", d.pressureSens).coerceIn(0f, 1f),
            smoothing = prefs.getFloat("smoothing", d.smoothing).coerceIn(0f, 1f),
        )
    }
    private val _tool = MutableStateFlow(savedTool())
    val tool: StateFlow<ToolState> = _tool
    val templates = repo.templates.all
    val notes = repo.notes

    private fun savedSettings() = Settings(
        fingerDraws = prefs.getBoolean("fingerDraws", false),
        twoFingerUndo = prefs.getBoolean("twoFingerUndo", true),
        // avant la 0.9, un simple interrupteur « le bouton gomme »
        lowerButton = enumPref("lowerButton", if (prefs.getBoolean("buttonErases", true)) PenAction.ERASER else PenAction.NONE),
        upperButton = enumPref("upperButton", PenAction.FLOATING_BAR),
        floatingBar = prefs.getBoolean("floatingBar", false),
        // nouvelle clé en 1.2 : la barre simple devient le défaut, même là où la 1.1 avait enregistré « faux »
        simpleBar = prefs.getBoolean("singleBar", true),
        horizontal = prefs.getBoolean("horizontal", false), twoPages = prefs.getBoolean("twoPages", false),
        tint = enumPref("tint", PageTint.NONE),
        showAnnotations = prefs.getBoolean("showAnnotations", true),
        calc = prefs.getBoolean("calc", true),
        recognizeShapes = prefs.getBoolean("recognizeShapes", true),
        alignObjects = prefs.getBoolean("alignObjects", true),
        showClosed = prefs.getBoolean("showClosed", false),
        zoomLocked = prefs.getBoolean("zoomLocked", false),
        scrollBar = enumPref("scrollBar", ScrollSide.RIGHT),
        pagePill = prefs.getBoolean("pagePill", true),
        barBottom = prefs.getBoolean("barBottom", false),
        barThemed = prefs.getBoolean("barThemed", false),
        toolOrder = decodeToolOrder(prefs.getString("toolOrder", null)),
        hiddenButtons = decodeHidden(prefs.getString("hiddenButtons", null)),
    )
    private val _settings = MutableStateFlow(savedSettings())
    val settings: StateFlow<Settings> = _settings

    private fun savedPens(): PenBox {
        val pens = decodePens(prefs.getString("pens", null))
        return PenBox(pens, prefs.getInt("penActive", 0).coerceIn(pens.indices))
    }
    private val _pens = MutableStateFlow(savedPens())
    val pens: StateFlow<PenBox> = _pens

    // --- modèles récents, communs à tous les carnets ---
    private fun savedStyles() = decodeStyles(prefs.getString("recentStyles", null))
        .filter { s -> s.bg.let { it == null || File(imagesDir, it).exists() } }
    private val _recents = MutableStateFlow(savedStyles())
    val recents: StateFlow<List<PageStyle>> = _recents

    private fun used(style: PageStyle) {
        _recents.value = recentStyles(_recents.value, style)
        edit().putString("recentStyles", encodeStyles(_recents.value)).apply()
    }

    private val _trashed = MutableStateFlow<List<Page>>(emptyList())
    val trashed: StateFlow<List<Page>> = _trashed

    private suspend fun reloadTrash() {
        val note = noteId
        val list = repo.trashedPages(note)
        if (note == noteId) _trashed.value = list
    }

    init {
        viewModelScope.launch { Clip.items.collect { c -> _state.update { it.copy(canPaste = c != null) } } }
    }

    // --- fenêtre flottante : ce second éditeur suit les outils de l'écran principal, seul à enregistrer les réglages ---
    private var guest = false
    private val guestPrefs by lazy { app.getSharedPreferences("settings_popup", Context.MODE_PRIVATE) }
    private fun edit() = (if (guest) guestPrefs else prefs).edit()

    fun mirror(t: ToolState, s: Settings) {
        guest = true
        _tool.value = t
        _settings.value = s.copy(calc = false) // pas de calcul suggéré dans la fenêtre
        if (t.tool != ToolKind.LASSO) select(emptySet())
    }

    // une configuration vient d'être appliquée : on relit les préférences, l'outil en main reste
    init {
        viewModelScope.launch {
            Profiles.version.drop(1).collect {
                if (guest) return@collect
                _settings.value = savedSettings()
                _pens.value = savedPens()
                _tool.value = savedTool().let { t ->
                    val tool = _tool.value.tool
                    t.copy(tool = if (tool.isPen) t.pen else tool)
                }
                if (!_settings.value.calc) dismissCalc()
            }
        }
    }

    // --- lecture seule, propre à chaque carnet ---
    private val _readOnly = MutableStateFlow(false)
    val readOnly: StateFlow<Boolean> = _readOnly
    private val locked get() = _readOnly.value // garde-fou : aucune modification du contenu ne passe

    fun setReadOnly(v: Boolean) {
        if (noteId < 0) return
        if (v) { dismissCalc(); select(emptySet()) }
        _readOnly.value = v
        prefs.edit().putBoolean("readOnly_$noteId", v).apply()
    }

    // --- boutons du stylet ---
    fun penButton(button: PenButton, palette: List<Int>) =
        penAction(if (button == PenButton.LOWER) _settings.value.lowerButton else _settings.value.upperButton, palette)

    private fun penAction(a: PenAction, palette: List<Int>) {
        if (locked && a != PenAction.FLOATING_BAR && a != PenAction.READ_ONLY) return
        val t = _tool.value
        fun toggle(target: ToolKind) = switchTool(toggledTool(t.tool, target, enumPref("previousTool", ToolKind.ERASER), t.pen))
        when (a) {
            PenAction.NONE -> Unit
            PenAction.ERASER -> toggle(ToolKind.ERASER)
            PenAction.LAST_TOOL -> toggle(t.tool)
            PenAction.HIGHLIGHTER -> switchTool(if (t.tool == ToolKind.HIGHLIGHTER) t.pen else ToolKind.HIGHLIGHTER)
            PenAction.LASSO -> toggle(ToolKind.LASSO)
            PenAction.SHAPE -> toggle(ToolKind.SHAPE)
            PenAction.NEXT_COLOR -> selectColor(nextColor(palette + t.customColors, t.color or OPAQUE))
            PenAction.UNDO -> undo()
            PenAction.REDO -> redo()
            PenAction.FLOATING_BAR -> updateSettings(_settings.value.copy(floatingBar = !_settings.value.floatingBar))
            PenAction.READ_ONLY -> setReadOnly(!locked)
        }
    }

    fun open(id: Long) {
        if (id == noteId) return
        noteId = id
        _readOnly.value = prefs.getBoolean("readOnly_$id", false)
        dismissCalc()
        history = History()
        _state.value = fresh()
        // chaque carnet a son ViewModel : les outils ont pu changer dans un autre carnet
        _tool.value = savedTool()
        _settings.value = savedSettings()
        _pens.value = savedPens()
        _recents.value = savedStyles()
        _trashed.value = emptyList()
        openJob?.cancel() // un résultat tardif de l'ancienne note ne doit pas écraser la courante
        openJob = viewModelScope.launch {
            val c = repo.load(id)
            _state.update {
                if (c == null) it.copy(loading = false, missing = true) else it.copy(title = c.title, pages = c.pages, loading = false)
            }
            if (c != null) reloadTrash()
        }
    }

    /** Retour à la bibliothèque : la prochaine ouverture relit la base (titre renommé entre-temps). */
    fun close() {
        openJob?.cancel()
        dismissCalc()
        noteId = -1
        history = History()
        _state.value = fresh()
        _trashed.value = emptyList()
    }

    fun rename(title: String) {
        val t = title.trim()
        if (t.isEmpty() || noteId < 0 || locked) return
        repo.renameNote(noteId, t)
        _state.update { it.copy(title = t) }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    fun newId() = repo.newItemId()

    // --- outils ---
    /** [follow] faux : on change de stylo, on ne modifie pas le préréglage actif. */
    private fun editTool(follow: Boolean = true, f: (ToolState) -> ToolState) {
        val before = _tool.value
        val old = before.tool
        val t = f(before)
        _tool.value = t
        if (follow && _settings.value.simpleBar) savePens(_pens.value.follow(before, t))
        if (t.tool != old) edit().putString("previousTool", old.name).apply()
        dismissCalc()
        edit().putString("tool", t.tool.name).putString("pen", t.pen.name)
            .putInt("penColor", t.penColor).putFloat("penWidth", t.penWidth)
            .putInt("hlColor", t.hlColor).putFloat("hlWidth", t.hlWidth)
            .putFloat("eraserRadius", t.eraserRadius).putBoolean("partialErase", t.partialErase)
            .putString("eraseKinds", t.eraseKinds.joinToString(",") { it.name }).putBoolean("eraserAutoReturn", t.eraserAutoReturn)
            .putString("lassoKinds", t.lassoKinds.joinToString(",") { it.name }).putBoolean("straight", t.straight)
            .putFloat("shapeAlpha", t.shapeAlpha).putString("recentColors", t.recentColors.joinToString(","))
            .apply { t.shapeFill.let { if (it == null) remove("shapeFill") else putInt("shapeFill", it) } }
            .putFloat("textSize", t.textSize).putInt("textColor", t.textColor)
            .putString("textFont", t.textFont.name).putString("textAlign", t.textAlign.name)
            .putBoolean("comment", t.comment).putString("shapeKind", t.shapeKind.name)
            .putString("customColors", t.customColors.joinToString(","))
            .putString("line", t.line.name).putFloat("dashLen", t.dash.len).putFloat("dashGap", t.dash.gap).putFloat("pressureSens", t.pressureSens).putFloat("smoothing", t.smoothing).apply()
        if (t.tool != ToolKind.LASSO) select(emptySet())
    }

    fun selectTool(t: ToolKind) = editTool { it.copy(tool = t, pen = if (t.isPen) t else it.pen) }

    /** Changement d'outil depuis la barre flottante ou le stylet : avec la barre simple, on reprend le préréglage tel quel. */
    fun switchTool(t: ToolKind) = editTool(follow = false) {
        val next = it.copy(tool = t, pen = if (t.isPen) t else it.pen)
        val preset = _pens.value.current
        if (_settings.value.simpleBar && preset.tool == t) preset.applyTo(next) else next
    }

    // --- stylos préréglés ---
    private fun savePens(box: PenBox) {
        if (box == _pens.value) return
        _pens.value = box
        edit().putString("pens", encodePens(box.pens)).putInt("penActive", box.active).apply()
    }

    private fun takePen() = editTool(follow = false) { _pens.value.current.applyTo(it) }

    fun selectPen(i: Int) {
        savePens(_pens.value.select(i))
        takePen()
    }

    /** Copie de l'actif, ou [p] : le stylo en main, depuis le panneau de la double barre. */
    fun addPen(p: PenPreset = _pens.value.current) {
        savePens(_pens.value.add(p))
        takePen()
    }

    fun removePen(i: Int) {
        val inHand = _pens.value.current.matches(_tool.value)
        savePens(_pens.value.remove(i))
        if (inHand) takePen()
    }

    fun setShape(k: ShapeKind) = editTool { it.copy(shapeKind = k, tool = ToolKind.SHAPE) }

    /**
     * Surligneur : garde sa transparence. Texte : couleur du texte. Lasso avec sélection : recolore la sélection.
     * Gomme ou lasso sans sélection : retour au dernier stylo.
     */
    fun selectColor(c: Int) {
        if (_tool.value.tool == ToolKind.LASSO && _state.value.selection.isNotEmpty()) return recolorSelection(c)
        editTool {
            when (it.tool) {
                ToolKind.HIGHLIGHTER -> it.copy(hlColor = (c and RGB) or (it.hlColor and OPAQUE))
                ToolKind.TEXT -> it.copy(textColor = c or OPAQUE)
                else -> it.copy(penColor = c or OPAQUE, tool = if (it.tool.isPen || it.tool == ToolKind.SHAPE) it.tool else it.pen)
            }.withRecent(c)
        }
    }

    fun setWidth(w: Float) = editTool { if (it.tool == ToolKind.HIGHLIGHTER) it.copy(hlWidth = w) else it.copy(penWidth = w) }

    fun setLine(l: LineStyle) = editTool { it.copy(line = l) }
    fun setDash(d: Dash) = editTool { it.copy(dash = d.safe()) }

    fun setPressureSens(v: Float) = editTool { it.copy(pressureSens = v.coerceIn(0f, 1f)) }

    fun setSmoothing(v: Float) = editTool { it.copy(smoothing = v.coerceIn(0f, 1f)) }

    /** [alpha] de 0 à 1 : l'opacité du surligneur. */
    fun setHighlighterAlpha(alpha: Float) = editTool {
        it.copy(hlColor = ((alpha * 255).roundToInt().coerceIn(1, 255) shl 24) or (it.hlColor and RGB))
    }

    fun setEraser(radius: Float? = null, partial: Boolean? = null, kinds: Set<ItemKind>? = null, autoReturn: Boolean? = null) = editTool {
        it.copy(
            eraserRadius = radius?.coerceIn(4f, 40f) ?: it.eraserRadius, partialErase = partial ?: it.partialErase,
            eraseKinds = kinds?.takeIf { k -> k.isNotEmpty() } ?: it.eraseKinds, eraserAutoReturn = autoReturn ?: it.eraserAutoReturn,
        )
    }

    /** Fin d'un coup de gomme qui a effacé quelque chose. */
    fun afterErase() {
        val t = _tool.value
        if (t.eraserAutoReturn && t.tool == ToolKind.ERASER)
            switchTool(toggledTool(t.tool, t.tool, enumPref("previousTool", ToolKind.ERASER), t.pen))
    }

    fun setLassoKinds(kinds: Set<ItemKind>) {
        if (kinds.isEmpty()) return
        editTool { it.copy(lassoKinds = kinds) }
        select(emptySet())
    }

    fun setStraight(on: Boolean) = editTool { it.copy(straight = on) }

    private fun ToolState.withRecent(c: Int) =
        copy(recentColors = (listOf(c or OPAQUE) + recentColors.filter { it != (c or OPAQUE) }).take(MAX_RECENT_COLORS))

    /** Depuis les panneaux : [c] garde son opacité pour le surligneur et les formes ; un stylo reste toujours opaque. */
    fun setInkColor(c: Int) = editTool {
        when (it.tool) {
            ToolKind.HIGHLIGHTER -> it.copy(hlColor = c)
            ToolKind.SHAPE -> it.copy(penColor = c or OPAQUE, shapeAlpha = ((c ushr 24) / 255f).coerceIn(0.05f, 1f))
            else -> it.copy(penColor = c or OPAQUE)
        }.withRecent(c)
    }

    /** [c] null : pas de fond. */
    fun setShapeFill(c: Int?) = editTool { s -> s.copy(shapeFill = c).let { if (c == null) it else it.withRecent(c) } }

    fun setTextDefaults(size: Float? = null, color: Int? = null, font: FontKind? = null, align: AlignKind? = null, comment: Boolean? = null) = editTool {
        it.copy(
            textSize = size?.coerceIn(10f, 96f) ?: it.textSize, textColor = color ?: it.textColor,
            textFont = font ?: it.textFont, textAlign = align ?: it.textAlign, comment = comment ?: it.comment,
        )
    }

    /** Garde les 5 dernières couleurs personnalisées. */
    fun addCustomColor(c: Int) = editTool { it.copy(customColors = (listOf(c or OPAQUE) + it.customColors.filter { x -> x != (c or OPAQUE) }).take(5)) }

    fun updateSettings(s: Settings) {
        val enabling = s.simpleBar && !_settings.value.simpleBar
        _settings.value = s
        // le stylo actif de la barre apparaît choisi dès son activation
        if (enabling && _tool.value.tool.isInk) takePen()
        if (!s.calc) dismissCalc()
        edit().putAll(s.toPrefs()).apply()
    }

    // --- édition ---
    private var selectionPage = -1L // dernière page où l'on a trouvé la sélection : cherchée en premier

    /** Éléments de [sel] par page. Une sélection tient presque toujours sur une page : on s'arrête dès que tout est trouvé. */
    private fun pickSelection(pages: List<Page>, sel: Set<Long>): Map<Long, Items> {
        val found = HashMap<Long, Items>()
        var left = sel.size
        fun scan(p: Page) {
            val items = p.pick(sel)
            if (items.isEmpty) return
            found[p.id] = items
            left -= items.ids.size
            selectionPage = p.id
        }
        val first = pages.firstOrNull { it.id == selectionPage }
        first?.let(::scan)
        for (p in pages) {
            if (left <= 0) break
            if (p !== first) scan(p)
        }
        return found
    }

    // --- calculatrice ---
    private val _calc = MutableStateFlow<CalcHint?>(null)
    val calc: StateFlow<CalcHint?> = _calc
    private var calcJob: Job? = null

    fun dismissCalc() {
        calcJob?.cancel()
        _calc.value = null
    }

    private fun lookForCalc(pageId: Long, strokeId: Long) {
        calcJob = viewModelScope.launch {
            delay(CALC_WAIT_MS)
            val page = pages.firstOrNull { it.id == pageId } ?: return@launch
            val last = page.strokes.firstOrNull { it.id == strokeId } ?: return@launch
            val found = withContext(Dispatchers.Default) { InkCalc.find(page.strokes, last) } ?: return@launch
            val hint = CalcHint(pageId, found.right, (found.top + found.bottom) / 2, found.bottom, found.height, last.color)
            val ink = TextIndexer.get(getApplication<Application>()).ink
            if (ink.state.value != InkModel.State.READY) ink.refresh()
            if (ink.state.value != InkModel.State.READY) {
                if (!calcDownloadOffered) { calcDownloadOffered = true; _calc.value = hint }
                return@launch
            }
            // le « = » est déjà reconnu par sa forme : on ne fait lire que ce qui le précède
            val layout = found.layout
            val candidates = if (layout == null) {
                val read = ink.read(found.strokes)
                (listOf(read.best) + read.others).map { it.trimEnd().removeSuffix("=") + "=" }
            } else {
                // fraction, racine… : chaque groupe est lu à part, puis réassemblé
                val reads = InkLayout.leaves(layout).map { group -> ink.read(group).let { (listOf(it.best) + it.others).filter(String::isNotBlank) } }
                InkLayout.candidates(layout, reads)
            }
            val answer = withContext(Dispatchers.Default) { Calc.suggestAny(candidates) } ?: return@launch
            _calc.value = hint.copy(expression = answer.expression, answer = answer.result)
        }
    }

    /** Téléchargement demandé depuis la pastille, puis lecture du calcul qui l'avait fait apparaître. */
    fun downloadForCalc() {
        val hint = _calc.value ?: return
        val last = pages.firstOrNull { it.id == hint.pageId }?.strokes?.maxByOrNull { it.id } ?: return
        _calc.value = hint.copy(downloading = true)
        calcJob = viewModelScope.launch {
            val ink = TextIndexer.get(getApplication<Application>()).ink
            ink.download()
            // le modèle peut déjà être en cours de téléchargement ailleurs
            ink.state.first { it != InkModel.State.DOWNLOADING }
            _calc.value = null
            if (ink.state.value == InkModel.State.READY) lookForCalc(hint.pageId, last.id)
            else _state.update { it.copy(error = getApplication<Application>().getString(R.string.calc_download_failed)) }
        }
    }

    /** La réponse devient un texte à droite du « = », sans changer d'outil ni de sélection ; Annuler la retire. */
    fun acceptCalc() {
        val hint = _calc.value ?: return
        val answer = hint.answer ?: return
        val page = pages.firstOrNull { it.id == hint.pageId } ?: return
        val size = (hint.height * 1.2f).coerceIn(10f, 96f)
        val w = ((answer.length + 1) * size * 0.65f).coerceAtMost(PAGE_W)
        val x = hint.x + hint.height * 0.3f
        val item = TextItem(repo.newItemId(), answer, x.coerceIn(0f, PAGE_W - w), 0f, w, size, hint.color or OPAQUE, FontKind.HAND)
        val h = PageRenderer.textHeight(item)
        // pas de place à droite : sous la ligne plutôt que par-dessus le calcul
        val y = if (x + w > PAGE_W) hint.bottom + hint.height * 0.5f else hint.y - h / 2
        dismissCalc()
        pushParts(listOf(PageEdit(page.id, added = Items(texts = listOf(item.copy(y = y.coerceIn(0f, (page.style.h - h).coerceAtLeast(0f))))))))
    }

    // toute modification passe par ici (trait, gomme, annulation, pages) : la suggestion n'est plus valable
    private fun publish(pages: List<Page>) {
        dismissCalc()
        publishPages(pages)
    }

    private fun publishPages(pages: List<Page>) = _state.update { s ->
        val live = if (s.selection.isEmpty()) s.selection else pickSelection(pages, s.selection).values.flatMapTo(HashSet<Long>()) { it.ids }
        s.copy(
            pages = pages,
            selection = if (live.size == s.selection.size) s.selection else live,
            canUndo = history.canUndo,
            canRedo = history.canRedo,
        )
    }

    private fun commit(r: Applied) {
        if (r.changes.isNotEmpty()) repo.apply(noteId, r.changes)
        publish(r.pages)
    }

    private fun push(a: Action) { if (!locked) commit(history.push(a, pages)) }

    private fun pushParts(parts: List<PageEdit>) { if (parts.isNotEmpty()) push(Action.Edit(parts)) }

    /** Une part par page qui contient des éléments sélectionnés. */
    private fun selectionParts(f: (Page, Items) -> PageEdit?): List<PageEdit> {
        val found = pickSelection(pages, _state.value.selection)
        return pages.mapNotNull { p -> found[p.id]?.let { f(p, it) } }
    }

    private fun Items.withNewIds() = with(repo) { this@withNewIds.renewed() }

    fun select(ids: Set<Long>) = _state.update { if (it.selection == ids || locked && ids.isNotEmpty()) it else it.copy(selection = ids) }

    fun addStroke(pageId: Long, tool: ToolKind, color: Int, widthDp: Float, line: LineStyle, points: List<StrokePoint>) {
        if (pages.none { it.id == pageId }) return
        val s = Stroke(repo.newItemId(), tool, color, widthDp, points, line = line, dash = _tool.value.dash)
        pushParts(listOf(PageEdit(pageId, added = Items(strokes = listOf(s)))))
        if (_settings.value.calc && tool.isPen) lookForCalc(pageId, s.id)
    }

    /** Une forme est un trait ajouté en une étape annulable, puis sélectionné. */
    fun addShape(pageId: Long, tool: ToolKind, color: Int, widthDp: Float, line: LineStyle, points: List<StrokePoint>, fill: Int?) {
        val page = pages.firstOrNull { it.id == pageId } ?: return
        val s = Stroke(repo.newItemId(), tool, color, widthDp, points, line = line, shape = true, fill = fill, dash = _tool.value.dash)
        // la reconnaissance au maintien passe ici avec un stylo comme outil courant : jamais de lettres pour elle
        val t = _tool.value
        val letters = if (t.tool == ToolKind.SHAPE && t.shapeKind.isAxes) axisTexts(t.shapeKind, color, points, page.style.h) else emptyList()
        val added = Items(strokes = listOf(s), texts = letters)
        pushParts(listOf(PageEdit(pageId, added = added)))
        select(added.ids)
    }

    private fun axisTexts(kind: ShapeKind, color: Int, points: List<StrokePoint>, pageH: Float): List<TextItem> {
        val size = axisLabelSize(points)
        return axisLabels(kind, points).map {
            // largeur d'une lettre : [size] suffit largement
            val item = TextItem(repo.newItemId(), it.text, 0f, 0f, size, size, color or OPAQUE, FontKind.SERIF, AlignKind.CENTER)
            val h = textHeight(item)
            item.copy(x = (it.x - size / 2f).coerceIn(0f, PAGE_W - size), y = (it.y - h / 2f).coerceIn(0f, pageH - h))
        }
    }

    /** Remplacement d'éléments demandé par le canevas (gomme, déplacement, rotation, forme reconnue…). */
    fun edit(pageId: Long, removed: Set<Long>, added: Items) {
        val page = pages.firstOrNull { it.id == pageId } ?: return
        val gone = page.pick(removed)
        if (gone.isEmpty && added.isEmpty) return
        pushParts(listOf(PageEdit(pageId, gone, added)))
    }

    /** Le repère [id] a-t-il ses lettres x et y ? */
    fun hasAxisNames(id: Long): Boolean = pages.any { p ->
        p.strokes.firstOrNull { it.id == id }?.let { it.isPlottable() && axisLetters(p.texts, it, textHeight).isNotEmpty() } == true
    }

    /**
     * Trace (ou retire, [plot] null) les fonctions d'un repère ; les lettres x et y suivent les pointes, ou
     * apparaissent et disparaissent selon [names]. Une étape annulable.
     */
    fun setPlot(id: Long, plot: Plot?, names: Boolean) {
        val page = pages.firstOrNull { p -> p.strokes.any { it.id == id } } ?: return
        val old = page.strokes.first { it.id == id }
        if (!old.isPlottable()) return
        val there = axisLetters(page.texts, old, textHeight).map { it.first }
        if (old.plot == plot && names == there.isNotEmpty()) return
        val new = if (old.plot == plot) old else plotted(old, plot)
        val moved = movedAxisLetters(page.texts, old, new, textHeight)
        val gone = if (names) moved.map { it.first } else there
        val added = when {
            !names -> emptyList()
            there.isEmpty() -> axisTexts(ShapeKind.AXES_XY, new.color, new.points, page.style.h)
            else -> moved.map { it.second }
        }
        pushParts(listOf(PageEdit(page.id, Items(strokes = listOf(old), texts = gone), Items(strokes = listOf(new), texts = added))))
    }

    /** Surligne ou souligne des lignes de texte d'un PDF, [boxes] en unités page : des traits ordinaires, à gommer ou annuler. */
    fun markText(pageId: Long, boxes: List<Box>, color: Int, underline: Boolean) {
        val page = pages.firstOrNull { it.id == pageId } ?: return
        val upright = page.style.turn % 2 == 0
        val strokes = boxes.map { b ->
            val thick = if (upright) b.b - b.t else b.r - b.l
            // le bout carré du surligneur déborde d'une demi-épaisseur
            val inset = if (underline) 0f else min(thick, if (upright) b.r - b.l else b.b - b.t) / 2f - 0.5f
            val (x0, y0, x1, y1) = when {
                upright && underline -> (if (page.style.turn == 2) b.t else b.b).let { listOf(b.l, it, b.r, it) }
                upright -> listOf(b.l + inset, b.cy, b.r - inset, b.cy)
                underline -> (if (page.style.turn == 1) b.l else b.r).let { listOf(it, b.t, it, b.b) }
                else -> listOf(b.cx, b.t + inset, b.cx, b.b - inset)
            }
            Stroke(
                repo.newItemId(), if (underline) ToolKind.BALLPOINT else ToolKind.HIGHLIGHTER, color, if (underline) 1.8f else thick,
                listOf(StrokePoint(x0, y0, 0.6f, 0f), StrokePoint(x1, y1, 0.6f, 0f)),
            )
        }
        if (strokes.isNotEmpty()) pushParts(listOf(PageEdit(pageId, added = Items(strokes = strokes))))
    }

    /** Sélectionne avec leur cadre, que la gomme et le texte cachent. */
    fun pick(ids: Set<Long>) {
        if (_tool.value.tool == ToolKind.ERASER || _tool.value.tool == ToolKind.TEXT) selectTool(ToolKind.LASSO)
        select(ids)
    }

    fun deleteSelection() = pushParts(selectionParts { p, it -> PageEdit(p.id, removed = it) })

    fun duplicateSelection() {
        val copies = ArrayList<Long>()
        pushParts(selectionParts { p, it ->
            val n = it.transformed(Xf(0f, 0f, dx = 24f, dy = 24f), textHeight).withNewIds()
            copies += n.ids
            PageEdit(p.id, added = n)
        })
        select(copies.toSet())
    }

    fun copySelection() {
        val sel = _state.value.selection
        val found = pickSelection(pages, sel)
        val picked = pages.mapNotNull { found[it.id] }
        val all = Items(
            picked.flatMap { it.strokes }.sortedWith(compareBy({ it.z }, { it.id })),
            picked.flatMap { it.images }, picked.flatMap { it.texts },
        )
        if (all.isEmpty) return
        Clip.items.value = all
        _state.update { it.copy(canPaste = true) }
    }

    /** Colle au centre de [area] (partie visible de la page), réduit si plus grand que la page. */
    fun paste(pageIndex: Int, area: RectF) {
        if (locked) return
        val page = pages.getOrNull(pageIndex) ?: return
        val c = Clip.items.value ?: return
        // les photos sont partagées par nom de fichier : une photo disparue est ignorée
        val items = c.copy(images = c.images.filter { File(imagesDir, it.file).exists() })
        val box = boxOf(items, textHeight) ?: return
        // 0,98 : sans marge, un arrondi rendrait les bornes de coerceIn incohérentes
        val s = min(1f, 0.98f * min(PAGE_W / box.w, page.style.h / box.h))
        val hw = box.w * s / 2
        val hh = box.h * s / 2
        val cx = area.centerX().coerceIn(hw, PAGE_W - hw)
        val cy = area.centerY().coerceIn(hh, page.style.h - hh)
        val n = items.transformed(Xf(box.cx, box.cy, scale = s, dx = cx - box.cx, dy = cy - box.cy), textHeight).withNewIds()
        pushParts(listOf(PageEdit(page.id, added = n)))
        selectTool(ToolKind.LASSO)
        select(n.ids)
    }

    /**
     * Couleur des traits et textes sélectionnés. Chaque trait garde son opacité (surligneur, forme translucide),
     * sauf si [c] apporte la sienne ([ownAlpha]).
     */
    fun recolorSelection(c: Int, ownAlpha: Boolean = false) = restyle(c, ownAlpha, changeFill = false, fill = null)

    /** Fond des formes sélectionnées ; null : pas de fond. */
    fun setSelectionFill(fill: Int?) = restyle(null, ownAlpha = false, changeFill = true, fill = fill)

    /** Épaisseur des traits sélectionnés, en une étape annulable. Textes et photos : sans effet. */
    fun setSelectionWidth(widthDp: Float) {
        if (locked) return
        val sel = _state.value.selection
        // sélection mélangée : seuls les traits du genre du premier (surligneur ou non) changent, les plages diffèrent
        val first = pages.asSequence().flatMap { it.strokes }.firstOrNull { it.id in sel } ?: return
        val highlighter = first.tool == ToolKind.HIGHLIGHTER
        pushParts(selectionParts { p, it ->
            val old = it.strokes.filter { s -> (s.tool == ToolKind.HIGHLIGHTER) == highlighter && s.widthDp != widthDp }
            if (old.isEmpty()) null else PageEdit(p.id, Items(strokes = old), Items(strokes = old.map { s -> s.copy(widthDp = widthDp) }))
        })
    }

    private fun restyle(c: Int?, ownAlpha: Boolean, changeFill: Boolean, fill: Int?) {
        if (locked) return
        pushParts(selectionParts { p, it ->
            val old = Items(strokes = it.strokes, texts = it.texts)
            val new = Items(
                strokes = it.strokes.map { s ->
                    val color = if (c == null) s.color else if (ownAlpha) c else (c and RGB) or (s.color and OPAQUE)
                    s.copy(color = color, fill = if (changeFill && s.shape) fill else s.fill)
                },
                texts = if (c == null) it.texts else it.texts.map { t -> t.copy(color = c or OPAQUE) },
            )
            if (new == old) null else PageEdit(p.id, old, new)
        })
        // sans passer par editTool, qui viderait la sélection quand l'outil n'est pas le lasso
        (c ?: fill)?.let { used ->
            val t = _tool.value.withRecent(used)
            _tool.value = t
            edit().putString("recentColors", t.recentColors.joinToString(",")).apply()
        }
    }

    /** Nouveau bloc posé au point touché : largeur jusqu'à la marge droite, entre 160 et 500, décalé à gauche si besoin. */
    fun addText(pageId: Long, x: Float, y: Float, t: TextSpec) {
        if (t.text.isBlank() || pages.none { it.id == pageId }) return
        val w = (PAGE_W - TEXT_MARGIN - x).coerceIn(160f, 500f)
        val item = TextItem(
            repo.newItemId(), t.text, x.coerceAtMost(PAGE_W - TEXT_MARGIN - w).coerceAtLeast(0f), y, w,
            t.size.coerceIn(10f, 96f), t.color, t.font, t.align,
        )
        pushParts(listOf(PageEdit(pageId, added = Items(texts = listOf(item)))))
        setTextDefaults(t.size, t.color, t.font, t.align)
    }

    /** Un texte vide supprime le bloc. */
    fun updateText(id: Long, t: TextSpec) {
        val page = pages.firstOrNull { p -> p.texts.any { it.id == id } } ?: return
        val old = page.texts.first { it.id == id }
        val new = old.copy(text = t.text, size = t.size.coerceIn(10f, 96f), color = t.color, font = t.font, align = t.align)
        if (t.text.isBlank()) pushParts(listOf(PageEdit(page.id, removed = Items(texts = listOf(old)))))
        else if (new != old) pushParts(listOf(PageEdit(page.id, Items(texts = listOf(old)), Items(texts = listOf(new)))))
        if (t.text.isNotBlank() && !old.comment) setTextDefaults(t.size, t.color, t.font, t.align)
    }

    /** Marque un commentaire comme réglé ou le rouvre, avec le texte saisi, en une seule étape. */
    fun setClosed(id: Long, closed: Boolean, text: String) {
        val page = pages.firstOrNull { p -> p.texts.any { it.id == id } } ?: return
        val old = page.texts.first { it.id == id }
        if (text.isBlank()) return
        pushParts(listOf(PageEdit(page.id, Items(texts = listOf(old)), Items(texts = listOf(old.copy(text = text, closed = closed))))))
    }

    /** Formule au centre de [area] (partie visible de la page), sélectionnée avec le lasso. */
    fun addLatex(pageIndex: Int, area: RectF, code: String, size: Float, color: Int) {
        val page = pages.getOrNull(pageIndex) ?: return
        if (code.isBlank() || locked) return
        val item = latexItem(repo.newItemId(), page, area.centerX(), area.centerY(), code, size, color)
        val box = boxOf(item, textHeight)
        val taken = (page.strokes.map { boxOf(it) } + page.images.map { boxOf(it) } + page.texts.map { boxOf(it, textHeight) })
            .filter { it.l < box.r && it.r > box.l }.map { it.t to it.b }
        putLatex(page, item.copy(y = item.y + freeLatexY(box.cy, box.h, taken, area.top, area.bottom) - box.cy), Items())
    }

    /** Formule lue dans les traits [ids] : elle les remplace (une seule étape annulable) ou se pose juste dessous. */
    fun convertLatex(ids: Set<Long>, code: String, size: Float, color: Int, replace: Boolean) {
        val page = pages.firstOrNull { p -> p.strokes.any { it.id in ids } } ?: return
        if (code.isBlank() || locked) return
        val ink = Items(strokes = page.strokes.filter { it.id in ids })
        val box = boxOf(ink, textHeight) ?: return
        val cy = if (replace) box.cy else box.b + 12f + LatexPainter.measure(code, size, color).second / 2f
        putLatex(page, latexItem(repo.newItemId(), page, box.cx, cy, code, size, color), if (replace) ink else Items())
    }

    private fun putLatex(page: Page, item: TextItem, removed: Items) {
        pushParts(listOf(PageEdit(page.id, removed, Items(texts = listOf(item)))))
        selectTool(ToolKind.LASSO)
        select(setOf(item.id))
    }

    /** Un code vide supprime la formule ; sinon elle garde son centre, sa couleur et sa rotation. */
    fun updateLatex(id: Long, code: String, size: Float) {
        val page = pages.firstOrNull { p -> p.texts.any { it.id == id } } ?: return
        val old = page.texts.first { it.id == id }
        if (code.isBlank()) return pushParts(listOf(PageEdit(page.id, removed = Items(texts = listOf(old)))))
        if (code == old.text && size == old.size) return
        val h = textHeight(old)
        val new = latexItem(id, page, old.x + old.w / 2f, old.y + h / 2f, code, size, old.color).copy(rotation = old.rotation)
        pushParts(listOf(PageEdit(page.id, Items(texts = listOf(old)), Items(texts = listOf(new)))))
    }

    /** Commentaire replié, posé au point touché mais entièrement dans la page. */
    fun addComment(pageId: Long, x: Float, y: Float, text: String) {
        val page = pages.firstOrNull { it.id == pageId } ?: return
        if (text.isBlank()) return
        val t = _tool.value
        val item = TextItem(
            repo.newItemId(), text, (x - COMMENT_SIZE / 2).coerceIn(0f, PAGE_W - COMMENT_SIZE), (y - COMMENT_SIZE / 2).coerceIn(0f, page.style.h - COMMENT_SIZE),
            COMMENT_SIZE, t.textSize, t.textColor, comment = true,
        )
        pushParts(listOf(PageEdit(pageId, added = Items(texts = listOf(item)))))
    }

    /** « Changer de modèle » pour la page [index]. */
    fun setStyle(index: Int, style: PageStyle) {
        val p = pages.getOrNull(index) ?: return
        val new = style.replacing(p.style)
        if (locked || p.style == new) return
        push(Action.Style(p.id, p.style, new))
        used(new)
    }

    /** Pages qui recevraient un style en « Appliquer à toutes » : jamais une page de PDF. */
    private fun targets(index: Int) = if (pages.getOrNull(index)?.style?.isPdf == true) emptyList() else pages.filter { !it.style.isPdf }

    /** [style] sur toutes les pages qui ne sont pas des PDF, en une seule étape annulable. */
    fun applyStyleToAll(index: Int, style: PageStyle) {
        val all = targets(index).map { Action.Style(it.id, it.style, style.replacing(it.style)) }.filter { it.old != it.new }
        if (locked || all.isEmpty()) return
        push(Group(all))
        used(style)
    }

    /** Vrai si la page [index] (ou, avec [all], une page visée) a du contenu sous le bord d'un style plus bas. */
    fun hidesContent(index: Int, style: PageStyle, all: Boolean): Boolean {
        val list = if (all) targets(index) else listOfNotNull(pages.getOrNull(index))
        return list.any { p ->
            style.h < p.style.h && (boxOf(Items(p.strokes, p.images, p.texts), textHeight)?.b ?: 0f) > style.h
        }
    }

    fun saveTemplate(name: String, style: PageStyle) = repo.templates.save(PageTemplate(name, style.unturned()))
    fun deleteTemplate(name: String) = repo.templates.delete(name)

    /** Photo de fond choisie dans la boîte de modèle : copiée dans l'appli, rien n'est appliqué ici. */
    fun importBackground(uri: Uri, onDone: (String) -> Unit) {
        if (locked) return
        viewModelScope.launch {
            try {
                onDone(repo.importImage(uri).first)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = getApplication<Application>().getString(R.string.editor_image_error)) }
            }
        }
    }

    /** @return true si une action a été annulée. */
    fun undo(): Boolean = !locked && history.undo(pages)?.let { commit(it); true } == true

    fun redo(): Boolean = !locked && history.redo(pages)?.let { commit(it); true } == true

    /** Photo centrée dans [area], la partie de la page visible à l'écran. */
    fun insertImage(uri: Uri, pageIndex: Int, area: RectF) {
        if (locked) return
        val pageId = pages.getOrNull(pageIndex)?.id ?: return
        val note = noteId
        viewModelScope.launch {
            try {
                val (file, w, h) = repo.importImage(uri)
                if (note != noteId || pages.none { it.id == pageId }) return@launch
                val s = min(area.width() * 0.6f / w, area.height() * 0.8f / h)
                val iw = w * s
                val ih = h * s
                val img = ImageItem(repo.newItemId(), file, area.centerX() - iw / 2, area.centerY() - ih / 2, iw, ih)
                pushParts(listOf(PageEdit(pageId, added = Items(images = listOf(img)))))
                selectTool(ToolKind.LASSO)
                select(setOf(img.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(error = getApplication<Application>().getString(R.string.editor_image_error)) }
            }
        }
    }

    // --- pages (non annulables) ---
    private fun onPage(index: Int, block: suspend (Page) -> Unit) {
        if (locked) return
        val id = pages.getOrNull(index)?.id ?: return
        val note = noteId
        viewModelScope.launch {
            structure.withLock {
                val p = pages.firstOrNull { it.id == id }
                if (p != null && note == noteId) block(p)
            }
        }
    }

    /** Nouvelle page vierge Avant ou Après la page [index], ou en dernier. */
    fun addPage(at: InsertAt, index: Int, style: PageStyle, onDone: (Int) -> Unit) {
        if (locked) return
        val blank = style.blankStyle()
        used(blank)
        addPages(index, onDone, listOf(suspend { listOf(Page(0, blank)) }), at)
    }

    /** Page neuve du style de la page [index], l'image posée en grand au centre. */
    fun addImagePage(uri: Uri, at: InsertAt, index: Int, onDone: (Int) -> Unit) {
        val style = pages.getOrNull(index)?.style?.blankStyle() ?: return
        addPages(index, onDone, listOf(suspend {
            val (file, w, h) = repo.importImage(uri)
            val s = min(PAGE_W * 0.9f / w, style.h * 0.9f / h)
            val image = ImageItem(0, file, (PAGE_W - w * s) / 2f, (style.h - h * s) / 2f, w * s, h * s)
            listOf(Page(0, style, images = listOf(image)))
        }), at, R.string.editor_image_error)
    }

    /** Copie des pages (dans l'ordre du carnet), sans signet ni entrée de plan ; permise en lecture seule. */
    fun copyPages(ids: List<Long>) {
        val copied = pages.filter { it.id in ids }.map { it.copy(bookmark = false, outline = null) }
        if (copied.isEmpty()) return
        Clip.pages = copied
        _state.update { it.copy(canPastePages = true) }
    }

    fun pastePages(at: InsertAt, index: Int, onDone: (Int) -> Unit) {
        // les photos sont partagées par nom de fichier : une photo disparue est ignorée
        val copied = Clip.pages.map { p -> p.copy(images = p.images.filter { File(imagesDir, it.file).exists() }) }
        if (copied.isNotEmpty()) addPages(index, onDone, listOf(suspend { copied }), at)
    }

    /** Copie de la page [index] juste après elle : mêmes éléments (nouveaux ids, même ordre de superposition). */
    fun duplicatePage(index: Int) = onPage(index) { p ->
        val ids = pages.map { it.id }
        val at = ids.indexOf(p.id) + 1
        val stored = repo.insertPages(noteId, at, listOf(p.copy(bookmark = false, outline = null)), ids)
        publish(pages.toMutableList().apply { addAll(at.coerceAtMost(size), stored) })
    }

    /** Pages des PDF choisis, dans l'ordre, après la page [index]. [onDone] reçoit l'index de la première page ajoutée. */
    fun importPdfs(uris: List<Uri>, index: Int, onDone: (Int) -> Unit, at: InsertAt = InsertAt.AFTER) =
        addPages(index, onDone, uris.map { u -> suspend { repo.importPdf(u) } }, at)

    /** Pages d'un autre carnet, copiées après la page [index]. */
    fun importNote(otherId: Long, index: Int, onDone: (Int) -> Unit) =
        addPages(index, onDone, listOf(suspend { repo.load(otherId)?.pages ?: throw java.io.IOException("Carnet introuvable") }))

    /** Insère les pages faites par l'assistant après la page [index]. */
    fun insertMade(made: List<Page>, index: Int, onDone: (Int) -> Unit) = addPages(index, onDone, listOf(suspend { made }))

    /** Remplace le texte du bloc [id], sans toucher à son style ; Annuler le rétablit. */
    fun replaceText(id: Long, text: String) {
        val old = pages.firstNotNullOfOrNull { p -> p.texts.firstOrNull { it.id == id } } ?: return
        if (text.isNotBlank()) updateText(id, TextSpec(text, old.size, old.color, old.font, old.align))
    }

    /** Copie du bloc [id] portant [text], posée dessous et sélectionnée pour être déplacée au besoin. */
    fun insertBelow(id: Long, text: String) {
        val page = pages.firstOrNull { p -> p.texts.any { it.id == id } } ?: return
        if (text.isBlank()) return
        val old = page.texts.first { it.id == id }
        val new = old.copy(id = repo.newItemId(), text = text)
        val y = (old.y + PageRenderer.textHeight(old) + 8f).coerceAtMost(page.style.h - PageRenderer.textHeight(new)).coerceAtLeast(0f)
        pushParts(listOf(PageEdit(page.id, added = Items(texts = listOf(new.copy(y = y))))))
        select(setOf(new.id))
    }

    // Chaque source est indépendante : une erreur n'arrête pas les suivantes, les messages sont rassemblés.
    private fun addPages(
        index: Int, onDone: (Int) -> Unit, sources: List<suspend () -> List<Page>>,
        at: InsertAt = InsertAt.AFTER, unreadable: Int = R.string.editor_import_unreadable,
    ) {
        if (locked) return
        var anchor = pages.getOrNull(index)?.id ?: return
        val note = noteId
        var where = at
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val errors = linkedSetOf<Int>()
            var first = -1
            try {
                for (src in sources) try {
                    val add = src()
                    structure.withLock {
                        val ids = pages.map { it.id }
                        if (note != noteId || anchor !in ids) return@withLock
                        val pos = insertionIndex(where, ids.indexOf(anchor), ids.size)
                        val stored = repo.insertPages(note, pos, add, ids)
                        publish(pages.toMutableList().apply { addAll(pos, stored) })
                        if (first < 0) first = pos
                        // les sources suivantes se placent à la suite
                        anchor = stored.last().id
                        where = InsertAt.AFTER
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += when {
                        e is SecurityException -> R.string.editor_pdf_protected
                        e is SQLiteFullException || e.message?.contains("ENOSPC") == true || e.message?.contains("No space", true) == true -> R.string.editor_no_space
                        else -> unreadable
                    }
                }
            } finally {
                val app = getApplication<Application>()
                _state.update { s ->
                    if (note != noteId) s else s.copy(busy = false, error = errors.takeIf { it.isNotEmpty() }?.joinToString("\n") { app.getString(it) } ?: s.error)
                }
            }
            if (first >= 0 && note == noteId) onDone(first)
        }
    }

    fun movePage(index: Int, delta: Int) = onPage(index) { p ->
        val l = pages.toMutableList()
        val i = l.indexOfFirst { it.id == p.id }
        if (i + delta in l.indices) {
            Collections.swap(l, i, i + delta)
            repo.reorderPages(noteId, l.map { it.id })
            publish(l)
        }
    }

    /** Comme [onPage] sans page désignée : [block] reçoit le carnet, sous le même verrou. */
    private fun onPages(block: suspend (Long) -> Unit) {
        if (locked) return
        val note = noteId
        viewModelScope.launch {
            structure.withLock { if (note == noteId) block(note) }
        }
    }

    private fun tell(id: Int, vararg args: Any) =
        _state.update { it.copy(error = getApplication<Application>().getString(id, *args)) }

    fun setBookmark(pageId: Long, on: Boolean) = onPages { note ->
        repo.setBookmark(note, pageId, on)
        publish(pages.map { if (it.id == pageId) it.copy(bookmark = on) else it })
    }

    /** [title] null : la page sort du plan. */
    fun setOutline(pageId: Long, title: String?) = onPages { note ->
        repo.setOutline(note, pageId, title)
        publish(pages.map { if (it.id == pageId) it.copy(outline = title) else it })
    }

    /** Contenu et papier tournés ensemble, en une seule étape annulable. */
    fun rotatePages(ids: List<Long>, quarters: Int) = onPages {
        val actions = pages.filter { it.id in ids }.flatMap { p ->
            val t = p.turned(quarters, textHeight)
            // même instance : la page sortirait des formats permis
            if (t === p) emptyList() else listOf(
                Action.Style(p.id, p.style, t.style),
                Action.Edit(listOf(PageEdit(p.id, Items(p.strokes, p.images, p.texts), Items(t.strokes, t.images, t.texts)))),
            )
        }
        if (actions.isNotEmpty()) push(Group(actions)) else tell(R.string.editor_rotate_failed)
    }

    fun clearPage(index: Int) = deleteKinds(index, ItemKind.entries.toSet())

    fun deleteKinds(index: Int, kinds: Set<ItemKind>) {
        val page = pages.getOrNull(index) ?: return
        val items = page.itemsOf(kinds)
        if (!items.isEmpty) pushParts(listOf(PageEdit(page.id, removed = items)))
    }

    /** Jamais toutes les pages. */
    fun trashPages(ids: List<Long>) = onPages { note ->
        val order = pages.map { it.id }
        val gone = order.filter { it in ids }
        if (gone.isEmpty()) return@onPages
        if (gone.size == order.size || !repo.trashPages(note, gone)) {
            tell(R.string.editor_trash_refused)
            return@onPages
        }
        gone.forEach { history.purgePage(it) }
        publish(pages.filter { it.id !in gone })
        _state.update { it.copy(trashUndo = TrashUndo(gone, order)) }
        reloadTrash()
    }

    fun clearTrashUndo() = _state.update { it.copy(trashUndo = null) }

    /** « Annuler » : les pages reprennent leur place. */
    fun undoTrash(undo: TrashUndo) = onPages { note ->
        val back = undo.ids.mapNotNull { repo.untrashPage(note, it) }
        val all = (pages + back).associateBy { it.id }
        val list = undo.order.mapNotNull { all[it] } + pages.filter { it.id !in undo.order }
        repo.reorderPages(note, list.map { it.id })
        publish(list)
        reloadTrash()
    }

    /** La page revient à la fin du carnet. */
    fun restorePage(pageId: Long) = onPages { note ->
        repo.untrashPage(note, pageId)?.let { publish(pages + it) }
        reloadTrash()
    }

    fun deleteTrashedPage(pageId: Long) = onPages { note ->
        repo.deleteTrashedPage(note, pageId)
        reloadTrash()
    }

    /** Déplace les pages à la fin du carnet [to] ; le message dit où elles sont allées. Jamais toutes les pages. */
    fun movePagesTo(ids: List<Long>, to: Long, toTitle: String) = onPages { note ->
        val moved = pages.map { it.id }.filter { it in ids }
        // le dépôt écrit les modifications en attente avant ce déplacement : même fil, même ordre
        if (moved.isEmpty() || !repo.movePages(moved, note, to)) {
            tell(R.string.editor_move_failed)
            return@onPages
        }
        moved.forEach { history.purgePage(it) }
        publish(pages.filter { it.id !in moved })
        tell(R.string.editor_page_moved, toTitle)
    }
}
