package app.celaje.render

import android.graphics.Bitmap
import app.celaje.model.Edit

/** Lo que se dibuja en pantalla en un momento dado. */
data class Frame(
    val edit: Edit,
    /** Posición y tamaño en píxeles del encuadre completo dentro de la vista. */
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val showMask: Long? = null,
    val original: Boolean = false,
    /** Se está moviendo algo que cambia el desenfoque: mientras tanto se calcula con menos detalle. */
    val draft: Boolean = false,
)

/** Colores de la foto revelada, de oscuro a claro. */
class Histogram(val r: FloatArray, val g: FloatArray, val b: FloatArray) {
    companion object {
        const val BINS = 64

        fun of(bmp: Bitmap): Histogram {
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val out = Array(3) { FloatArray(BINS) }
            for (c in px) for (k in 0..2) out[k][(c shr (16 - 8 * k) and 255) * BINS / 256]++
            // Se recorta el pico para que un cielo liso no aplaste el resto.
            val peak = out.maxOf { ch -> ch.sortedDescending()[3] }.coerceAtLeast(1f)
            for (ch in out) for (i in ch.indices) ch[i] = (ch[i] / peak).coerceAtMost(1f)
            return Histogram(out[0], out[1], out[2])
        }
    }
}
