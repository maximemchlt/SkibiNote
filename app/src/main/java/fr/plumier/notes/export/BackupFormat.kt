@file:OptIn(ExperimentalSerializationApi::class)

package fr.plumier.notes.export

import fr.plumier.notes.data.PointCodec
import fr.plumier.notes.library.Folders
import fr.plumier.notes.model.AlignKind
import fr.plumier.notes.model.FontKind
import fr.plumier.notes.model.ImageItem
import fr.plumier.notes.model.Dash
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.Page
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Plot
import fr.plumier.notes.model.decodePlot
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.Stroke
import fr.plumier.notes.model.StrokePoint
import fr.plumier.notes.model.TextItem
import fr.plumier.notes.model.ToolKind
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

internal class BackupNote(
    val title: String, val folder: String, val cover: Int, val pages: List<Page>,
    val favorite: Boolean = false, val subject: String = "", val coverFile: String? = null,
)

@Serializable private class Header(val format: Int)
// favorite et subject viennent de la 0.5, coverFile de la 1.0 : une sauvegarde plus ancienne reste lisible.
@Serializable private class NoteDto(
    val title: String = "", val folder: String = "", val cover: Int = 0, val pages: List<PageDto> = emptyList(),
    val favorite: Boolean = false, val subject: String = "", val coverFile: String? = null,
)

// Les énumérations sont des chaînes : une valeur inconnue (version future) ne casse pas tout le carnet.
@Serializable private class PageDto(
    val paper: String, val color: Int, val spacing: Float, val margin: Float, val h: Float, val wPt: Float,
    val bg: String? = null, val bgIndex: Int = -1,
    val strokes: List<StrokeDto> = emptyList(), val images: List<ImageDto> = emptyList(), val texts: List<TextDto> = emptyList(),
    // 1.1 : écrits seulement s'ils diffèrent du défaut
    @EncodeDefault(EncodeDefault.Mode.NEVER) val turn: Int = 0,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val bookmark: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val outline: String? = null,
)
// null : Base64 abîmé, le trait est sauté seul. Les points sont décodés dès la lecture : pas de chaînes gardées pour tout le carnet.
private class Pts(val points: List<StrokePoint>?)

private object PtsSerializer : KSerializer<Pts> {
    override val descriptor = PrimitiveSerialDescriptor("Pts", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: Pts) =
        encoder.encodeString(Base64.getEncoder().encodeToString(PointCodec.encode(value.points.orEmpty())))
    override fun deserialize(decoder: Decoder) =
        decoder.decodeString().let { s -> Pts(runCatching { PointCodec.decode(Base64.getDecoder().decode(s)) }.getOrNull()) }
}

@Serializable private class StrokeDto(
    val tool: String, val color: Int, val width: Float, @Serializable(with = PtsSerializer::class) val pts: Pts,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val line: String = "SOLID", // écrit seulement s'il n'est pas continu
    @EncodeDefault(EncodeDefault.Mode.NEVER) val shape: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val fill: Int? = null,
    // 1.3 : gardé en JSON brut, des courbes illisibles ne font pas perdre le carnet
    @EncodeDefault(EncodeDefault.Mode.NEVER) val plot: JsonElement? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val dashLen: Float = 1f,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val dashGap: Float = 1f,
)
@Serializable private class ImageDto(val file: String, val x: Float, val y: Float, val w: Float, val h: Float, val rotation: Float = 0f)
@Serializable private class TextDto(
    val text: String, val x: Float, val y: Float, val w: Float, val size: Float, val color: Int,
    val font: String, val align: String, val rotation: Float = 0f, val comment: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val latex: Boolean = false, // écrit seulement pour une formule
    @EncodeDefault(EncodeDefault.Mode.NEVER) val closed: Boolean = false,
)

/** Partie pure de la sauvegarde : carnet <-> JSON. Les points des traits sont en Base64 de [PointCodec]. */
internal object BackupFormat {
    const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun header(): String = json.encodeToString(Header(VERSION))

    /** Numéro de version de l'en-tête ; lève une exception si ce n'est pas un en-tête valide. */
    fun version(text: String): Int = json.decodeFromString<Header>(text).format

