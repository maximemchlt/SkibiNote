package fr.plumier.notes.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.RectF
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.plumier.notes.R
import fr.plumier.notes.canvas.Pressed
import fr.plumier.notes.editor.EditorViewModel
import fr.plumier.notes.editor.TextSpec
import fr.plumier.notes.editor.ToolState
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.text.PdfWord
import fr.plumier.notes.text.PdfWords
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File

private val markColors = listOf(
    0x66FACC15 to R.string.press_mark_yellow, 0x664ADE80 to R.string.press_mark_green,
    0x66F472B6 to R.string.press_mark_pink, 0x6660A5FA to R.string.press_mark_blue,
)

/** Mots des pages de PDF pour le canevas, qui les demande sans attendre. Fil principal seulement. */
internal class PdfWordCache(private val reader: PdfWords, private val scope: CoroutineScope) {
    private val known = object : LinkedHashMap<String, List<PdfWord>?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PdfWord>?>) = size > 12
    }

    /** null tant que la lecture n'est pas finie ; elle est lancée si besoin. */
    fun of(style: PageStyle): List<PdfWord>? {
        if (!style.isPdf) return emptyList()
        val key = "${style.bg}#${style.bgIndex}#${style.turn}#${style.h}"
        if (key !in known) {
            known[key] = null
            scope.launch { known[key] = reader.of(style) }
        }
        return known[key]
    }
}

@Composable
internal fun rememberPdfWords(dir: File): PdfWordCache {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val reader = remember(dir) { PdfWords(context.applicationContext, dir) }
    DisposableEffect(reader) { onDispose { reader.close() } }
    return remember(reader) { PdfWordCache(reader, scope) }
}

/** Zone d'un point : ce qu'on y colle est centré dessus. */
internal fun pressArea(p: Pressed) = RectF(p.x - 1f, p.y - 1f, p.x + 1f, p.y + 1f)

/**
 * Menu de l'appui long : pour des mots de PDF, copier, surligner, souligner ; ailleurs, coller, sélectionner, ajouter.
 * [onPhoto] et [onWrite] null : action absente.
 */
@Composable
internal fun PressBar(
    pressed: Pressed, pages: List<Page>, vm: EditorViewModel, tool: ToolState, canPaste: Boolean, readOnly: Boolean,
    onText: () -> Unit, onPhoto: (() -> Unit)?, onWrite: (() -> Unit)?, onDone: () -> Unit,
) {
    val clipboard = LocalContext.current.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val page = pages.firstOrNull { it.id == pressed.pageId } ?: return
    val text = pressed.text
    if (text == null && readOnly && onWrite == null) return
    // la description seule : lire le contenu afficherait un avertissement d'Android
    val textClip = remember(pressed) {
        clipboard.primaryClipDescription?.let {
            it.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || it.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
        } == true
    }
    val all = remember(page) { (page.strokes.map { it.id } + page.images.map { it.id } + page.texts.map { it.id }).toSet() }

    @Composable
    fun entry(label: Int, action: () -> Unit) = TextButton(
        onClick = { action(); onDone() }, Modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
    ) { Text(stringResource(label), maxLines = 1) }

    MaterialTheme(colorScheme = colorsFor(dark = true)) {
        Surface(
            // l'écouteur vide empêche les touches de traverser la barre jusqu'au canevas
            Modifier.pointerInput(Unit) {},
            shape = RoundedCornerShape(28.dp), color = Color(0xFF2A2A2A), contentColor = Color(0xFFE8E8E8), shadowElevation = 6.dp,
        ) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (text != null) {
                    entry(R.string.editor_copy) { clipboard.setPrimaryClip(ClipData.newPlainText("SkibiNote", text)) }
                    if (!readOnly) {
                        entry(R.string.press_underline) { vm.markText(page.id, pressed.boxes, tool.penColor, underline = true) }
                        markColors.forEach { (color, name) ->
                            Swatch(color or 0xFF000000.toInt(), stringResource(name), false) {
                                vm.markText(page.id, pressed.boxes, color, underline = false)
                                onDone()
                            }
                        }
                    }
                } else if (!readOnly) {
                    if (canPaste) entry(R.string.editor_paste) { vm.paste(pages.indexOf(page), pressArea(pressed)) }
                    if (textClip) entry(R.string.press_paste_text) {
                        val pasted = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        vm.addText(page.id, pressed.x, pressed.y, TextSpec(pasted, tool.textSize, tool.textColor, tool.textFont, tool.textAlign))
                    }
                    pressed.item?.let { entry(R.string.press_select) { vm.pick(setOf(it)) } }
                    if (all.isNotEmpty()) entry(R.string.press_select_all) { vm.pick(all) }
                    entry(R.string.press_text, onText)
                    if (onPhoto != null) entry(R.string.press_photo, onPhoto)
                } else if (onWrite != null) entry(R.string.press_write, onWrite)
            }
        }
    }
}
