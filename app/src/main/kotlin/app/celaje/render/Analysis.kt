package app.celaje.render

import android.graphics.Bitmap
import kotlin.math.max

/**
 * Datos de baja frecuencia de una foto que el shader necesita y que no dependen de los ajustes:
 * tono base local, velo atmosférico y versiones suavizadas. Se calculan una vez por foto.
 */
class Analysis(
    val w: Int,
    val h: Int,
    /** RGBA: a, b del filtro guiado, velo y luminancia suavizada. */
    val maps: FloatArray,
    val air: FloatArray,
    val softW: Int,
    val softH: Int,
    val soft: Bitmap,
    val stats: Stats,
) {
    /** Resumen de la foto para el ajuste automático. */
    class Stats(
        val p01: Float, val p10: Float, val p50: Float, val p90: Float, val p99: Float,
        val mean: Float, val r: Float, val g: Float, val b: Float, val chroma: Float, val haze: Float,
    )

    companion object {
        private const val SIDE = 1024

        fun of(photo: Bitmap): Analysis {
            val s = minOf(1f, SIDE.toFloat() / max(photo.width, photo.height))
            val w = max((photo.width * s).toInt(), 8)
            val h = max((photo.height * s).toInt(), 8)
            val small = photo.downscale(w, h)
            val px = IntArray(w * h)
            small.getPixels(px, 0, w, 0, 0, w, h)
            val r = Plane(w, h)
            val g = Plane(w, h)
            val b = Plane(w, h)
            val lum = Plane(w, h)
            for (i in px.indices) {
                val c = px[i]
                r.d[i] = Filters.linear(c shr 16 and 255)
                g.d[i] = Filters.linear(c shr 8 and 255)
                b.d[i] = Filters.linear(c and 255)
                lum.d[i] = Filters.linearToSrgb(0.2126f * r.d[i] + 0.7152f * g.d[i] + 0.0722f * b.d[i])
            }
            val side = max(w, h)
            val (ga, gb) = Filters.guided(lum, lum, max(side / 40, 2), 0.012f)
            val smooth = Filters.gauss(lum, side * 0.0035f)

            // Velo: canal oscuro local y color del aire en las zonas más veladas.
            val patch = max(side / 70, 1)
            val dark = Filters.extreme(Plane(w, h, FloatArray(w * h) { minOf(r.d[it], g.d[it], b.d[it]) }), patch, false)
            val cut = Filters.percentile(dark.d, 0.999f)
            val air = FloatArray(3)
            var n = 0
            for (i in dark.d.indices) if (dark.d[i] >= cut) {
                air[0] += r.d[i]; air[1] += g.d[i]; air[2] += b.d[i]; n++
            }
            for (k in 0..2) air[k] = max(air[k] / max(n, 1), 0.35f)
            val veil = Filters.extreme(
                Plane(w, h, FloatArray(w * h) { minOf(r.d[it] / air[0], g.d[it] / air[1], b.d[it] / air[2]) }),
                patch, false,
            )
            val (ha, hb) = Filters.guided(lum, veil, max(side / 25, 2), 0.001f)

            val maps = FloatArray(w * h * 4)
            var haze = 0f
            for (i in 0 until w * h) {
                val t = (ha.d[i] * lum.d[i] + hb.d[i]).coerceIn(0f, 1f)
                haze += t
                maps[i * 4] = ga.d[i]
                maps[i * 4 + 1] = gb.d[i]
                maps[i * 4 + 2] = t
                maps[i * 4 + 3] = smooth.d[i]
            }

            val sw = max(w / 2, 4)
            val sh = max(h / 2, 4)
            val sigma = max(sw, sh) * 0.022f
            val sr = Filters.gauss(r.resize(sw, sh), sigma)
            val sg = Filters.gauss(g.resize(sw, sh), sigma)
            val sb = Filters.gauss(b.resize(sw, sh), sigma)
            fun enc(v: Float) = (Filters.linearToSrgb(v) * 255f + 0.5f).toInt().coerceIn(0, 255)
            val softPx = IntArray(sw * sh) { (255 shl 24) or (enc(sr.d[it]) shl 16) or (enc(sg.d[it]) shl 8) or enc(sb.d[it]) }

            val chroma = px.indices.sumOf {
                val c = px[it]
                val a = c shr 16 and 255
                val e = c shr 8 and 255
                val f = c and 255
                (maxOf(a, e, f) - minOf(a, e, f)).toDouble()
            }.toFloat() / px.size / 255f
            val sorted = lum.d.copyOf().also { it.sort() }
            fun q(p: Float) = sorted[((sorted.size - 1) * p).toInt()]
            val stats = Stats(
                q(0.01f), q(0.1f), q(0.5f), q(0.9f), q(0.99f), lum.mean(),
                r.mean(), g.mean(), b.mean(), chroma, haze / (w * h),
            )
            return Analysis(w, h, maps, air, sw, sh, Bitmap.createBitmap(softPx, sw, sh, Bitmap.Config.ARGB_8888), stats)
        }
    }
}

/** Reduce por mitades para no perder detalle ni generar dientes. */
fun Bitmap.downscale(w: Int, h: Int): Bitmap {
    var cur = this
    while (cur.width / 2 >= w && cur.height / 2 >= h) {
        val next = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
        if (cur !== this) cur.recycle()
        cur = next
    }
    if (cur.width == w && cur.height == h) return cur
    val out = Bitmap.createScaledBitmap(cur, w, h, true)
    if (cur !== this && out !== cur) cur.recycle()
    return out
}
