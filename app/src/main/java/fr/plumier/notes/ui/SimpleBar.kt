@file:OptIn(ExperimentalFoundationApi::class)

package fr.plumier.notes.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.plumier.notes.R
import fr.plumier.notes.editor.BarButton
import fr.plumier.notes.editor.Settings
import fr.plumier.notes.editor.EditorViewModel
import fr.plumier.notes.editor.MAX_PENS
import fr.plumier.notes.editor.PenBox
import fr.plumier.notes.editor.PenPreset
import fr.plumier.notes.editor.ToolState
import fr.plumier.notes.geometry.Instrument
import fr.plumier.notes.model.ToolKind
import kotlin.math.roundToInt

internal val SimpleBarColor = Color(0xFF1C1C1C)
internal val OnSimpleBar = Color(0xFFE8E8E8)
private val Accent get() = colorsFor(dark = true).primary // la barre est sombre dans les deux thèmes

internal val ViewAction.button get() = BarButton.valueOf(name)

private val BarButton.kind
    get() = when (this) {
        BarButton.ERASER -> ToolKind.ERASER
        BarButton.LASSO -> ToolKind.LASSO
        BarButton.SHAPE -> ToolKind.SHAPE
        BarButton.TEXT -> ToolKind.TEXT
        else -> null
    }

/** Outils du centre à montrer, dans l'ordre choisi ; un outil retiré revient tant qu'il sert, pour garder ses réglages. */
internal fun Settings.barTools(tool: ToolKind, instrument: Instrument?) = toolOrder.filter {
    it !in hiddenButtons || if (it == BarButton.INSTRUMENT) instrument != null else it.kind == tool
}

/**
 * Barre unique : navigation à gauche, écriture au centre, affichage à droite. [mode] TOOLS : pastille flottante avec
 * l'écriture seule. Les commandes qui n'ont pas la place passent dans le menu.
 */
