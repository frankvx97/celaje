package app.celaje.render

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/** Guarda una máscara como texto corto, para que viaje dentro de la edición sin archivos aparte. */
object AreaCodec {
    private const val STEP = 5

    fun encode(p: Plane): String {
        val raw = ByteArray(4 + p.d.size)
        raw[0] = (p.w shr 8).toByte()
        raw[1] = p.w.toByte()
        raw[2] = (p.h shr 8).toByte()
        raw[3] = p.h.toByte()
        // Cada píxel se guarda como diferencia con el de arriba: casi todo queda en cero.
        for (i in p.d.indices) raw[4 + i] = (level(p, i) - if (i >= p.w) level(p, i - p.w) else 0).toByte()
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out, Deflater(9)).use { it.write(raw) }
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    private fun level(p: Plane, i: Int) = (p.d[i].coerceIn(0f, 1f) * 255f / STEP + 0.5f).toInt()

    /** Null si el texto está dañado. */
    fun decode(s: String): Plane? = runCatching {
        val raw = InflaterInputStream(Base64.getDecoder().decode(s).inputStream()).use { it.readBytes() }
        val w = (raw[0].toInt() and 255 shl 8) or (raw[1].toInt() and 255)
        val h = (raw[2].toInt() and 255 shl 8) or (raw[3].toInt() and 255)
        val v = IntArray(w * h)
        for (i in v.indices) v[i] = raw[4 + i] + if (i >= w) v[i - w] else 0
        Plane(w, h, FloatArray(w * h) { v[it] * STEP / 255f })
    }.getOrNull()
}
