package fr.plumier.notes.canvas

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import fr.plumier.notes.geometry.Instrument
import fr.plumier.notes.geometry.InstrumentPose
import fr.plumier.notes.geometry.PROTRACTOR_R
import fr.plumier.notes.geometry.RULER_H
import fr.plumier.notes.geometry.RULER_W
import fr.plumier.notes.geometry.SQUARE_LEG
import fr.plumier.notes.geometry.cmUnits
import fr.plumier.notes.geometry.magnetAngle
import fr.plumier.notes.model.Page
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Dessin et gestes de l'instrument posé au-dessus des pages. Rien n'en est enregistré. */
internal class InstrumentLayer(
    private val camera: Camera, private val density: Float, private val slop: Float, private val tick: () -> Unit,
) {
    var pose: InstrumentPose? = null
        private set
    private var op = NONE
    var secondId = -1 // second doigt d'un geste à deux doigts
        private set
    val twoFingers get() = op == TWO
    private var base: InstrumentPose? = null // pose au début du geste
    private var firstId = -1
    private var downX = 0f
    private var downY = 0f
    private var down2X = 0f
    private var down2Y = 0f
    private var moved = false

    fun setKind(kind: Instrument?) {
        if (kind == null) { pose = null; base = null; op = NONE } else pose = pose?.copy(kind = kind)
    }

    /** La pose, créée au centre visible au premier besoin ; null tant que la vue ou les pages manquent. */
    fun ensure(kind: Instrument, pages: List<Page>): InstrumentPose? {
        pose?.let { return it }
        if (camera.vw == 0f || pages.isEmpty()) return null
        val x = camera.toWorldX(camera.vw / 2f); val y = camera.toWorldY((camera.topInset + camera.vh) / 2f)
        val i = camera.pageAt(x, y).takeIf { it >= 0 } ?: camera.centerIndex()
        return InstrumentPose(kind, x, y, 0f, cmUnits(pages[i.coerceIn(0, pages.lastIndex)].style.wPt)).also { pose = it }
    }

    /** Replace la pose après un changement de disposition des pages. */
    fun moveBy(dx: Float, dy: Float) {
        pose = pose?.let { it.copy(cx = it.cx + dx, cy = it.cy + dy) }
    }

    // ------------------------------------------------------------------ gestes
    private fun handleAt(kind: Instrument) = when (kind) {
        Instrument.RULER -> 4.5f to 0f
        Instrument.SQUARE -> 2.4f to 2.2f
        Instrument.PROTRACTOR -> 2.2f to -1.3f
    }

    private fun closeAt(kind: Instrument) = when (kind) {
        Instrument.RULER -> -4.5f to 0f
        Instrument.SQUARE -> -2.4f to -2.4f
        Instrument.PROTRACTOR -> -2.2f to -1.3f
    }

    private fun near(p: InstrumentPose, at: Pair<Float, Float>, sx: Float, sy: Float): Boolean {
        val (x, y) = p.toWorld(at.first, at.second)
        return hypot(sx - x * camera.scale - camera.tx, sy - y * camera.scale - camera.ty) <= HIT_DP * density
    }

    fun contains(sx: Float, sy: Float) = pose?.contains(camera.toWorldX(sx), camera.toWorldY(sy)) == true

    /** true si l'appui est pour l'instrument. Au stylet, la bande des bords reste à l'outil en cours (tracé, gomme...). */
    fun down(p: InstrumentPose, id: Int, sx: Float, sy: Float, stylus: Boolean): Boolean {
        val x = camera.toWorldX(sx); val y = camera.toWorldY(sy)
        op = when {
            near(p, closeAt(p.kind), sx, sy) -> CLOSE
            near(p, handleAt(p.kind), sx, sy) -> ROTATE
            !p.contains(x, y) -> return false
            stylus && p.nearestEdge(x, y).dist <= EDGE_DP * density / camera.scale -> return false
            else -> MOVE
        }
        base = p; firstId = id; secondId = -1; downX = sx; downY = sy; moved = false
        return true
    }

    fun second(e: MotionEvent, idx: Int) {
        val i = e.findPointerIndex(firstId)
        if (i < 0) return
        op = TWO
        base = pose
        secondId = e.getPointerId(idx)
        downX = e.getX(i); downY = e.getY(i); down2X = e.getX(idx); down2Y = e.getY(idx)
        moved = false
    }

    fun move(e: MotionEvent) {
        val b = base ?: return
        val i = e.findPointerIndex(firstId)
        if (i < 0 || op == CLOSE) return
        val x = e.getX(i); val y = e.getY(i)
        var j = -1
        if (op == TWO) { j = e.findPointerIndex(secondId); if (j < 0) return }
        if (!moved) {
            if (hypot(x - downX, y - downY) < slop && (j < 0 || hypot(e.getX(j) - down2X, e.getY(j) - down2Y) < slop)) return
            moved = true
        }
        var cx = b.cx; var cy = b.cy; var deg = b.angleDeg
        when (op) {
            MOVE -> { cx += (x - downX) / camera.scale; cy += (y - downY) / camera.scale }
            ROTATE -> {
                val ox = b.cx * camera.scale + camera.tx; val oy = b.cy * camera.scale + camera.ty
                deg = turned(b.angleDeg, atan2(downY - oy, downX - ox), atan2(y - oy, x - ox))
            }
            TWO -> {
                val x2 = e.getX(j); val y2 = e.getY(j)
                deg = turned(b.angleDeg, atan2(down2Y - downY, down2X - downX), atan2(y2 - y, x2 - x))
                // le point saisi entre les doigts les suit
                val a = (deg - b.angleDeg) * PI.toFloat() / 180f
                val vx = b.cx - camera.toWorldX((downX + down2X) / 2f); val vy = b.cy - camera.toWorldY((downY + down2Y) / 2f)
                cx = camera.toWorldX((x + x2) / 2f) + vx * cos(a) - vy * sin(a)
                cy = camera.toWorldY((y + y2) / 2f) + vx * sin(a) + vy * cos(a)
            }
        }
        val next = b.copy(
            // le centre reste dans la vue : l'instrument ne peut pas être perdu
            cx = cx.coerceIn(camera.toWorldX(0f), camera.toWorldX(camera.vw)),
            cy = cy.coerceIn(camera.toWorldY(camera.topInset.coerceAtMost(camera.vh)), camera.toWorldY(camera.vh)),
            angleDeg = deg,
        )
        if (deg != pose?.angleDeg && deg % 15f == 0f) tick()
        pose = next
    }

    private fun turned(from: Float, a0: Float, a1: Float) = magnetAngle(normalized(from + (a1 - a0) * 180f / PI.toFloat()))

    private fun normalized(d: Float) = ((d % 360f) + 360f) % 360f

    /** Fin du geste ; true si la croix a été relâchée sur elle-même. */
    fun up(e: MotionEvent): Boolean {
        val p = pose
        val i = e.findPointerIndex(firstId)
        val close = op == CLOSE && p != null && i >= 0 && near(p, closeAt(p.kind), e.getX(i), e.getY(i))
        end()
        return close
    }

    /** Garde la pose : le stylet qui arrive ne doit pas faire sauter la latte que le doigt tient. */
    fun end() {
        op = NONE; base = null; firstId = -1; secondId = -1
    }

    /** Geste annulé par le système (paume) : retour à la pose de départ. */
    fun revert() {
        base?.let { pose = it }
        end()
    }

    // ------------------------------------------------------------------ dessin
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val arcBox = RectF()

    fun draw(c: Canvas, p: InstrumentPose, paper: Int, accent: Int) {
        val k = p.cm * camera.scale // pixels par cm
        val darkPaper = Color.luminance(paper) < 0.4f
        val fg = if (darkPaper) 0xF0F2F2F2.toInt() else 0xE0101820.toInt()
        ink.color = fg; ink.strokeWidth = density
        label.color = fg
        c.save()
        c.translate(p.cx * camera.scale + camera.tx, p.cy * camera.scale + camera.ty)
        c.rotate(p.angleDeg)
        outline(p.kind, k)
        fill.color = if (darkPaper) 0x38FFFFFF else 0x305B8DB8
        c.drawPath(path, fill)
        c.drawPath(path, ink)
        when (p.kind) {
            Instrument.RULER -> {
                val x0 = -(RULER_W - 1f) / 2f * k
                scaleMarks(c, k, x0, -RULER_H / 2 * k, 1f, 0f, 0f, 1f, 15)
                scaleMarks(c, k, x0, RULER_H / 2 * k, 1f, 0f, 0f, -1f, 15)
            }
            Instrument.SQUARE -> {
                val a = SQUARE_LEG / 3 * k
                scaleMarks(c, k, -a + 0.5f * k, a, 1f, 0f, 0f, -1f, 10, last = 9) // le 10 déborderait de la pointe
                scaleMarks(c, k, -a, a - 0.5f * k, 0f, -1f, 1f, 0f, 10, zero = false, last = 9)
            }
            Instrument.PROTRACTOR -> degrees(c, k)
        }
        // angle affiché droit quel que soit celui de l'instrument
        val shown = ((360f - p.angleDeg) % (if (p.kind == Instrument.RULER) 180f else 360f)).roundToInt()
        val ay = if (p.kind == Instrument.PROTRACTOR) -2.8f * k else 0f
        c.save(); c.rotate(-p.angleDeg, 0f, ay)
        label.textSize = 14f * density
        c.drawText("$shown°", 0f, ay + 5f * density, label)
        c.restore()
        button(c, handleAt(p.kind), k, accent, p.angleDeg, close = false)
        button(c, closeAt(p.kind), k, accent, p.angleDeg, close = true)
        c.restore()
    }

    private fun outline(kind: Instrument, k: Float) {
        path.rewind()
        path.fillType = Path.FillType.EVEN_ODD
        when (kind) {
            Instrument.RULER -> path.addRect(-RULER_W / 2 * k, -RULER_H / 2 * k, RULER_W / 2 * k, RULER_H / 2 * k, Path.Direction.CW)
            Instrument.SQUARE -> {
                val a = SQUARE_LEG / 3
                path.moveTo(-a * k, a * k); path.lineTo(2 * a * k, a * k); path.lineTo(-a * k, -2 * a * k); path.close()
                // l'évidement
                val i = -a + 2.2f; val j = a - 2.2f; val far = j + a - 1.7f
                path.moveTo(i * k, j * k); path.lineTo(far * k, j * k); path.lineTo(i * k, (i - a + 1.7f) * k); path.close()
            }
            Instrument.PROTRACTOR -> {
                val r = PROTRACTOR_R * k
                arcBox.set(-r, -r, r, r)
                path.arcTo(arcBox, 180f, 180f, true); path.close()
            }
        }
    }

    /**
     * Graduations en mm le long d'un bord : départ (x0, y0), direction (ux, uy), vers l'intérieur (nx, ny).
     * Trop serrées à l'écran, les millimètres puis des chiffres sautent.
     */
    private fun scaleMarks(
        c: Canvas, k: Float, x0: Float, y0: Float, ux: Float, uy: Float, nx: Float, ny: Float, cms: Int, zero: Boolean = true, last: Int = cms,
    ) {
        val step = when { k / 10f >= 4f * density -> 1; k / 2f >= 4f * density -> 5; else -> 10 }
        val every = when { k >= 18f * density -> 1; k >= 9f * density -> 2; else -> 5 }
        label.textSize = (0.32f * k).coerceIn(8f * density, 13f * density)
        for (mm in 0..cms * 10 step step) {
            val d = mm / 10f * k
            val len = (if (mm % 10 == 0) 0.4f else if (mm % 5 == 0) 0.3f else 0.18f) * k
            val x = x0 + ux * d; val y = y0 + uy * d
            c.drawLine(x, y, x + nx * len, y + ny * len, ink)
            val n = mm / 10
            if (mm % 10 == 0 && n % every == 0 && n <= last && (zero || n > 0)) {
                val off = 0.45f * k + label.textSize / 2f
                c.drawText("$n", x + nx * off, y + ny * off + label.textSize * 0.35f, label)
            }
        }
    }

    /** Degrés de 0 à 180 dans les deux sens, et repère central. */
    private fun degrees(c: Canvas, k: Float) {
        val r = PROTRACTOR_R * k
        val perDeg = r * PI.toFloat() / 180f
        val step = when { perDeg >= 3f * density -> 1; perDeg * 5 >= 4f * density -> 5; else -> 10 }
        val every = when { perDeg * 10 >= 20f * density -> 10; else -> 30 }
        label.textSize = (0.28f * k).coerceIn(7f * density, 12f * density)
        for (a in 0..180 step step) {
            val t = a * PI.toFloat() / 180f
            val ux = cos(t); val uy = -sin(t)
            val len = (if (a % 10 == 0) 0.45f else if (a % 5 == 0) 0.32f else 0.2f) * k
            c.drawLine(ux * r, uy * r, ux * (r - len), uy * (r - len), ink)
            if (a % every != 0) continue
            // tangent à l'arc ; les chiffres des bouts sont remontés pour rester au-dessus de la base
            c.save(); c.rotate(90f - a.coerceIn(5, 175))
            c.drawText("$a", 0f, -(r - 0.85f * k), label)
            if (k >= 14f * density) c.drawText("${180 - a}", 0f, -(r - 1.45f * k), label)
            c.restore()
        }
        c.drawLine(0f, 0f, 0f, -0.7f * k, ink)
        c.drawLine(-0.4f * k, 0f, 0.4f * k, 0f, ink)
        c.drawCircle(0f, 0f, 0.15f * k, ink)
    }

    /** Poignée de rotation (flèche en arc) ou croix de fermeture. */
    private fun button(c: Canvas, at: Pair<Float, Float>, k: Float, accent: Int, angle: Float, close: Boolean) {
        val x = at.first * k; val y = at.second * k
        c.save(); c.rotate(-angle, x, y) // droit : une croix penchée se lirait « + »
        val r = 15f * density
        fill.color = accent
        c.drawCircle(x, y, r, fill)
        ink.color = if (Color.luminance(accent) < 0.4f) Color.WHITE else Color.BLACK
        ink.strokeWidth = 2f * density
        val q = r * 0.45f
        if (close) {
            c.drawLine(x - q, y - q, x + q, y + q, ink); c.drawLine(x - q, y + q, x + q, y - q, ink)
        } else {
            arcBox.set(x - q, y - q, x + q, y + q)
            c.drawArc(arcBox, 0f, 280f, false, ink)
            // pointe au bout de l'arc, à 280°
            val ex = x + q * 0.17f; val ey = y - q * 0.98f
            c.drawLine(ex, ey, ex - q * 0.7f, ey - q * 0.35f, ink)
            c.drawLine(ex, ey, ex - q * 0.45f, ey + q * 0.6f, ink)
        }
        c.restore()
    }

    companion object {
        const val EDGE_DP = 14f
        private const val HIT_DP = 24f
        private const val NONE = 0
        private const val MOVE = 1
        private const val ROTATE = 2
        private const val TWO = 3
        private const val CLOSE = 4
    }
}