    /** Un nom de fichier simple : pas de séparateur, pas de "..", pas de caractère de contrôle. */
    fun isSafeName(name: String) =
        name.isNotEmpty() && name.length <= 200 && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.code < 32 }

    /** Fichiers (photos, fonds, PDF) utilisés par ces pages. */
    fun filesOf(pages: List<Page>): Set<String> = buildSet {
        for (p in pages) {
            p.style.bg?.let { add(it) }
            p.images.forEach { add(it.file) }
        }
    }

    private fun dto(p: Page): PageDto {
        val s = p.style
        return PageDto(
            s.paper.name, s.color, s.spacing, s.margin, s.h, s.wPt, s.bg, s.bgIndex,
            p.strokes.map { StrokeDto(it.tool.name, it.color, it.widthDp, Pts(it.points), it.line.name, it.shape, it.fill, it.plot?.let { c -> json.encodeToJsonElement(Plot.serializer(), c) }, it.dash.len, it.dash.gap) },
            p.images.map { ImageDto(it.file, it.x, it.y, it.w, it.h, it.rotation) },
            p.texts.map { TextDto(it.text, it.x, it.y, it.w, it.size, it.color, it.font.name, it.align.name, it.rotation, it.comment, it.latex, it.closed) },
            s.turn, p.bookmark, p.outline,
        )
    }

    /**
     * Même JSON que [NoteDto], écrit page par page : un gros carnet ne tient pas en une seule chaîne.
     * [out] n'est jamais fermé : c'est l'entrée du zip, encore ouverte.
     */
    fun write(n: BackupNote, out: OutputStream) {
        val o = object : OutputStream() {
            override fun write(b: Int) = out.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun flush() = out.flush()
        }
        fun raw(s: String) = o.write(s.toByteArray())
        fun str(s: String) = json.encodeToString(String.serializer(), s)
        raw("{\"title\":${str(n.title)},\"folder\":${str(n.folder)},\"cover\":${n.cover},\"pages\":[")
        n.pages.forEachIndexed { i, p ->
            if (i > 0) raw(",")
            json.encodeToStream(PageDto.serializer(), dto(p), o)
        }
        raw("],\"favorite\":${n.favorite},\"subject\":${str(n.subject)}")
        n.coverFile?.let { raw(",\"coverFile\":${str(it)}") }
        raw("}")
    }

    fun encode(n: BackupNote): String = java.io.ByteArrayOutputStream().also { write(n, it) }.toString("UTF-8")

    /**
     * [fileOf] donne le nom final d'un fichier de la sauvegarde, ou null s'il est absent : la photo ou le fond sont alors ignorés.
     * Les éléments à valeur inconnue sont sautés ; null si plus aucune page ne reste. Lève une exception si le JSON est abîmé.
     */
    fun decode(text: String, fileOf: (String) -> String?): BackupNote? = build(json.decodeFromString<NoteDto>(text), fileOf)

    /** Comme [decode] mais lit [input] sans le fermer (entrée de zip) ; le reste non lu est consommé ou refusé. */
    fun decode(input: InputStream, fileOf: (String) -> String?): BackupNote? =
        build(json.decodeFromStream<NoteDto>(object : FilterInputStream(input) { override fun close() {} }), fileOf)

    private fun build(d: NoteDto, fileOf: (String) -> String?): BackupNote? {
        val pages = d.pages.mapNotNull { p ->
            val paper = enumOrNull<Paper>(p.paper)
            if (paper == null || p.h !in 80f..8000f || p.wPt !in 20f..15000f) return@mapNotNull null
            val bg = p.bg?.let(fileOf)
            Page(
                0, PageStyle(paper, p.color, p.spacing.coerceIn(8f, 200f), p.margin.coerceIn(0f, 800f), p.h, p.wPt, bg, if (bg == null) -1 else p.bgIndex, p.turn.coerceIn(0, 3)),
                p.strokes.mapNotNull { s ->
                    val tool = enumOrNull<ToolKind>(s.tool) ?: return@mapNotNull null
                    s.pts.points?.let { Stroke(0, tool, s.color, s.width, it, 0, enumOrNull<LineStyle>(s.line) ?: LineStyle.SOLID, s.shape, s.fill, s.plot?.let { decodePlot(it.toString()) }, Dash(s.dashLen, s.dashGap).safe()) }
                },
                p.images.mapNotNull { i -> fileOf(i.file)?.let { ImageItem(0, it, i.x, i.y, i.w, i.h, i.rotation) } },
                p.texts.mapNotNull { t ->
                    val font = enumOrNull<FontKind>(t.font) ?: return@mapNotNull null
                    val align = enumOrNull<AlignKind>(t.align) ?: return@mapNotNull null
                    TextItem(0, t.text, t.x, t.y, t.w, t.size, t.color, font, align, t.rotation, t.comment, t.latex, t.closed)
                },
                p.bookmark, p.outline,
            )
        }
        return if (pages.isEmpty()) null else BackupNote(d.title, Folders.clean(d.folder), d.cover, pages, d.favorite, d.subject.trim(), d.coverFile?.let(fileOf))
    }

    private inline fun <reified E : Enum<E>> enumOrNull(name: String): E? = enumValues<E>().firstOrNull { it.name == name }
}
