package app.celaje.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import app.celaje.render.Filters
import app.celaje.render.Plane
import app.celaje.render.downscale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Recorta la parte de la foto que hace falta enviar y convierte la respuesta en una capa que encaja en ella. */
object RegionEdit {
    const val SEND = 1536
    private const val MEASURE = 384
    private val COMMON = listOf("1:1", "3:2", "2:3", "4:3", "3:4", "16:9", "9:16")

    /**
     * Lo que se envía a un modelo. [window] es la ventana en píxeles de la foto e [inner] la parte de
     * [photo] que ocupa; difieren cuando hubo que rellenar para llegar a una proporción admitida.
     */
    class Frame(
        val photo: Bitmap, val marked: Bitmap?, val mask: Bitmap?, val ratio: String, val window: Rect, val inner: Rect,
        /** Tamaño de la foto completa. */
        val fullW: Int, val fullH: Int,
    )

    /** Resultado listo para usarse como capa: imagen y máscara de la misma ventana. */
    class Patch(val image: Bitmap, val mask: Bitmap, val window: RectF)

    /** [zone] es una máscara de toda la foto (canal alfa) a cualquier tamaño; null para la foto completa. */
    fun frame(photo: Bitmap, zone: Bitmap?, model: Recommended): Frame {
        val need = if (zone == null) Rect(0, 0, photo.width, photo.height) else context(zone, photo.width, photo.height)
        val ratios = model.info.ratios.ifEmpty { COMMON }
        val (ratio, window) = fit(need, photo.width, photo.height, ratios)
        val k = min(1f, SEND.toFloat() / max(window.width(), window.height()))
        val w = max((window.width() * k).roundToInt(), 1)
        val h = max((window.height() * k).roundToInt(), 1)
        val cut = Bitmap.createBitmap(photo, window.left, window.top, window.width(), window.height())
        // Nunca se comparte la imagen recibida: quien la prestó puede liberarla.
        val crop = cut.downscale(w, h).let { if (it === photo) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        if (crop !== cut && cut !== photo) cut.recycle()
        val (padded, inner) = pad(crop, OpenRouter.ratio(ratio)!!)
        if (zone == null) return Frame(padded, null, null, ratio, window, inner, photo.width, photo.height)
        val src = zoneRect(zone, window, photo.width, photo.height)
        fun over(base: Bitmap, color: Int): Bitmap {
            val tint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }
            Canvas(base).apply {
                save()
                translate(inner.left.toFloat(), inner.top.toFloat())
                scale(inner.width() / src.width(), inner.height() / src.height())
                translate(-src.left, -src.top)
                clipRect(src)
                drawBitmap(zone, 0f, 0f, tint)
                restore()
            }
            return base
        }
        val strict = model.maskProvider != null
        return Frame(
            padded,
            if (!strict && model.info.references >= 2) over(padded.copy(Bitmap.Config.ARGB_8888, true), 0xFFFF2020.toInt()) else null,
            if (strict) over(Bitmap.createBitmap(padded.width, padded.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }, Color.WHITE) else null,
            ratio, window, inner, photo.width, photo.height,
        )
    }

    fun prompt(wish: String, frame: Frame): String {
        val same = "Keep the framing, perspective, scale and everything not mentioned exactly as they are. The result must be " +
            "indistinguishable from a real photograph taken with the same camera, matching light, texture and grain. Match the sharpness " +
            "of the immediate surroundings: whatever you add to an out-of-focus part of the photo must be just as blurred, and areas " +
            "that are blurred now must stay blurred."
        val ask = wish.ifBlank { "remove what is there and fill in the natural background" }
        return when {
            frame.marked != null -> "The first image is the photo to edit. The second image is the same photo with the target area " +
                "tinted red, only to show where to work. Return the first image with this change applied only inside that area, " +
                "with no trace of red. $same Requested change: $ask"
            frame.mask != null -> "Edit only the masked area of this photo. $same Requested change: $ask"
            else -> "Edit this photo. $same Requested change: $ask"
        }
    }

