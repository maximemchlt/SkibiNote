package fr.plumier.notes.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Icônes au trait de la maquette (objet P, 24 x 24). Le noir est remplacé par la teinte de Icon. */
internal object LibraryIcons {
    private const val STAR = "m12 3 2.7 5.8 6.3.8-4.6 4.3 1.2 6.3L12 17.1l-5.6 3.1 1.2-6.3L3 9.6l6.3-.8z"

    // les cercles du SVG deviennent deux arcs
    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private fun line(name: String, path: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()

    val Doc = line("doc", "M8 3h8l4 4v11H8zM16 3v4h4M8 7H4v14h11v-3")
    val Bin = line("bin", "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5")
    val Files = line("file", "M3 6h6l2 3h10v10H3z")
    val Clock = line("clock", circle(12f, 12f, 8.5f) + "M12 7v5l3 2")
    val Star = line("star", STAR)
    val Settings = line("cog", "M4 7h9M17 7h3M4 17h3M11 17h9" + circle(15f, 7f, 2f) + circle(9f, 17f, 2f))
    val Help = line("help", circle(12f, 12f, 8.5f) + "M9.5 9.5a2.5 2.5 0 1 1 3.4 2.4c-.7.3-.9.8-.9 1.6M12 16.5v.1")
    val Assistant = line("ai", "M11 4c.7 4.6 2.4 6.3 7 7-4.6.7-6.3 2.4-7 7-.7-4.6-2.4-6.3-7-7 4.6-.7 6.3-2.4 7-7zM19 16v4M17 18h4")
    val Select = line("check", circle(12f, 12f, 8.5f) + "M8 12l3 3 5-6")
    val Sort = line("sort", "M4 7h16M7 12h10M10 17h4")
    val ListView = line("list", "M9 6h11M9 12h11M9 18h11M4 6h.1M4 12h.1M4 18h.1")
    val GridView = line("grid", "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z")
    val Down = line("down", "m7 10 5 5 5-5")
    val Plus = line("plus", "M12 5v14M5 12h14")
    val Rename = line("ren", "M4 8h7M4 16h7M15 8h5v8h-5M13 4v16")
    val Duplicate = line("dup", "M8 8h12v12H8zM16 8V4H4v12h4M14 11v6M11 14h6")
    val Move = line("mov", "M3 6h6l2 3h10v10H3zM9 14h6M13 12l2 2-2 2")
    val Share = line("sh", "M12 15V3M8 7l4-4 4 4M5 12v8h14v-8")
    val Pen = line("pen", "m4 20 1-5L16 4l4 4L9 19z")
    val Menu = line("menu", "M4 7h16M4 12h16M4 17h16")
    val Search = line("search", circle(10.5f, 10.5f, 6f) + "M15 15l5 5")

    private fun filledStar(color: Color) = ImageVector.Builder("etoile", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(STAR), fill = SolidColor(color), stroke = SolidColor(Color.White), strokeLineWidth = 1.2f,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

    // deux couleurs : à dessiner avec tint = Color.Unspecified
    val FavoriteOn = filledStar(Color(0xFFF0A800))
    val FavoriteOff = filledStar(Color(0xFFAAB3B0))

    /** Dossier de la maquette (objet F, 116 x 92). */
    fun folder(color: Color): ImageVector {
        val body = addPathNodes("M4 28h108v52q0 6-6 6H10q-6 0-6-6z")
        return ImageVector.Builder("dossier", 116.dp, 92.dp, 116f, 92f)
            .addPath(addPathNodes("M4 12q0-6 6-6h30l10 12h56q6 0 6 6v54H4z"), fill = SolidColor(color))
            .addPath(body, fill = SolidColor(color))
            .addPath(body, fill = SolidColor(Color.White), fillAlpha = 0.28f)
            .build()
    }
}