@Composable
internal fun SimpleBar(
    settings: Settings, mode: UiMode, onView: (ViewAction) -> Unit, displayPanel: (@Composable () -> Unit)?,
    instrument: Instrument?, onInstrument: (Instrument?) -> Unit,
    tabs: List<NoteTab>, activeId: Long, title: String, tool: ToolState, pens: PenBox,
    readOnly: Boolean, canUndo: Boolean, canRedo: Boolean, floating: Boolean,
    // [openPanel] : outil (PEN pour le stylo actif) sous lequel s'ouvre [panel]
    openPanel: ToolKind?, panel: @Composable () -> Unit,
    onHome: () -> Unit, onAddPage: () -> Unit,
    onTool: (ToolKind) -> Unit, onToolLong: (ToolKind) -> Unit, onPen: (Int) -> Unit, onPenLong: (Int) -> Unit,
    onAddPen: () -> Unit, onPhoto: () -> Unit,
    onUndo: () -> Unit, onRedo: () -> Unit, onAssistant: () -> Unit, onReadOnly: (Boolean) -> Unit,
    onFloating: () -> Unit, onSimple: () -> Unit, onSettings: () -> Unit, onLatex: () -> Unit,
    onExport: () -> Unit, onImportPdf: () -> Unit, onAddNote: () -> Unit, onCustomize: () -> Unit,
    onSelectTab: (Long) -> Unit, onCloseTab: (Long) -> Unit, onRename: () -> Unit,
    pageItems: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val width = uiWidthDp()
    val compact = width < 520
    val hidden = settings.hiddenButtons
    val themed = settings.barThemed
    val barColor = if (themed) ToolbarColor else SimpleBarColor
    val tools = settings.barTools(tool.tool, instrument)
    val off = IconButtonDefaults.iconButtonColors(contentColor = OnSimpleBar, disabledContentColor = OnSimpleBar.copy(alpha = 0.35f))
    val writing: @Composable () -> Unit = {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            // le crayon allumé : on écrit ; éteint : on lit
            IconToggleButton(!readOnly, { onReadOnly(!it) }) {
                Icon(
                    Icons.Filled.Edit, stringResource(R.string.view_write),
                    if (themed && !readOnly) Modifier.background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(12.dp)).padding(8.dp) else Modifier,
                    tint = if (readOnly) OnSimpleBar else if (themed) TabStripColor else Accent,
                )
            }
            if (!readOnly) {
                BarDivider()
                pens.pens.forEachIndexed { i, p ->
                    Box {
                        PenSlot(
                            i, p, active = i == pens.active && p.matches(tool), onClick = { onPen(i) }, onLongClick = { onPenLong(i) },
                            accent = if (themed) Color.White else Accent,
                        )
                        if (openPanel == ToolKind.PEN && i == pens.active) panel()
                    }
                }
                IconButton(onClick = onAddPen, enabled = pens.pens.size < MAX_PENS) { Icon(Icons.Filled.Add, stringResource(R.string.simplebar_add_pen)) }
                BarDivider()
                val slot: @Composable (ToolKind, Painter, Int) -> Unit = { kind, icon, label ->
                    Box {
                        SimpleTool(icon, label, tool.tool == kind, themed, onClick = { onTool(kind) }, onLongClick = { onToolLong(kind) })
                        if (openPanel == kind) panel()
                    }
                }
                tools.forEach { b ->
                    key<Unit>(b) {
                        when (b) {
                            BarButton.ERASER -> slot(ToolKind.ERASER, painterResource(R.drawable.ic_eraser), R.string.tool_eraser)
                            BarButton.LASSO -> slot(ToolKind.LASSO, rememberVectorPainter(Icons.Filled.Gesture), R.string.tool_lasso)
                            BarButton.SHAPE -> slot(ToolKind.SHAPE, rememberVectorPainter(Icons.Filled.Category), R.string.tool_shape)
                            BarButton.PHOTO -> if (!compact) IconButton(onClick = onPhoto) { Icon(Icons.Filled.AddPhotoAlternate, stringResource(R.string.editor_insert_photo)) }
                            BarButton.TEXT -> slot(ToolKind.TEXT, rememberVectorPainter(Icons.Filled.TextFields), R.string.tool_text)
                            BarButton.INSTRUMENT -> InstrumentButton(instrument, onInstrument)
                            else -> {}
                        }
                    }
                }
            }
        }
    }
    if (mode == UiMode.TOOLS) {
        Surface(shape = RoundedCornerShape(26.dp), color = barColor, contentColor = OnSimpleBar, shadowElevation = 6.dp) {
            Row(Modifier.height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                ViewButton(ViewAction.UI, onView)
                Box(Modifier.weight(1f, fill = false)) { writing() }
                if (!readOnly) IconButton(onClick = onUndo, enabled = canUndo, colors = off) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
            }
        }
        return
    }
    // retour, ⋮, chevron (et annuler sauf écran minuscule) sont fixes ; le reste n'entre que si le centre garde sa place
    val showUndo = !readOnly && width >= 360
    var room = width - 8 - (if (compact) 120 else 240) - 48 * (if (showUndo) 4 else 3)
    fun fits(wanted: Boolean = true): Boolean = (wanted && room >= 48).also { if (it) room -= 48 }
    val shown = HashSet<ViewAction>()
    fun place(vararg actions: ViewAction) = actions.forEach { if (fits(it.button !in hidden)) shown += it }
    place(ViewAction.SIDE)
    val showRedo = fits(showUndo && !compact && BarButton.REDO !in hidden)
    place(ViewAction.SEARCH, ViewAction.PAGES, ViewAction.POPUP, ViewAction.UI, ViewAction.DISPLAY)
    val showAssistant = fits(BarButton.ASSISTANT !in hidden)
    val showAddPage = fits(!readOnly && width >= 1100 && BarButton.ADD_PAGE !in hidden)
    var menu by remember { mutableStateOf(false) }

    @Composable
    fun view(a: ViewAction) { if (a in shown) ViewButton(a, onView) }

    Surface(color = barColor, contentColor = OnSimpleBar) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onHome) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.editor_home)) }
            view(ViewAction.PAGES)
            view(ViewAction.POPUP)
            view(ViewAction.UI)
            if (showAddPage) IconButton(onClick = onAddPage) { Icon(Icons.AutoMirrored.Filled.NoteAdd, stringResource(R.string.editor_add_page)) }
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { writing() }
            if (showUndo) IconButton(onClick = onUndo, enabled = canUndo, colors = off) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
            if (showRedo) IconButton(onClick = onRedo, enabled = canRedo, colors = off) { Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo)) }
            if (showAssistant) IconButton(onClick = onAssistant) { Icon(Icons.Filled.AutoAwesome, stringResource(R.string.ai_title)) }
            view(ViewAction.SEARCH)
            if (ViewAction.DISPLAY in shown) Box {
                ViewButton(ViewAction.DISPLAY, onView)
                displayPanel?.invoke()
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreHoriz, stringResource(R.string.editor_more)) }
                if (ViewAction.DISPLAY !in shown) displayPanel?.invoke()
                EditorMenu(
                    menu, { menu = false }, readOnly, floating, onFloating, simple = true, onSimple = onSimple,
                    views = ViewAction.entries - shown, onView = onView,
                    onLatex = onLatex, onImportPdf = onImportPdf, onAddNote = onAddNote, onSettings = onSettings,
                    onAssistant = onAssistant.takeUnless { showAssistant },
                    onReadOnly = null, // le crayon de la barre
                    onPhoto = onPhoto.takeIf { (compact || BarButton.PHOTO !in tools) && !readOnly },
                    tools = if (readOnly) emptyList() else settings.toolOrder - tools.toSet(),
                    onTool = onTool, onInstrument = onInstrument, onCustomize = onCustomize,
                    onAddPage = onAddPage.takeUnless { showAddPage || readOnly },
                    onExport = onExport,
                    onUndo = onUndo.takeUnless { showUndo || readOnly }, canUndo = canUndo,
                    onRedo = onRedo.takeUnless { showRedo || readOnly }, canRedo = canRedo,
                    pageItems = pageItems,
                )
            }
            view(ViewAction.SIDE)
            TabsButton(tabs, activeId, title, readOnly, onSelectTab, onCloseTab, onRename)
        }
    }
}

