@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package android.graphics

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.ColorFilter as SkColorFilter
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.MaskFilter as SkMaskFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.impl.use

class PointF(var x: Float, var y: Float)

class Rect(var left: Int, var top: Int, var right: Int, var bottom: Int) {
    fun width() = right - left
    fun height() = bottom - top
    override fun equals(other: Any?) = other is Rect && left == other.left && top == other.top && right == other.right && bottom == other.bottom
    override fun hashCode() = ((left * 31 + top) * 31 + right) * 31 + bottom
    override fun toString() = "Rect($left, $top - $right, $bottom)"
}

class RectF(var left: Float, var top: Float, var right: Float, var bottom: Float) {
    fun width() = right - left
    fun height() = bottom - top
    internal fun skia() = org.jetbrains.skia.Rect.makeLTRB(left, top, right, bottom)
    override fun toString() = "RectF($left, $top, $right, $bottom)"
}

object Color {
    const val BLACK = -0x1000000
    const val WHITE = -1
    const val RED = -0x10000
    const val BLUE = -0xFFFF01
    const val TRANSPARENT = 0
}

object PorterDuff {
    enum class Mode(internal val skia: BlendMode) {
        SRC(BlendMode.SRC), SRC_IN(BlendMode.SRC_IN), DST_IN(BlendMode.DST_IN), DST_OUT(BlendMode.DST_OUT)
    }
}

class PorterDuffXfermode(internal val mode: PorterDuff.Mode)
class PorterDuffColorFilter(internal val color: Int, internal val mode: PorterDuff.Mode)

class BlurMaskFilter(internal val radius: Float, internal val style: Blur) {
    enum class Blur { NORMAL }
}

class Shader {
    enum class TileMode { MIRROR }
}

class BitmapShader(internal val bitmap: Bitmap, x: Shader.TileMode, y: Shader.TileMode) {
    internal var matrix = Matrix()
    fun setLocalMatrix(m: Matrix) { matrix = m }
}

/** Matriz de 3 x 3, por filas. */
class Matrix {
    enum class ScaleToFit { FILL }

    private var m = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    internal fun skia() = Matrix33(*m)

    private fun after(o: FloatArray) {
        m = FloatArray(9) { i -> (0..2).map { k -> o[i / 3 * 3 + k] * m[k * 3 + i % 3] }.sum() }
    }

    fun postTranslate(x: Float, y: Float) = after(floatArrayOf(1f, 0f, x, 0f, 1f, y, 0f, 0f, 1f))
    fun postScale(x: Float, y: Float) = after(floatArrayOf(x, 0f, 0f, 0f, y, 0f, 0f, 0f, 1f))

    fun setRectToRect(from: RectF, to: RectF, fit: ScaleToFit): Boolean {
        val sx = to.width() / from.width()
        val sy = to.height() / from.height()
        m = floatArrayOf(sx, 0f, to.left - from.left * sx, 0f, sy, to.top - from.top * sy, 0f, 0f, 1f)
        return true
    }

