package app.celaje.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.Stroke
import app.celaje.render.MaskRaster
import app.celaje.render.downscale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Prepara la foto para el modelo de imagen e integra el resultado en la original. */
object RegionEdit {
    private const val SEND = 1536

    /** Edita la foto completa. El resultado conserva la proporción exacta de la original. */
    fun whole(photo: Bitmap, call: (Bitmap) -> Bitmap): Bitmap {
        val k = min(1f, SEND.toFloat() / max(photo.width, photo.height))
        val small = photo.downscale((photo.width * k).toInt().coerceAtLeast(1), (photo.height * k).toInt().coerceAtLeast(1))
        val (padded, inner) = pad(small)
        val result = call(padded)
        val cut = unpad(result, inner, padded.width, padded.height)
        val scale = max(cut.width, cut.height).toFloat() / max(photo.width, photo.height)
        return Bitmap.createScaledBitmap(
            cut, max((photo.width * scale).roundToInt(), 1), max((photo.height * scale).roundToInt(), 1), true,
        )
    }

    /** Cambia solo la zona pintada; el resto de los píxeles queda intacto. */
    fun region(photo: Bitmap, strokes: List<Stroke>, call: (Bitmap, Bitmap) -> Bitmap): Bitmap {
        val raster = MaskRaster(photo.width.toFloat() / photo.height)
        raster.update(Mask(0, MaskKind.Brush, "", strokes = strokes), null)
        val n = MaskRaster.SIZE
        var l = n
        var t = n
        var r = 0
        var b = 0
        val alpha = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            val v = raster.buf.get((y * n + x) * 2).toInt() and 255
            alpha[y * n + x] = v shl 24 or 0xFFFFFF
            if (v > 8) {
                l = min(l, x); r = max(r, x + 1); t = min(t, y); b = max(b, y + 1)
            }
        }
        if (r <= l || b <= t) throw AiException("Pinta primero la zona que quieres cambiar.")
        val mask = Bitmap.createBitmap(alpha, n, n, Bitmap.Config.ARGB_8888)

        // Ventana con contexto alrededor de la zona, para que el modelo entienda la escena.
        val short = min(photo.width, photo.height)
        val w = photo.width / n.toFloat()
        val h = photo.height / n.toFloat()
        val grow = max(max((r - l) * w, (b - t) * h) * 0.6f, short * 0.18f)
        val win = Rect(
            (l * w - grow).toInt().coerceAtLeast(0), (t * h - grow).toInt().coerceAtLeast(0),
            (r * w + grow).toInt().coerceAtMost(photo.width), (b * h + grow).toInt().coerceAtMost(photo.height),
        )
        val k = min(1f, SEND.toFloat() / max(win.width(), win.height()))
        val sw = max((win.width() * k).toInt(), 1)
        val sh = max((win.height() * k).toInt(), 1)
        val crop = Bitmap.createBitmap(photo, win.left, win.top, win.width(), win.height()).downscale(sw, sh)
        val maskWin = Rect((win.left / w).toInt(), (win.top / h).toInt(), (win.right / w).toInt(), (win.bottom / h).toInt())
        val marked = crop.copy(Bitmap.Config.ARGB_8888, true)
        val tint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = android.graphics.PorterDuffColorFilter(0xFFFF2020.toInt(), android.graphics.PorterDuff.Mode.SRC_IN)
        }
        Canvas(marked).drawBitmap(mask, maskWin, Rect(0, 0, sw, sh), tint)

        val (padded, inner) = pad(crop)
        val (paddedMark, _) = pad(marked)
        val cut = unpad(call(padded, paddedMark), inner, padded.width, padded.height)

        // Compone el resultado con el borde difuminado de la zona pintada.
        val out = photo.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val dst = Rect(win)
        val layer = canvas.saveLayer(android.graphics.RectF(dst), null)
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(cut, null, dst, smooth)
        smooth.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        canvas.drawBitmap(mask, null, Rect(0, 0, photo.width, photo.height), smooth)
        canvas.restoreToCount(layer)
        return out
    }

    /** Extiende los bordes hasta la proporción admitida más cercana. Devuelve también la zona útil. */
    private fun pad(b: Bitmap): Pair<Bitmap, Rect> {
        val (rw, rh) = OpenRouter.nearestRatio(b.width.toFloat() / b.height).split(':').map(String::toFloat)
        val ratio = rw / rh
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
}
