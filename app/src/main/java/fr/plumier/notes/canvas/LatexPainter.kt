package fr.plumier.notes.canvas

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.LruCache
import org.scilab.forge.jlatexmath.TeXConstants
import org.scilab.forge.jlatexmath.TeXFormula
import org.scilab.forge.jlatexmath.TeXIcon
import ru.noties.jlatexmath.awt.AndroidGraphics2D
import ru.noties.jlatexmath.awt.Color

/**
 * Formules LaTeX dessinées en vectoriel, en unités « page », à l'origine du canvas.
 * jlatexmath garde un état statique (polices, commandes) et n'est pas sûr entre fils : tout passe par le même verrou.
 * shortcut: verrou unique, le fil principal attend un rendu de miniature en cours ; à revoir si des pages couvertes de formules saccadent.
 */
object LatexPainter {
    /** Analyse à taille fixe puis mise à l'échelle : la formule grandit exactement comme [TextItem.size]. */
    private const val REF = 100f
    private const val LINE = 1.2f

    private class Parsed(val icon: TeXIcon?)

    private val cache = LruCache<Pair<String, Int>, Parsed>(64)
    private val graphics by lazy { AndroidGraphics2D() }
    private val red = Paint(Paint.ANTI_ALIAS_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        color = 0xFFD32F2F.toInt(); typeface = Typeface.MONOSPACE
    }

    private fun parse(code: String, color: Int): Parsed {
        val key = code to color
        cache.get(key)?.let { return it }
        val icon = try {
            TeXFormula(code).TeXIconBuilder()
                .setStyle(TeXConstants.STYLE_DISPLAY).setSize(REF).setFGColor(Color(color)).build()
        } catch (_: Throwable) { // code invalide, y compris une imbrication qui déborde la pile
            null
        }
        return Parsed(icon).also { cache.put(key, it) }
    }

    @Synchronized
    fun valid(code: String): Boolean = parse(code, 0xFF000000.toInt()).icon != null

    /** Largeur et hauteur en unités page. Un code invalide occupe la place de son texte. */
    @Synchronized
    fun measure(code: String, size: Float, color: Int): Pair<Float, Float> {
        val icon = parse(code, color).icon
        if (icon != null) return (icon.iconWidth * size / REF).coerceAtLeast(1f) to (icon.iconHeight * size / REF).coerceAtLeast(1f)
        red.textSize = size
        val lines = code.lines()
        return lines.maxOf { red.measureText(it) }.coerceAtLeast(1f) to lines.size * size * LINE
    }

    @Synchronized
    fun draw(c: Canvas, code: String, size: Float, color: Int) {
        val icon = parse(code, color).icon
        val save = c.save()
        try {
            if (icon != null) {
                c.scale(size / REF, size / REF)
                graphics.setCanvas(c)
                icon.paintIcon(null, graphics, 0, 0)
            } else {
                red.textSize = size
                code.lines().forEachIndexed { i, l -> c.drawText(l, 0f, size + i * size * LINE, red) }
            }
        } catch (_: Exception) {
            // une formule que jlatexmath ne sait pas dessiner reste vide plutôt que de faire tomber la page
        } finally {
            c.restoreToCount(save)
        }
    }
}
