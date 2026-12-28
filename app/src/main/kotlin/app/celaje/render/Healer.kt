package app.celaje.render

import android.graphics.Bitmap
import app.celaje.model.Heal
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** Parches: copia textura de otra zona y ajusta su color al borde del destino. */
object Healer {
    private const val RIM = 28

    /** Aplica los parches en orden sobre una copia de la foto. */
    fun apply(photo: Bitmap, heals: List<Heal>): Bitmap {
        if (heals.isEmpty()) return photo
        val out = photo.copy(Bitmap.Config.ARGB_8888, true)
        for (h in heals) patch(out, h)
        return out
    }

    /** Aplica los parches sobre la misma imagen, que debe ser modificable. */
    fun applyInPlace(photo: Bitmap, heals: List<Heal>) = heals.forEach { patch(photo, it) }

    private fun patch(bmp: Bitmap, h: Heal) {
        val w = bmp.width
        val ht = bmp.height
        val r = (h.radius * max(w, ht)).coerceAtLeast(2f)
        val cx = h.x * w
        val cy = h.y * ht
        val dx = ((h.sx - h.x) * w).roundToInt()
        val dy = ((h.sy - h.y) * ht).roundToInt()
        val x0 = (cx - r).toInt().coerceIn(0, w - 1)
        val x1 = (cx + r + 1).toInt().coerceIn(0, w - 1)
        val y0 = (cy - r).toInt().coerceIn(0, ht - 1)
        val y1 = (cy + r + 1).toInt().coerceIn(0, ht - 1)
        val pw = x1 - x0 + 1
        val ph = y1 - y0 + 1
        if (pw <= 0 || ph <= 0) return
        val dst = IntArray(pw * ph)
        bmp.getPixels(dst, 0, pw, x0, y0, pw, ph)
        val sx0 = (x0 + dx).coerceIn(0, max(w - pw, 0))
        val sy0 = (y0 + dy).coerceIn(0, max(ht - ph, 0))
        val src = IntArray(pw * ph)
        bmp.getPixels(src, 0, pw, sx0, sy0, pw, ph)

        // Diferencia de color a lo largo del borde, promediada en un pequeño entorno.
        val rim = Array(RIM) { FloatArray(5) }
        for (i in 0 until RIM) {
            val a = 2 * PI * i / RIM
            val bx = cx + cos(a).toFloat() * r
            val by = cy + sin(a).toFloat() * r
            rim[i][0] = bx
            rim[i][1] = by
            val n = max((r / 10).toInt(), 1)
            var c = 0
            for (yy in -n..n) for (xx in -n..n) {
                val px = (bx + xx).toInt() - x0
                val py = (by + yy).toInt() - y0
                if (px !in 0 until pw || py !in 0 until ph) continue
                val d = dst[py * pw + px]
                val s = src[py * pw + px]
                for (k in 0..2) rim[i][2 + k] += ((d shr (16 - 8 * k) and 255) - (s shr (16 - 8 * k) and 255)).toFloat()
                c++
            }
            if (c > 0) for (k in 0..2) rim[i][2 + k] /= c.toFloat()
        }
        val soft = max(r * 0.22f, 1f)
        for (y in 0 until ph) for (x in 0 until pw) {
            val fx = x + x0 + 0.5f
            val fy = y + y0 + 0.5f
            val dist = hypot(fx - cx, fy - cy)
            if (dist >= r) continue
            val i = y * pw + x
            var ar = 0f
            var ag = 0f
            var ab = 0f
            if (!h.clone) {
                var ws = 0f
                for (q in rim) {
                    val ddx = q[0] - fx
                    val ddy = q[1] - fy
                    val wt = 1f / (ddx * ddx + ddy * ddy + 0.5f)
                    ar += q[2] * wt; ag += q[3] * wt; ab += q[4] * wt; ws += wt
                }
                ar /= ws; ag /= ws; ab /= ws
            }
            val m = Filters.smoothstep(0f, soft, r - dist)
            val s = src[i]
            val d = dst[i]
            fun ch(shift: Int, add: Float): Int {
                val v = ((s shr shift and 255) + add).coerceIn(0f, 255f)
                val o = (d shr shift and 255)
                return (o + (v - o) * m + 0.5f).toInt().coerceIn(0, 255)
            }
            dst[i] = (255 shl 24) or (ch(16, ar) shl 16) or (ch(8, ag) shl 8) or ch(0, ab)
        }
        bmp.setPixels(dst, 0, pw, x0, y0, pw, ph)
    }

    /** Busca alrededor la zona cuyo borde se parece más al del destino. */
    fun findSource(photo: Bitmap, x: Float, y: Float, radius: Float): Pair<Float, Float> {
        val w = photo.width
        val h = photo.height
        val side = max(w, h)
        val r = radius * side
        val cx = x * w
        val cy = y * h
        var best = Float.MAX_VALUE
        var bx = (x + 2.4f * radius * side / w).let { if (it > 1 - radius) x - 2.4f * radius * side / w else it }
        var by = y
        for (ring in 0 until 4) {
            val dist = r * (2.2f + ring * 0.9f)
            for (k in 0 until 16) {
                val a = 2 * PI * k / 16 + ring * 0.2
                val sx = cx + (cos(a) * dist).toFloat()
                val sy = cy + (sin(a) * dist).toFloat()
                if (sx - r < 1 || sy - r < 1 || sx + r > w - 2 || sy + r > h - 2) continue
                var err = ring * 60f
                var mean = 0f
                var sq = 0f
                for (q in 0 until 24) {
                    val t = 2 * PI * q / 24
                    val ox = (cos(t) * r * 1.05).toFloat()
                    val oy = (sin(t) * r * 1.05).toFloat()
                    val p = photo.getPixel((cx + ox).toInt().coerceIn(0, w - 1), (cy + oy).toInt().coerceIn(0, h - 1))
                    val s = photo.getPixel((sx + ox).toInt().coerceIn(0, w - 1), (sy + oy).toInt().coerceIn(0, h - 1))
                    for (sh in intArrayOf(16, 8, 0)) {
                        val d = ((p shr sh and 255) - (s shr sh and 255)).toFloat()
                        err += d * d / 3f
                    }
                    // Penaliza zonas con textura irregular en el interior.
                    val inner = photo.getPixel((sx + ox * 0.5f).toInt().coerceIn(0, w - 1), (sy + oy * 0.5f).toInt().coerceIn(0, h - 1))
                    val l = (inner shr 8 and 255).toFloat()
                    mean += l
                    sq += l * l
                }
                mean /= 24
                err += (sq / 24 - mean * mean) * 4f
                if (err < best) {
                    best = err
                    bx = sx / w
                    by = sy / h
                }
            }
        }
        return bx to by
    }
}
