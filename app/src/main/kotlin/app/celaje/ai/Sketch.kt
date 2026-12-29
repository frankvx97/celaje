package app.celaje.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.annotation.StringRes
import app.celaje.R
import app.celaje.model.Pt
import app.celaje.str
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Algo dibujado sobre una imagen para explicar un pedido. Los puntos van de 0 a 1. */
data class Mark(val tool: Tool, val color: Int, val pts: List<Pt>) {
    enum class Tool(@param:StringRes private val title: Int) {
        Pen(R.string.sketch_pen), Arrow(R.string.sketch_arrow), Circle(R.string.sketch_circle), Highlight(R.string.sketch_highlight);

        val label get() = str(title)
    }

    /** Agrega un punto. La flecha y el círculo solo guardan dónde empiezan y dónde acaban. */
    fun to(p: Pt) = copy(pts = if (tool == Tool.Pen || tool == Tool.Highlight) pts + p else listOf(pts.first(), p))

    /** Un toque suelto no es una flecha ni un círculo. */
    val valid get() = when (tool) {
        Tool.Pen, Tool.Highlight -> pts.isNotEmpty()
        else -> pts.size == 2 && hypot(pts[1].x - pts[0].x, pts[1].y - pts[0].y) > 0.015f
    }
}

/** Dibuja las marcas igual en la pantalla y en la imagen que se envía. */
object Sketch {
    val COLORS = listOf(0xFFFF3B30, 0xFFFFD60A, 0xFF34C759, 0xFF0A84FF, 0xFFFFFFFF, 0xFF000000).map { it.toInt() }

    fun draw(c: Canvas, marks: List<Mark>, area: RectF) = marks.forEach { draw(c, it, area) }

    private fun draw(c: Canvas, m: Mark, area: RectF) {
        val unit = max(area.width(), area.height())
        val width = unit * if (m.tool == Mark.Tool.Highlight) 0.045f else 0.008f
        val at = m.pts.map { area.left + it.x * area.width() to area.top + it.y * area.height() }
        if (at.isEmpty()) return
        val path = Path()
        when (m.tool) {
            Mark.Tool.Pen, Mark.Tool.Highlight -> {
                path.moveTo(at[0].first, at[0].second)
                if (at.size == 1) path.lineTo(at[0].first + 0.1f, at[0].second)
                for (i in 1 until at.size) {
                    val (px, py) = at[i - 1]
                    val (x, y) = at[i]
                    path.quadTo(px, py, (px + x) / 2, (py + y) / 2)
                }
                if (at.size > 1) path.lineTo(at.last().first, at.last().second)
            }
            Mark.Tool.Arrow -> if (at.size == 2) {
                val (x0, y0) = at[0]
                val (x1, y1) = at[1]
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
                val back = atan2(y0 - y1, x0 - x1)
                val head = min(unit * 0.045f, hypot(x1 - x0, y1 - y0) * 0.6f)
                for (turn in listOf(-0.5f, 0.5f)) {
                    path.moveTo(x1, y1)
                    path.lineTo(x1 + head * cos(back + turn), y1 + head * sin(back + turn))
                }
            }
            Mark.Tool.Circle -> if (at.size == 2) {
                val (x0, y0) = at[0]
                val (x1, y1) = at[1]
                path.addOval(RectF(min(x0, x1), min(y0, y1), min(x0, x1) + abs(x1 - x0), min(y0, y1) + abs(y1 - y0)), Path.Direction.CW)
            }
        }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        if (m.tool != Mark.Tool.Highlight) {
            // Un filo de contraste, para que la marca se lea sobre cualquier foto.
            p.color = if (m.color == COLORS.last()) 0x99FFFFFF.toInt() else 0x80000000.toInt()
            p.strokeWidth = width * 1.6f
            c.drawPath(path, p)
        }
        p.color = m.color
        if (m.tool == Mark.Tool.Highlight) p.alpha = 110
        p.strokeWidth = width
        c.drawPath(path, p)
    }

    fun over(base: Bitmap, marks: List<Mark>): Bitmap = if (marks.isEmpty()) base else base.copy(Bitmap.Config.ARGB_8888, true).also {
        draw(Canvas(it), marks, RectF(0f, 0f, it.width.toFloat(), it.height.toFloat()))
    }
}
