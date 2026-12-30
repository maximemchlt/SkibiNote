package fr.plumier.notes.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.plumier.notes.R
import fr.plumier.notes.canvas.PaperPainter
import fr.plumier.notes.data.PageTemplate
import fr.plumier.notes.model.PAGE_W
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper

private val styleSaver: Saver<PageStyle, Any> = listSaver(
    save = { listOf(it.paper.name, it.color, it.spacing, it.margin, it.h, it.wPt, it.bg.orEmpty(), it.bgIndex) },
    restore = {
        PageStyle(
            Paper.valueOf(it[0] as String), it[1] as Int, it[2] as Float, it[3] as Float,
            it[4] as Float, it[5] as Float, (it[6] as String).ifEmpty { null }, it[7] as Int,
        )
    },
)

// Valeurs de paperColors (PageStylePicker.kt) : blanc, jaune clair, sombre
private val quickColors = listOf(
    0xFFFFFFFF.toInt() to R.string.create_paper_white,
    0xFFFFF8DC.toInt() to R.string.create_paper_cream,
    0xFF1F2423.toInt() to R.string.create_paper_black,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewNoteScreen(
    folders: List<String>,
    subjects: List<String>,
    initialFolder: String,
    initialSubject: String,
    templates: List<PageTemplate>,
    onSaveTemplate: (String, PageStyle) -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onImportBackground: (Uri, (String) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onCreate: (title: String, folder: String, cover: Int, coverFile: String?, style: PageStyle, subject: String) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf(initialFolder) }
    var subject by rememberSaveable { mutableStateOf(initialSubject) }
    var cover by rememberSaveable { mutableIntStateOf(1) }
    var coverFile by rememberSaveable { mutableStateOf<String?>(null) }
    var style by rememberSaveable(stateSaver = styleSaver) { mutableStateOf(PageStyle(color = quickColors[0].first)) }
    var templateSide by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var created by remember { mutableStateOf(false) }
    val images = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onImportBackground(uri) { coverFile = it }
    }
    val pickBackground = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onImportBackground(uri) { style = style.copy(bg = it, bgIndex = -1) }
    }
    val background = rememberStoredImage(style.bg.takeIf { !style.isPdf })

    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            // safeDrawing comprend le clavier (équivaut à imePadding en plus des barres système)
            Column(Modifier.safeDrawingPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.create_close)) }
                    Button(
                        // un double appui ne doit créer qu'un carnet
                        onClick = { if (!created) { created = true; onCreate(title, folder, cover, coverFile, style, subject) } },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onSurface,
                            contentColor = MaterialTheme.colorScheme.surface,
                        ),
                    ) { Text(stringResource(R.string.library_create)) }
                }
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            BigPreview(R.string.create_cover, !templateSide, { templateSide = false }) {
                                CoverArt(cover, coverFile, Modifier.size(128.dp, 170.dp).clip(RoundedCornerShape(6.dp)))
                            }
                            BigPreview(R.string.create_template, templateSide, { templateSide = true }) {
                                val ratio = style.h / PAGE_W
                                val fit = if (ratio >= 170f / 128f) Modifier.size((170f / ratio).dp, 170.dp)
                                else Modifier.size(128.dp, (128f * ratio).dp)
                                PaperPreview(style, background, fit)
                            }
                        }
                        val titleLabel = stringResource(R.string.library_note_title)
                        TextField(
                            value = title,
                            onValueChange = { title = it },
                            modifier = Modifier.widthIn(max = 300.dp).fillMaxWidth().align(Alignment.CenterVertically)
                                .semantics { contentDescription = titleLabel },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center),
                            placeholder = {
                                Text(stringResource(R.string.library_untitled), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                            },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                            ),
                        )
                    }

                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OrientationButton(style) { style = it }
                        Spacer(Modifier.weight(1f))
                        quickColors.forEach { (color, name) ->
                            val label = stringResource(name)
                            val selected = style.color == color
                            Box(
                                Modifier.size(48.dp)
                                    .semantics { contentDescription = label }
                                    .selectable(selected, role = Role.RadioButton) { style = style.copy(color = color) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) Box(Modifier.size(40.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
                                Box(
                                    Modifier.size(30.dp).clip(CircleShape).background(Color(color))
                                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                                )
                            }
                        }
                    }
                    HorizontalDivider()

                    Text(
                        stringResource(if (templateSide) R.string.create_page_types else R.string.create_covers),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (templateSide) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CoverTile(stringResource(R.string.create_image), style.bg != null, { pickBackground.launch(images) }, Role.Button) {
                                if (background != null) PaperPreview(style, background, Modifier.fillMaxSize())
                                else Icon(Icons.Filled.Add, null, Modifier.align(Alignment.Center))
                            }
                            Paper.entries.forEach { p ->
                                val name = stringResource(if (p == Paper.BLANK) R.string.create_blank else paperLabel(p))
                                CoverTile(name, style.paper == p, { style = style.copy(paper = p) }) {
                                    PaperPreview(style.copy(paper = p, h = PAGE_W * 4 / 3), null, Modifier.fillMaxSize())
                                }
                            }
                        }
                    } else {
                        CoverPicker(cover, coverFile, onImage = { pickCover.launch(images) }) { cover = it; coverFile = null }
                    }

                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { more = !more },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.create_more), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        Icon(if (more) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                    }
                    if (more) {
                        FolderField(folder, { folder = it }, folders)
                        SubjectField(subject, { subject = it }, subjects)
                        PageStylePicker(
                            style, { style = it }, templates,
                            onSaveTemplate = { onSaveTemplate(it, style) },
                            onDeleteTemplate = onDeleteTemplate,
                            onPickBackground = { pickBackground.launch(images) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BigPreview(label: Int, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier.selectable(selected, role = Role.Tab, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.onSurface) else BorderStroke(2.dp, Color.Transparent)
        Box(
            Modifier.size(136.dp, 178.dp).border(border, RoundedCornerShape(8.dp)).alpha(if (selected) 1f else 0.75f),
            contentAlignment = Alignment.Center,
        ) { content() }
        Text(
            stringResource(label),
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OrientationButton(style: PageStyle, onStyle: (PageStyle) -> Unit) {
    val detected = detectFormat(style)
    val landscape = detected?.second ?: (style.h < PAGE_W)
    TextButton(
        onClick = { onStyle(detected?.let { (f, l) -> f.styleFor(style, !l) } ?: flipOrientation(style)) },
        modifier = Modifier.heightIn(min = 48.dp),
        // un carré n'a pas d'orientation
        enabled = detected?.first != PageFormat.SQUARE && !style.isPdf,
    ) {
        Box(
            Modifier.size(if (landscape) 22.dp else 16.dp, if (landscape) 16.dp else 22.dp)
                .border(2.dp, LocalContentColor.current, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (landscape) R.string.style_landscape else R.string.style_portrait))
    }
}

/** Haut de la page, dessiné par le même code que l'éditeur ; lignes écartées et épaissies pour rester lisibles en petit. */
@Composable
private fun PaperPreview(style: PageStyle, background: ImageBitmap?, modifier: Modifier) {
    Canvas(modifier.shadow(2.dp, RoundedCornerShape(4.dp), clip = true)) {
        val k = size.width / PAGE_W
        drawIntoCanvas {
            val c = it.nativeCanvas
            c.save()
            c.scale(k, k)
            c.clipRect(0f, 0f, PAGE_W, size.height / k)
            PaperPainter.draw(
                c, style.copy(spacing = style.spacing * 2.5f),
                background = background?.asAndroidBitmap(), stroke = maxOf(1f, 0.6f * density / k),
            )
            c.restore()
        }
    }
}
