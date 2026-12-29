package app.celaje.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.LruCache
import app.celaje.model.Edit
import app.celaje.model.Layer
import app.celaje.model.Pt
import app.celaje.model.Stroke
import java.io.File
import kotlin.math.hypot
import kotlin.math.max

/** Compone parches y capas generadas sobre la foto, en el orden en que se hicieron. */
object Layers {
    private const val TILE = 1024
    /** Entre 40 y 64 MB, según la memoria del teléfono. */
    private val cache = object : LruCache<String, Bitmap>(Device.limits.previewSide shl 14) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Devuelve la misma foto si no hay nada que aplicar; si no, una copia. */
    fun apply(photo: Bitmap, e: Edit, dir: File): Bitmap {
        val layers = e.layers.filter { it.visible && it.opacity > 0f }
        if (layers.isEmpty() && e.heals.isEmpty()) return photo
        val out = photo.copy(Bitmap.Config.ARGB_8888, true)
        var done = 0
        for (l in layers) {
            val upTo = l.heals.coerceIn(done, e.heals.size)
            Healer.applyInPlace(out, e.heals.subList(done, upTo))
            done = upTo
            draw(out, l, dir)
        }
        Healer.applyInPlace(out, e.heals.subList(done, e.heals.size))
        return out
    }

    private val lights = LruCache<String, Relight>(4)

    private fun light(dir: File, name: String): Relight? {
        val f = File(dir, name)
        return lights[f.path] ?: Relight.load(f)?.also { lights.put(f.path, it) }
    }

    private fun file(dir: File, name: String): Bitmap? {
        val path = File(dir, name).path
        return cache[path] ?: BitmapFactory.decodeFile(path)?.also { cache.put(path, it) }
    }