    /**
     * Integra la respuesta: la alinea, iguala su color en el contorno y prepara la máscara. Con [loose]
     * la zona es aproximada y se ciñe a lo que cambió.
     */
    fun patch(zone: Bitmap?, loose: Boolean, frame: Frame, result: Bitmap): Patch {
        val cut = unpad(result, frame.inner, frame.photo.width, frame.photo.height)
        val win = frame.window
        val size = RectF(
            win.left / frame.fullW.toFloat(), win.top / frame.fullH.toFloat(), win.right / frame.fullW.toFloat(), win.bottom / frame.fullH.toFloat(),
        )
        // Nunca más grande que la parte de la foto que cubre.
        val k = min(max(cut.width, cut.height).toFloat() / max(win.width(), win.height()), 1f)
        val w = max((win.width() * k).roundToInt(), 1)
        val h = max((win.height() * k).roundToInt(), 1)
        if (zone == null) {
            val full = Bitmap.createBitmap(MEASURE, max(MEASURE * h / w, 1), Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            return Patch(cut.downscale(w, h), full, size)
        }

        val m = MEASURE.toFloat() / max(w, h)
        val mw = max((w * m).roundToInt(), 8)
        val mh = max((h * m).roundToInt(), 8)
        val inner = Bitmap.createBitmap(frame.photo, frame.inner.left, frame.inner.top, frame.inner.width(), frame.inner.height())
        val before = pixels(inner.downscale(mw, mh))
        val feather = max(mw, mh) / 130f
        val drawn = zonePlane(zone, zoneRect(zone, win, frame.fullW, frame.fullH), mw, mh)
        // Una zona aproximada crece antes de suavizarse, para que el original no se trasluzca en su borde.
        val hard = if (loose) Filters.extreme(drawn, (feather * 1.5f).roundToInt(), true) else drawn
        val soft = Filters.gauss(hard, feather)
        val shift = Blend.align(before, pixels(cut.downscale(mw, mh)), soft)

        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        val base = cut.downscale(w, h)
        Canvas(image).apply {
            // Debajo queda la foto, por si el resultado movido no llega a algún borde.
            drawBitmap(inner, null, Rect(0, 0, w, h), smooth)
            drawBitmap(
                base,
                Matrix().apply {
                    postTranslate(-w * (0.5f + shift.dx), -h * (0.5f + shift.dy))
                    postScale(1f / shift.scale, 1f / shift.scale)
                    postTranslate(w * 0.5f, h * 0.5f)
                },
                smooth,
            )
        }
        val after = pixels(image.downscale(mw, mh))
        val field = Blend.colorField(before, after, soft)
        correct(image, field)
        val mask = if (loose) Blend.tighten(before, after, field, soft) else soft
        return Patch(image, alpha(mask), size)
    }

    /** Suma a la imagen una corrección de color de baja resolución. */
    private fun correct(b: Bitmap, field: Array<Plane>) {
        val row = IntArray(b.width)
        val f = field[0]
        val xs = FloatArray(b.width) { ((it + 0.5f) * f.w / b.width - 0.5f).coerceIn(0f, f.w - 1f) }
        for (y in 0 until b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            val v = ((y + 0.5f) * f.h / b.height - 0.5f).coerceIn(0f, f.h - 1f)
            val y0 = v.toInt()
            val y1 = min(y0 + 1, f.h - 1)
            val fy = v - y0
            for (x in row.indices) {
                val x0 = xs[x].toInt()
                val x1 = min(x0 + 1, f.w - 1)
                val fx = xs[x] - x0
                val c = row[x]
                var out = 255 shl 24
                for (n in 0..2) {
                    val d = field[n].d
                    val add = (d[y0 * f.w + x0] * (1 - fx) + d[y0 * f.w + x1] * fx) * (1 - fy) + (d[y1 * f.w + x0] * (1 - fx) + d[y1 * f.w + x1] * fx) * fy
                    val s = 16 - 8 * n
                    out = out or (((c shr s and 255) + add + 0.5f).toInt().coerceIn(0, 255) shl s)
                }
                row[x] = out
            }
            b.setPixels(row, 0, b.width, 0, y, b.width, 1)
        }
    }

    /** Zona marcada más un margen, para que el modelo entienda la escena. */
    fun context(zone: Bitmap, w: Int, h: Int): Rect {
        val px = IntArray(zone.width * zone.height)
        zone.getPixels(px, 0, zone.width, 0, 0, zone.width, zone.height)
        var l = zone.width
        var t = zone.height
        var r = 0
        var b = 0
        for (i in px.indices) if (px[i] ushr 24 > 20) {
            val x = i % zone.width
            val y = i / zone.width
            l = min(l, x); r = max(r, x + 1); t = min(t, y); b = max(b, y + 1)
        }
        if (r <= l) throw AiException("La zona está vacía. Píntala o rodéala primero.")
        val kx = w / zone.width.toFloat()
        val ky = h / zone.height.toFloat()
        val grow = max(max((r - l) * kx, (b - t) * ky) * 0.4f, min(w, h) * 0.14f)
        return Rect(
            (l * kx - grow).toInt().coerceAtLeast(0), (t * ky - grow).toInt().coerceAtLeast(0),
            (r * kx + grow).toInt().coerceAtMost(w), (b * ky + grow).toInt().coerceAtMost(h),
        )
    }

    /** Amplía la ventana dentro de la foto hasta una proporción admitida; si no cabe, elige la más parecida. */
    fun fit(need: Rect, w: Int, h: Int, ratios: List<String>): Pair<String, Rect> {
        val nw = need.right - need.left
        val nh = need.bottom - need.top
        val best = ratios.mapNotNull { name ->
            val r = OpenRouter.ratio(name)!!
            val ww = max(nw, (nh * r).roundToInt())
            val wh = max(nh, (nw / r).roundToInt())
            if (ww > w || wh > h) null else Triple(name, ww, wh)
        }.minByOrNull { it.second.toLong() * it.third }
        if (best == null) {
            val r = nw / nh.toFloat()
            return ratios.minBy { abs(ln(OpenRouter.ratio(it)!! / r)) } to need
        }
        val l = ((need.left + need.right - best.second) / 2).coerceIn(0, w - best.second)
        val t = ((need.top + need.bottom - best.third) / 2).coerceIn(0, h - best.third)
        return best.first to Rect(l, t, l + best.second, t + best.third)
    }

    private fun zoneRect(zone: Bitmap, window: Rect, w: Int, h: Int): RectF {
        val kx = zone.width / w.toFloat()
        val ky = zone.height / h.toFloat()
        return RectF(window.left * kx, window.top * ky, window.right * kx, window.bottom * ky)
    }

    private fun zonePlane(zone: Bitmap, src: RectF, w: Int, h: Int): Plane {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            scale(w / src.width(), h / src.height())
            translate(-src.left, -src.top)
            drawBitmap(zone, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val p = pixels(b)
        return Plane(w, h, FloatArray(w * h) { (p.px[it] ushr 24) / 255f })
    }

    private fun alpha(p: Plane) = Bitmap.createBitmap(
        IntArray(p.d.size) { ((p.d[it].coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or 0xFFFFFF }, p.w, p.h, Bitmap.Config.ARGB_8888,
    )

    private fun pixels(b: Bitmap) = Blend.Pixels(b.width, b.height, IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) })

    /** Extiende los bordes hasta la proporción pedida. Devuelve también la zona útil. */
    private fun pad(b: Bitmap, ratio: Float): Pair<Bitmap, Rect> {
        val w = max(b.width, (b.height * ratio).roundToInt())
        val h = max(b.height, (b.width / ratio).roundToInt())
        if (w - b.width <= 2 && h - b.height <= 2) return b to Rect(0, 0, b.width, b.height)
        val x = (w - b.width) / 2
        val y = (h - b.height) / 2
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        c.drawBitmap(b, Rect(0, 0, 1, b.height), Rect(0, y, x + 1, y + b.height), p)
        c.drawBitmap(b, Rect(b.width - 1, 0, b.width, b.height), Rect(x + b.width - 1, y, w, y + b.height), p)
        c.drawBitmap(b, Rect(0, 0, b.width, 1), Rect(x, 0, x + b.width, y + 1), p)
        c.drawBitmap(b, Rect(0, b.height - 1, b.width, b.height), Rect(x, y + b.height - 1, x + b.width, h), p)
        c.drawBitmap(b, x.toFloat(), y.toFloat(), null)
        return out to Rect(x, y, x + b.width, y + b.height)
    }

    private fun unpad(b: Bitmap, inner: Rect, w: Int, h: Int): Bitmap {
        val kx = b.width / w.toFloat()
        val ky = b.height / h.toFloat()
        val l = (inner.left * kx).roundToInt()
        val t = (inner.top * ky).roundToInt()
        val cw = (inner.width() * kx).roundToInt().coerceAtMost(b.width - l)
        val ch = (inner.height() * ky).roundToInt().coerceAtMost(b.height - t)
        return Bitmap.createBitmap(b, l, t, max(cw, 1), max(ch, 1))
    }

    /** Recorta [b] con la máscara [m]. */
    fun masked(b: Bitmap, m: Bitmap): Bitmap = b.copy(Bitmap.Config.ARGB_8888, true).also {
        Canvas(it).drawBitmap(m, null, Rect(0, 0, it.width, it.height), Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
    }
}
