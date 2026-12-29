package app.celaje.render

import android.graphics.Bitmap
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.stream.IntStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Un cambio de luz para toda la foto, medido a baja resolución. Cada color pasa primero por [mix], una mezcla
 * de canales igual en toda la foto (3 filas de R, G, B y constante), y después cada canal pasa a ser
 * a * valor + b según el lugar. Se aplica sobre los píxeles de la foto, así que no le quita detalle.
 */
class Relight(val mix: FloatArray, val a: Array<Plane>, val b: Array<Plane>) {
    private val w get() = a[0].w
    private val h get() = a[0].h

    /** Lo aplica a una imagen de toda la foto, de cualquier tamaño. */
    fun apply(out: Bitmap, opacity: Float = 1f) {
        val parts = min(max(out.height / 64, 1), Runtime.getRuntime().availableProcessors().coerceIn(1, 6))
        IntStream.range(0, parts).parallel().forEach { rows(out, out.height * it / parts, out.height * (it + 1) / parts, opacity) }
    }

    private fun rows(out: Bitmap, from: Int, to: Int, opacity: Float) {
        val px = IntArray(out.width)
        val at = FloatArray(out.width) { ((it + 0.5f) * w / out.width - 0.5f).coerceIn(0f, w - 1.001f) }
        val ka = Array(3) { FloatArray(w) }
        val kb = Array(3) { FloatArray(w) }
        for (y in from until to) {
            out.getPixels(px, 0, out.width, 0, y, out.width, 1)
            val v = ((y + 0.5f) * h / out.height - 0.5f).coerceIn(0f, h - 1.001f)
            val top = v.toInt() * w
            val fy = v % 1f
            for (n in 0..2) for (x in 0 until w) {
                ka[n][x] = a[n].d[top + x] * (1 - fy) + a[n].d[top + w + x] * fy
                kb[n][x] = b[n].d[top + x] * (1 - fy) + b[n].d[top + w + x] * fy
            }
            for (x in px.indices) {
                val i = at[x].toInt()
                val fx = at[x] - i
                val c = px[x]
                val red = (c shr 16 and 255).toFloat()
                val green = (c shr 8 and 255).toFloat()
                val blue = (c and 255).toFloat()
                var made = c and (255 shl 24)
                for (n in 0..2) {
                    val m = n * 4
                    val mixed = mix[m] * red + mix[m + 1] * green + mix[m + 2] * blue + mix[m + 3]
                    val lit = (ka[n][i] * (1 - fx) + ka[n][i + 1] * fx) * mixed + kb[n][i] * (1 - fx) + kb[n][i + 1] * fx
                    val old = if (n == 0) red else if (n == 1) green else blue
                    val value = old + (lit.coerceIn(0f, 255f) - old) * opacity
                    made = made or ((value + 0.5f).toInt() shl (16 - 8 * n))
                }
                px[x] = made
            }
            out.setPixels(px, 0, out.width, 0, y, out.width, 1)
        }
    }

    fun save(f: File) = DataOutputStream(DeflaterOutputStream(f.outputStream()).buffered()).use { s ->
        s.writeInt(w)
        s.writeInt(h)
        mix.forEach(s::writeFloat)
        for (p in a) p.d.forEach { s.writeShort((it * A).toInt().coerceIn(-32768, 32767)) }
        for (p in b) p.d.forEach { s.writeShort((it * B).toInt().coerceIn(-32768, 32767)) }
    }

    companion object {
        private const val A = 4096f
        private const val B = 32f
        val SAME = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f)

        fun load(f: File): Relight? = runCatching {
            DataInputStream(InflaterInputStream(f.inputStream()).buffered()).use { s ->
                val w = s.readInt()
                val h = s.readInt()
                val mix = FloatArray(12) { s.readFloat() }
                fun planes(k: Float) = Array(3) { Plane(w, h, FloatArray(w * h) { s.readShort() / k }) }
                Relight(mix, planes(A), planes(B))
            }
        }.getOrNull()
    }
}