@Composable
private fun BarDivider() = VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp), color = OnSimpleBar.copy(alpha = 0.3f))

/** Menu ⋮ commun aux deux barres ; une action nulle n'y figure pas (elle a son bouton dans la barre). */
@Composable
internal fun EditorMenu(
    expanded: Boolean, onDismiss: () -> Unit, readOnly: Boolean,
    floating: Boolean, onFloating: () -> Unit, simple: Boolean, onSimple: () -> Unit,
    views: List<ViewAction>, onView: (ViewAction) -> Unit,
    onLatex: () -> Unit, onImportPdf: () -> Unit, onAddNote: () -> Unit, onSettings: () -> Unit,
    onAssistant: (() -> Unit)?, onReadOnly: (() -> Unit)?, onPhoto: (() -> Unit)?, onAddPage: (() -> Unit)?, onExport: (() -> Unit)?,
    onUndo: (() -> Unit)? = null, canUndo: Boolean = false, onRedo: (() -> Unit)? = null, canRedo: Boolean = false,
    // outils retirés de la barre : le menu les choisit à leur place
    tools: List<BarButton>, onTool: (ToolKind) -> Unit, onInstrument: (Instrument?) -> Unit, onCustomize: () -> Unit,
    pageItems: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    // le menu défile de lui-même s'il ne tient pas
    DropdownMenu(expanded, onDismiss, Modifier.width(320.dp)) {
        pageItems(onDismiss)
        Spacer(Modifier.height(12.dp))
        @Composable
        fun item(text: Int, icon: ImageVector, action: (() -> Unit)?, enabled: Boolean = true) {
            if (action != null) DropdownMenuItem(
                text = { Text(stringResource(text)) }, leadingIcon = { Icon(icon, null) }, enabled = enabled,
                onClick = { onDismiss(); action() },
            )
        }

        @Composable
        fun check(text: Int, checked: Boolean, action: () -> Unit) = DropdownMenuItem(
            text = { Text(stringResource(text)) }, leadingIcon = { Checkbox(checked, null) },
            onClick = { onDismiss(); action() },
        )
        item(R.string.undo, Icons.AutoMirrored.Filled.Undo, onUndo, canUndo)
        item(R.string.redo, Icons.AutoMirrored.Filled.Redo, onRedo, canRedo)
        tools.forEach { b ->
            when (b) {
                BarButton.ERASER -> item(b.label, ImageVector.vectorResource(R.drawable.ic_eraser), { onTool(ToolKind.ERASER) })
                BarButton.LASSO -> item(b.label, Icons.Filled.Gesture, { onTool(ToolKind.LASSO) })
                BarButton.SHAPE -> item(b.label, Icons.Filled.Category, { onTool(ToolKind.SHAPE) })
                BarButton.TEXT -> item(b.label, Icons.Filled.TextFields, { onTool(ToolKind.TEXT) })
                BarButton.INSTRUMENT -> {
                    item(R.string.instrument_ruler, ImageVector.vectorResource(R.drawable.ic_ruler), { onInstrument(Instrument.RULER) })
                    item(R.string.instrument_square, ImageVector.vectorResource(R.drawable.ic_set_square), { onInstrument(Instrument.SQUARE) })
                    item(R.string.instrument_protractor, ImageVector.vectorResource(R.drawable.ic_protractor), { onInstrument(Instrument.PROTRACTOR) })
                }
                else -> {} // la photo a déjà sa ligne
            }
        }
        views.forEach { v -> item(v.label, v.icon, { onView(v) }) }
        item(R.string.ai_title, Icons.Filled.AutoAwesome, onAssistant)
        item(R.string.read_only_enter, Icons.Filled.Visibility, onReadOnly)
        if (!readOnly) check(R.string.float_setting, floating, onFloating)
        check(R.string.simplebar_setting, simple, onSimple)
        item(R.string.editor_insert_photo, Icons.Filled.AddPhotoAlternate, onPhoto)
        item(R.string.editor_add_page, Icons.AutoMirrored.Filled.NoteAdd, onAddPage)
        item(R.string.export_title, Icons.Filled.Share, onExport)
        if (!readOnly) {
            item(R.string.latex_equation, Icons.Filled.Functions, onLatex)
            item(R.string.editor_import_pdf, Icons.Filled.PictureAsPdf, onImportPdf)
            item(R.string.editor_add_note_pages, Icons.Filled.LibraryAdd, onAddNote)
        }
        item(R.string.customize_title, Icons.Filled.Tune, onCustomize)
        item(R.string.settings, Icons.Filled.Settings, onSettings)
    }
}

