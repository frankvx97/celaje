@file:Suppress("PackageDirectoryMismatch", "unused")
package android.graphics

import java.nio.ByteBuffer
import kotlinx.cinterop.*

/** Imagen ARGB en memoria, con lo que piden Analysis y PhotoRenderer. */
class Bitmap(val width: Int, val height: Int, val px: IntArray) {
    enum class Config { ARGB_8888 }

    fun recycle() {}
    fun getPixels(out: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        for (r in 0 until h) px.copyInto(out, offset + r * stride, (y + r) * width + x, (y + r) * width + x + w)
    }
    fun copyPixelsFromBuffer(b: ByteBuffer) {
        for (i in px.indices) {
            fun c(k: Int) = b[i * 4 + k].toInt() and 255
            px[i] = (c(3) shl 24) or (c(0) shl 16) or (c(1) shl 8) or c(2)
        }
    }
    fun rgba() = ByteArray(px.size * 4).also { o ->
        px.forEachIndexed { i, c ->
            o[i * 4] = (c shr 16).toByte(); o[i * 4 + 1] = (c shr 8).toByte(); o[i * 4 + 2] = c.toByte(); o[i * 4 + 3] = (c ushr 24).toByte()
        }
    }

    companion object {
        fun createBitmap(w: Int, h: Int, c: Config) = Bitmap(w, h, IntArray(w * h))
        fun createBitmap(px: IntArray, w: Int, h: Int, c: Config) = Bitmap(w, h, px)
        fun createScaledBitmap(s: Bitmap, w: Int, h: Int, filter: Boolean): Bitmap {
            val out = IntArray(w * h)
            for (y in 0 until h) {
                val sy = ((y + 0.5f) * s.height / h - 0.5f).coerceIn(0f, s.height - 1f)
                val y0 = sy.toInt(); val y1 = minOf(y0 + 1, s.height - 1); val fy = sy - y0
                for (x in 0 until w) {
                    val sx = ((x + 0.5f) * s.width / w - 0.5f).coerceIn(0f, s.width - 1f)
                    val x0 = sx.toInt(); val x1 = minOf(x0 + 1, s.width - 1); val fx = sx - x0
                    var v = 0
                    for (k in intArrayOf(24, 16, 8, 0)) {
                        fun p(a: Int, b: Int) = (s.px[b * s.width + a] ushr k and 255).toFloat()
                        val t = (p(x0, y0) * (1 - fx) + p(x1, y0) * fx) * (1 - fy) + (p(x0, y1) * (1 - fx) + p(x1, y1) * fx) * fy
                        v = v or ((t + 0.5f).toInt() shl k)
                    }
                    out[y * w + x] = v
                }
            }
            return Bitmap(w, h, out)
        }
    }
}