    /** Lleva cuatro esquinas a otras cuatro. */
    fun setPolyToPoly(from: FloatArray, fi: Int, to: FloatArray, ti: Int, count: Int): Boolean {
        check(count == 4)
        // Ocho ecuaciones con ocho incógnitas, resueltas por eliminación.
        val a = Array(8) { DoubleArray(9) }
        for (k in 0 until 4) {
            val x = from[fi + k * 2].toDouble()
            val y = from[fi + k * 2 + 1].toDouble()
            val u = to[ti + k * 2].toDouble()
            val v = to[ti + k * 2 + 1].toDouble()
            a[k * 2] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
            a[k * 2 + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        for (c in 0 until 8) {
            val p = (c until 8).maxBy { abs(a[it][c]) }
            if (abs(a[p][c]) < 1e-9) return false
            a[c] = a[p].also { a[p] = a[c] }
            for (r in 0 until 8) if (r != c) {
                val f = a[r][c] / a[c][c]
                if (f != 0.0) for (k in c..8) a[r][k] -= f * a[c][k]
            }
        }
        m = FloatArray(9) { if (it == 8) 1f else (a[it][8] / a[it][it]).toFloat() }
        return true
    }

    fun mapRect(r: RectF): Boolean {
        val xs = FloatArray(4)
        val ys = FloatArray(4)
        for (k in 0 until 4) {
            val x = if (k % 2 == 0) r.left else r.right
            val y = if (k < 2) r.top else r.bottom
            val w = m[6] * x + m[7] * y + m[8]
            xs[k] = (m[0] * x + m[1] * y + m[2]) / w
            ys[k] = (m[3] * x + m[4] * y + m[5]) / w
        }
        r.left = xs.min(); r.right = xs.max(); r.top = ys.min(); r.bottom = ys.max()
        return true
    }
}

class Path {
    enum class Direction(internal val skia: PathDirection) { CW(PathDirection.CLOCKWISE), CCW(PathDirection.COUNTER_CLOCKWISE) }

    internal val skia = org.jetbrains.skia.Path()
    fun moveTo(x: Float, y: Float) { skia.moveTo(x, y) }
    fun lineTo(x: Float, y: Float) { skia.lineTo(x, y) }
    fun rLineTo(x: Float, y: Float) { skia.rLineTo(x, y) }
    fun quadTo(x: Float, y: Float, x2: Float, y2: Float) { skia.quadTo(x, y, x2, y2) }
    fun close() { skia.closePath() }
    fun addCircle(x: Float, y: Float, r: Float, d: Direction) { skia.addCircle(x, y, r, d.skia) }
    fun addOval(r: RectF, d: Direction) { skia.addOval(r.skia(), d.skia) }
}

class Paint(private val flags: Int = 0) {
    enum class Style(internal val skia: PaintMode) { FILL(PaintMode.FILL), STROKE(PaintMode.STROKE) }
    enum class Cap(internal val skia: PaintStrokeCap) { BUTT(PaintStrokeCap.BUTT), ROUND(PaintStrokeCap.ROUND) }
    enum class Join(internal val skia: PaintStrokeJoin) { MITER(PaintStrokeJoin.MITER), ROUND(PaintStrokeJoin.ROUND) }

    var color = Color.BLACK
    var alpha: Int
        get() = color ushr 24
        set(v) { color = (color and 0xFFFFFF) or (v shl 24) }
    var style = Style.FILL
    var strokeWidth = 0f
    var strokeCap = Cap.BUTT
    var strokeJoin = Join.MITER
    var maskFilter: BlurMaskFilter? = null
    var xfermode: PorterDuffXfermode? = null
    var colorFilter: PorterDuffColorFilter? = null
    var shader: BitmapShader? = null

    internal val sampling: SamplingMode
        get() = FilterMipmap(if (flags and FILTER_BITMAP_FLAG != 0) FilterMode.LINEAR else FilterMode.NEAREST, MipmapMode.NONE)

    internal fun skia() = org.jetbrains.skia.Paint().also { p ->
        p.isAntiAlias = flags and ANTI_ALIAS_FLAG != 0
        p.color = color
        p.mode = style.skia
        p.strokeWidth = strokeWidth
        p.strokeCap = strokeCap.skia
        p.strokeJoin = strokeJoin.skia
        // La misma relación entre radio y sigma que usa Android.
        maskFilter?.let { p.maskFilter = SkMaskFilter.makeBlur(FilterBlurMode.NORMAL, it.radius * 0.57735f + 0.5f, true) }
        xfermode?.let { p.blendMode = it.mode.skia }
        colorFilter?.let { p.colorFilter = SkColorFilter.makeBlend(it.color, it.mode.skia) }
        shader?.let { p.shader = it.bitmap.image().makeShader(FilterTileMode.MIRROR, FilterTileMode.MIRROR, sampling, it.matrix.skia()) }
    }

    companion object {
        const val ANTI_ALIAS_FLAG = 1
        const val FILTER_BITMAP_FLAG = 2
    }
}

/** Dibuja en una imagen o en la pantalla. */
class Canvas private constructor(private val c: org.jetbrains.skia.Canvas, private val onto: Bitmap?) {
    constructor(b: Bitmap) : this(org.jetbrains.skia.Canvas(b.skia), b)
    internal constructor(screen: org.jetbrains.skia.Canvas) : this(screen, null)

    fun save(): Int = c.saveCount.also { c.save() }
    fun restore() { c.restore() }
    fun restoreToCount(n: Int) { c.restoreToCount(n) }
    fun saveLayer(r: RectF?, p: Paint?): Int {
        val n = c.saveCount
        val paint = p?.skia()
        if (r == null) c.saveLayer(null as org.jetbrains.skia.Rect?, paint) else c.saveLayer(r.skia(), paint)
        return n
    }

    fun translate(x: Float, y: Float) { c.translate(x, y) }
    fun scale(x: Float, y: Float) { c.scale(x, y) }
    fun clipRect(r: RectF): Boolean { c.clipRect(r.skia()); return true }
    fun clipRect(l: Int, t: Int, r: Int, b: Int): Boolean = clipRect(RectF(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()))

    private inline fun draw(p: Paint?, work: (org.jetbrains.skia.Paint) -> Unit) {
        onto?.touch()
        (p?.skia() ?: org.jetbrains.skia.Paint()).use(work)
    }

    fun drawColor(color: Int) {
        onto?.touch()
        c.drawPaint(org.jetbrains.skia.Paint().also { it.color = color })
    }

    fun drawPaint(p: Paint) = draw(p) { c.drawPaint(it) }
    fun drawCircle(x: Float, y: Float, r: Float, p: Paint) = draw(p) { c.drawCircle(x, y, r, it) }
    fun drawPath(path: Path, p: Paint) = draw(p) { c.drawPath(path.skia, it) }

    fun drawBitmap(b: Bitmap, x: Float, y: Float, p: Paint?) =
        place(b, org.jetbrains.skia.Rect.makeWH(b.width.toFloat(), b.height.toFloat()), org.jetbrains.skia.Rect.makeXYWH(x, y, b.width.toFloat(), b.height.toFloat()), p)

    fun drawBitmap(b: Bitmap, m: Matrix, p: Paint?) {
        c.save()
        c.concat(m.skia())
        drawBitmap(b, 0f, 0f, p)
        c.restore()
    }

    fun drawBitmap(b: Bitmap, from: Rect?, to: RectF, p: Paint?) = place(
        b, if (from == null) org.jetbrains.skia.Rect.makeWH(b.width.toFloat(), b.height.toFloat())
        else org.jetbrains.skia.Rect.makeLTRB(from.left.toFloat(), from.top.toFloat(), from.right.toFloat(), from.bottom.toFloat()), to.skia(), p,
    )

    fun drawBitmap(b: Bitmap, from: Rect?, to: Rect, p: Paint?) =
        drawBitmap(b, from, RectF(to.left.toFloat(), to.top.toFloat(), to.right.toFloat(), to.bottom.toFloat()), p)

    private fun place(b: Bitmap, from: org.jetbrains.skia.Rect, to: org.jetbrains.skia.Rect, p: Paint?) =
        draw(p) { c.drawImageRect(b.image(), from, to, (p ?: PLAIN).sampling, it, true) }

    private companion object {
        val PLAIN = Paint()
    }
}