/** Chevron : les carnets ouverts, à la place des onglets. */
@Composable
private fun TabsButton(
    tabs: List<NoteTab>, activeId: Long, title: String, readOnly: Boolean,
    onSelect: (Long) -> Unit, onClose: (Long) -> Unit, onRename: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val activeLabel = stringResource(R.string.simplebar_active_note)
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.simplebar_open_notes)) }
        DropdownMenu(open, { open = false }) {
            tabs.forEach { tab ->
                key(tab.id) {
                    val active = tab.id == activeId
                    val name = (if (active && title.isNotEmpty()) title else tab.title).ifEmpty { "…" }
                    DropdownMenuItem(
                        text = {
                            Text(
                                name, Modifier.widthIn(max = 220.dp), fontWeight = if (active) FontWeight.ExtraBold else null,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingIcon = { if (active) Icon(Icons.Filled.Check, activeLabel, tint = MaterialTheme.colorScheme.primary) },
                        trailingIcon = {
                            IconButton(onClick = { open = false; onClose(tab.id) }) {
                                Icon(Icons.Filled.Close, stringResource(R.string.editor_close_tab, name))
                            }
                        },
                        onClick = { open = false; if (!active) onSelect(tab.id) },
                    )
                }
            }
            if (!readOnly) {
                Spacer(Modifier.height(8.dp))
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.editor_rename)) },
                    leadingIcon = { Icon(Icons.Filled.Edit, null) },
                    onClick = { open = false; onRename() },
                )
            }
        }
    }
}

@Composable
private fun SimpleTool(icon: Painter, label: Int, selected: Boolean, themed: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).combinedClickable(role = Role.RadioButton, onLongClick = onLongClick, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            // sur la barre colorée, même marque que [BarTool]
            Modifier.size(40.dp).background(if (!selected) Color.Transparent else if (themed) Color.White.copy(alpha = 0.85f) else Accent, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, stringResource(label), tint = if (!selected) OnSimpleBar else if (themed) TabStripColor else SimpleBarColor) }
    }
}