    private fun draw(out: Bitmap, l: Layer, dir: File) {
        val image = file(dir, l.image) ?: return
        val raw = file(dir, l.mask) ?: return
        if (l.light.isNotEmpty()) light(dir, l.light)?.apply(out, l.opacity)
        val mask = if (l.strokes.isEmpty()) raw else retouch(raw, l, out.width.toFloat() / out.height)
        val box = RectF(l.l * out.width, l.t * out.height, l.r * out.width, l.b * out.height)
        val canvas = Canvas(out)
        fun place(b: Bitmap) = Matrix().apply { setRectToRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), box, Matrix.ScaleToFit.FILL) }
        val onPhoto = place(image)
        val onMask = place(mask)
        val group = Paint().apply { alpha = (l.opacity * 255f + 0.5f).toInt().coerceIn(0, 255) }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val cut = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        // Por bloques, para no reservar una segunda copia de una foto enorme.
        var y = box.top.toInt()
        while (y < box.bottom) {
            var x = box.left.toInt()
            while (x < box.right) {
                val tile = RectF(x.toFloat(), y.toFloat(), (x + TILE).toFloat(), (y + TILE).toFloat())
                val n = canvas.save()
                canvas.clipRect(tile)
                canvas.saveLayer(tile, group)
                canvas.drawBitmap(image, onPhoto, paint)
                canvas.drawBitmap(mask, onMask, cut)
                canvas.restoreToCount(n)
                x += TILE
            }
            y += TILE
        }
    }

    /** Máscara de una capa, con sus retoques, colocada en una imagen de toda la foto de [w] x [h]. */
    fun mask(l: Layer, dir: File, w: Int, h: Int): Bitmap? {
        val raw = file(dir, l.mask) ?: return null
        val b = if (l.strokes.isEmpty()) raw else retouch(raw, l, w.toFloat() / h)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawBitmap(b, null, RectF(l.l * w, l.t * h, l.r * w, l.b * h), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    private fun retouch(raw: Bitmap, l: Layer, aspect: Float): Bitmap {
        val k = max(1f, 1024f / max(raw.width, raw.height))
        val b = Bitmap.createScaledBitmap(raw, (raw.width * k).toInt(), (raw.height * k).toInt(), true).copy(Bitmap.Config.ARGB_8888, true)
        paint(Canvas(b), l.strokes, RectF(l.l, l.t, l.r, l.b), b.width.toFloat(), b.height.toFloat(), aspect)
        return b
    }

    /**
     * Pinta trazos en el canal alfa. [view] es la parte de la foto (de 0 a 1) que ocupa el lienzo de
     * [w] x [h] y [aspect] es ancho entre alto de la foto completa.
     */
    fun paint(c: Canvas, strokes: List<Stroke>, view: RectF, w: Float, h: Float, aspect: Float) {
        val kx = w / view.width()
        val ky = h / view.height()
        // El radio es fracción del lado largo de la foto.
        val side = if (aspect >= 1f) kx else ky
        for (s in strokes) {
            if (s.pts.isEmpty()) continue
            val r = s.radius * side
            val soft = r * (1f - s.hardness.coerceIn(0f, 0.98f)) * 0.5f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                alpha = (s.opacity * 255f + 0.5f).toInt().coerceIn(0, 255)
                style = if (s.fill) Paint.Style.FILL else Paint.Style.STROKE
                strokeWidth = max(2f * (r - soft), 1f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                if (soft > 0.6f && !s.fill) maskFilter = BlurMaskFilter(soft, BlurMaskFilter.Blur.NORMAL)
                if (s.erase) xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
            }
            fun place(q: Pt) = PointF((q.x - view.left) * kx, (q.y - view.top) * ky)
            if (s.press.isNotEmpty() && !s.fill) {
                pressed(c, s, s.pts.map(::place), side)
                continue
            }
            val path = Path()
            s.pts.forEachIndexed { i, q -> place(q).let { if (i == 0) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) } }
            if (s.fill) path.close() else if (s.pts.size == 1) path.rLineTo(0.01f, 0f)
            c.drawPath(path, p)
        }
    }

    /**
     * Trazo que cambia de grosor. Su difuminado se afina junto con él, así que en lugar de desenfocar se apilan
     * contornos cada vez más angostos y más opacos, con la misma caída que en MaskRaster.
     */
    private fun pressed(c: Canvas, s: Stroke, pts: List<PointF>, side: Float) {
        val hard = s.hardness.coerceIn(0f, 0.98f)
        val whole = Paint().apply {
            alpha = (s.opacity * 255f + 0.5f).toInt().coerceIn(0, 255)
            if (s.erase) xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        c.saveLayer(null, whole)
        for (k in 1..RINGS) {
            val t = 1f - (1f - hard) * k / RINGS
            ring.alpha = ((1f - Filters.smoothstep(hard, 1f, t)) * 255f + 0.5f).toInt()
            c.drawPath(ribbon(pts) { max(s.radiusAt(it) * side * t, 0.5f) }, ring)
        }
        c.restore()
    }

    private const val RINGS = 24

    /** Contorno de un trazo que cambia de grosor: un círculo en cada punto y un tramo recto entre cada par. */
    fun ribbon(pts: List<PointF>, radius: (Int) -> Float): Path {
        val path = Path()
        for (i in pts.indices) {
            val b = pts[i]
            val rb = radius(i)
            path.addCircle(b.x, b.y, rb, Path.Direction.CW)
            val a = pts.getOrNull(i - 1) ?: continue
            val ra = radius(i - 1)
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len < 1e-3f) continue
            val nx = (b.y - a.y) / len
            val ny = (a.x - b.x) / len
            // Siempre en el mismo sentido que los círculos, para que al encimarse no se abran huecos.
            path.moveTo(a.x + nx * ra, a.y + ny * ra)
            path.lineTo(b.x + nx * rb, b.y + ny * rb)
            path.lineTo(b.x - nx * rb, b.y - ny * rb)
            path.lineTo(a.x - nx * ra, a.y - ny * ra)
            path.close()
        }
        return path
    }
}
