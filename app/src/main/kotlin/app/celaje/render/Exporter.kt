package app.celaje.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import app.celaje.model.Edit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Revela una foto a resolución completa por bloques. Bloquea el hilo que la llama. */
object Exporter {
    private const val TILE = 1024

    fun render(
        assets: AssetManager, photo: Bitmap, asked: Edit, ai: AiMaps?, maxSide: Int?,
        disposable: Boolean = false, progress: (Float) -> Unit = {},
    ): Bitmap = OffscreenContext().use {
        // La holgura del shader es solo para la pantalla: lo exportado no debe repetir el borde.
        val edit = asked.copy(crop = Geometry.settle(photo.width, photo.height, asked.crop))
        val healed = Healer.apply(photo, edit.heals)
        val r = PhotoRenderer(assets)
        r.setPhoto(healed, Analysis.of(healed))
        r.setAi(ai)
        r.detailScale = max(1f, max(photo.width, photo.height) / Device.limits.previewSide.toFloat())
        val (w0, h0) = Geometry.outputSize(photo.width, photo.height, edit.crop)
        val k = if (maxSide == null) 1f else min(1f, maxSide / max(w0, h0))
        val w = (w0 * k).roundToInt().coerceAtLeast(1)
        val h = (h0 * k).roundToInt().coerceAtLeast(1)
        // Ya está en la GPU: se libera antes de reservar la salida, que ocupa lo mismo.
        if (healed !== photo) healed.recycle()
        if (disposable) photo.recycle()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        val total = ((w + TILE - 1) / TILE) * ((h + TILE - 1) / TILE)
        var n = 0
        for (y in 0 until h step TILE) for (x in 0 until w step TILE) {
            val tw = min(TILE, w - x)
            val th = min(TILE, h - y)
            // Siempre se dibuja un bloque completo; lo que sobra queda fuera del lienzo.
            val tile = r.snapshot(
                edit, View(x / w.toFloat(), y / h.toFloat(), TILE / w.toFloat(), TILE / h.toFloat()),
                TILE, TILE, w.toFloat(), h.toFloat(),
            )
            canvas.save()
            canvas.clipRect(x, y, x + tw, y + th)
            canvas.drawBitmap(tile, x.toFloat(), y.toFloat(), paint)
            canvas.restore()
            tile.recycle()
            progress(++n / total.toFloat())
        }
        out
    }
}