/** Un stylo préréglé, pointe en bas ; l'actif descend plus bas. Toucher l'actif ou appui long : ses options. */
@Composable
internal fun PenSlot(
    index: Int, pen: PenPreset, active: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?,
    body: Color = OnSimpleBar, accent: Color = Accent,
) {
    val width = if (pen.widthDp == pen.widthDp.roundToInt().toFloat()) pen.widthDp.roundToInt().toString() else "%.1f".format(pen.widthDp)
    val kind = stringResource(
        when (pen.tool) {
            ToolKind.PEN -> R.string.editor_pen_pen
            ToolKind.BALLPOINT -> R.string.editor_pen_ballpoint
            ToolKind.PENCIL -> R.string.editor_pen_pencil
            else -> R.string.tool_highlighter
        }
    )
    val label = stringResource(R.string.simplebar_pen, index + 1, kind, width)
    val options = stringResource(R.string.simplebar_pen_options)
    Box(
        Modifier.size(48.dp, 52.dp).clip(RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp))
            .background(if (active) accent.copy(alpha = 0.3f) else Color.Transparent)
            .combinedClickable(
                role = Role.RadioButton, onClickLabel = options.takeIf { active && onLongClick != null },
                onLongClickLabel = options.takeIf { onLongClick != null }, onLongClick = onLongClick, onClick = onClick,
            )
            .semantics { contentDescription = label; selected = active },
    ) {
        PenShape(
            pen.tool, Color(pen.color or 0xFF000000.toInt()), body,
            Modifier.width(30.dp).fillMaxHeight(if (active) 0.96f else 0.72f),
        )
        Text(width, Modifier.align(Alignment.BottomEnd).padding(end = 2.dp, bottom = 3.dp), fontSize = 10.sp, color = body)
    }
}

/** Contenu du panneau ouvert sous l'outil [kind]. [onPickColor] : sélecteur de couleur, vrai = pour le fond. */
@Composable
internal fun SimplePanel(
    kind: ToolKind, tool: ToolState, pens: PenBox, vm: EditorViewModel,
    onDismiss: () -> Unit, onPickColor: (fill: Boolean) -> Unit, onClearPage: () -> Unit,
) {
    ToolPanel(onDismiss) {
        when (kind) {
            ToolKind.ERASER -> EraserPanel(
                tool.partialErase, tool.eraserRadius, tool.eraseKinds, tool.eraserAutoReturn,
                onPartial = { vm.setEraser(partial = it) }, onRadius = { vm.setEraser(radius = it) },
                onKinds = { vm.setEraser(kinds = it) }, onAutoReturn = { vm.setEraser(autoReturn = it) }, onClearPage = onClearPage,
            )
            ToolKind.LASSO -> LassoPanel(tool.lassoKinds, vm::setLassoKinds)
            ToolKind.SHAPE -> ShapePanel(
                tool.shapeKind, tool.widthDp, tool.color, tool.shapeFill, tool.line, tool.recentColors, tool.customColors,
                onKind = vm::setShape, onWidth = vm::setWidth, onColor = vm::setInkColor, onFill = vm::setShapeFill,
                onLine = vm::setLine, dash = tool.dash, onDash = vm::setDash, onCustomColor = { onPickColor(false) }, onCustomFill = { onPickColor(true) },
            )
            else -> PenPanel(
                pens.current, tool.straight, tool.recentColors, tool.customColors, canDelete = pens.pens.size > 1,
                onTool = vm::selectTool, onWidth = vm::setWidth, onColor = vm::setInkColor, onStraight = vm::setStraight,
                onLine = vm::setLine, dash = tool.dash, onDash = vm::setDash, onCustomColor = { onPickColor(false) },
                pressure = tool.pressureSens, smoothing = tool.smoothing,
                onPressure = vm::setPressureSens, onSmoothing = vm::setSmoothing,
                onDelete = { onDismiss(); vm.removePen(pens.active) },
            )
        }
    }
}
