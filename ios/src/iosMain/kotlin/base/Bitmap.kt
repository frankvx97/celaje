@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package android.graphics

import app.celaje.base.Pressure
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.get
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.plus
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.use
import platform.posix.memcpy
import platform.posix.memset

/** Imagen RGBA de 8 bits con la transparencia ya multiplicada, como en Android, sobre un mapa de bits de Skia. */
class Bitmap internal constructor(internal val skia: org.jetbrains.skia.Bitmap, val isMutable: Boolean) {
    enum class Config { ARGB_8888 }
    enum class CompressFormat { JPEG, PNG }

    val width = skia.width
    val height = skia.height
    val config get() = Config.ARGB_8888
    val byteCount get() = width * height * 4
    val allocationByteCount get() = byteCount
    var isRecycled = false
        private set

    /** Los píxeles, por filas y sin relleno entre ellas. */
    internal val data: CPointer<UByteVar>
        get() {
            check(!isRecycled) { "La imagen ya se liberó" }
            return interpretCPointer(skia.peekPixels()!!.addr)!!
        }

    /** La misma imagen lista para dibujarla en otra. Se guarda hasta que cambien los píxeles. */
    private var drawn: Image? = null
    internal fun image(): Image = drawn ?: Image.makeFromBitmap(skia).also { drawn = it }

    /** Los píxeles cambiaron. */
    internal fun touch() {
        drawn?.close()
        drawn = null
    }

    fun recycle() {
        if (isRecycled) return
        touch()
        isRecycled = true
        skia.close()
    }

    fun getPixels(out: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        val src = data
        for (r in 0 until h) {
            var i = ((y + r) * width + x) * 4
            var o = offset + r * stride
            for (c in 0 until w) {
                val a = src[i + 3].toInt()
                val red = src[i].toInt()
                val green = src[i + 1].toInt()
                val blue = src[i + 2].toInt()
                out[o++] = when (a) {
                    255 -> (255 shl 24) or (red shl 16) or (green shl 8) or blue
                    0 -> 0
                    else -> {
                        fun un(v: Int) = minOf((v * 255 + a / 2) / a, 255)
                        (a shl 24) or (un(red) shl 16) or (un(green) shl 8) or un(blue)
                    }
                }
                i += 4
            }
        }
    }

    fun getPixel(x: Int, y: Int) = IntArray(1).also { getPixels(it, 0, 1, x, y, 1, 1) }[0]

    fun setPixels(px: IntArray, offset: Int, stride: Int, x: Int, y: Int, w: Int, h: Int) {
        touch()
        val dst = data
        for (r in 0 until h) {
            var i = ((y + r) * width + x) * 4
            var o = offset + r * stride
            for (c in 0 until w) {
                val p = px[o++]
                val a = p ushr 24
                if (a == 255) {
                    dst[i] = (p shr 16).toUByte()
                    dst[i + 1] = (p shr 8).toUByte()
                    dst[i + 2] = p.toUByte()
                } else {
                    dst[i] = times(p shr 16 and 255, a)
                    dst[i + 1] = times(p shr 8 and 255, a)
                    dst[i + 2] = times(p and 255, a)
                }
                dst[i + 3] = a.toUByte()
                i += 4
            }
        }
    }

    private fun times(v: Int, a: Int): UByte = ((v * a + 127) / 255).toUByte()

    fun copyPixelsFromBuffer(b: ByteBuffer) {
        touch()
        memcpy(data, b.ptr, byteCount.toULong())
    }

    fun eraseColor(c: Int) {
        touch()
        skia.erase(c)
    }

    fun copy(config: Config, mutable: Boolean): Bitmap =
        Bitmap(blank(width, height), mutable).also { memcpy(it.data, data, byteCount.toULong()) }

    fun compress(format: CompressFormat, quality: Int, out: OutputStream): Boolean {
        val d = image().encodeToData(if (format == CompressFormat.PNG) EncodedImageFormat.PNG else EncodedImageFormat.JPEG, quality) ?: return false
        d.use { out.write(it.bytes) }
        return true
    }

    companion object {
        private fun blank(w: Int, h: Int) = org.jetbrains.skia.Bitmap().apply {
            require(w > 0 && h > 0) { "Tamaño inválido: $w x $h" }
            if (!allocPixels(ImageInfo(w, h, ColorType.RGBA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB), w * 4)) throw OutOfMemoryError("$w x $h")
            Pressure.took(w * h * 4L)
        }

        fun createBitmap(w: Int, h: Int, c: Config) = Bitmap(blank(w, h), true).also { memset(it.data, 0, it.byteCount.toULong()) }

        fun createBitmap(px: IntArray, w: Int, h: Int, c: Config) = Bitmap(blank(w, h), false).also { it.setPixels(px, 0, w, 0, 0, w, h) }

        fun createBitmap(s: Bitmap, x: Int, y: Int, w: Int, h: Int): Bitmap {
            if (x == 0 && y == 0 && w == s.width && h == s.height && !s.isMutable) return s
            require(x >= 0 && y >= 0 && x + w <= s.width && y + h <= s.height) { "Recorte fuera de la imagen" }
            val out = Bitmap(blank(w, h), true)
            val from = s.data
            val to = out.data
            for (r in 0 until h) memcpy(to + r * w * 4L, from + ((y + r).toLong() * s.width + x) * 4L, (w * 4).toULong())
            return out
        }

        fun createScaledBitmap(s: Bitmap, w: Int, h: Int, filter: Boolean): Bitmap {
            if (w == s.width && h == s.height && !s.isMutable) return s
            val out = createBitmap(w, h, Config.ARGB_8888)
            Canvas(out).drawBitmap(s, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(if (filter) Paint.FILTER_BITMAP_FLAG else 0))
            return out
        }

        internal fun of(i: Image): Bitmap {
            val out = Bitmap(blank(i.width, i.height), false)
            org.jetbrains.skia.Canvas(out.skia).use { it.drawImage(i, 0f, 0f) }
            return out
        }
    }
}

object BitmapFactory {
    fun decodeByteArray(b: ByteArray, offset: Int, length: Int): Bitmap? =
        runCatching { Image.makeFromEncoded(if (offset == 0 && length == b.size) b else b.copyOfRange(offset, offset + length)).use(Bitmap::of) }.getOrNull()

    fun decodeFile(path: String): Bitmap? = runCatching { java.io.File(path).readBytes() }.getOrNull()?.let { decodeByteArray(it, 0, it.size) }

    fun decodeStream(s: InputStream): Bitmap? = s.readBytes().let { decodeByteArray(it, 0, it.size) }
}
