package app.celaje.render

import app.celaje.model.Stroke
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Mapas que produce la IA local para una foto, todos de 0 a 1 y con el mismo tamaño. */
class AiMaps(
    val w: Int, val h: Int, val depth: Plane, val subject: Plane, val sky: Plane, val focus: Float,
    /** Cuánto sigue el borde del cielo al brillo de la foto; ver SkyMatte.edge. */
    val skyEdge: Plane = Plane(w, h),
)

/**
 * Trazos de pincel en SIZE x SIZE con dos canales: cuánto queda seleccionado donde la forma no llegaba, y
 * cuánto se quitó donde llegaba del todo. El shader mezcla los dos según lo que valga la forma en ese punto.
 * Guarda los trazos ya pintados para no repetirlos mientras se dibuja.
 */
class MaskRaster(private val aspect: Float) {
    /** Pares (seleccionado fuera de la forma, quitado dentro de ella) de 0 a 255. */
    val px = ByteArray(SIZE * SIZE * 2)
    private var done: List<Stroke> = emptyList()
    /** Cómo estaba todo antes del último trazo a medias, y lo que ese trazo lleva cubierto. */
    private var under: ByteArray? = null
    private var cover: ByteArray? = null

    /** Actualiza la capa y devuelve verdadero si cambió. */
    fun update(s: List<Stroke>): Boolean {
        if (done == s) return false
        val last = done.lastOrNull()
        if (s.size > done.size && s.subList(0, done.size) == done) {
            for (i in done.size until s.size) paint(s[i])
        } else if (last != null && s.size == done.size && s.last().extends(last) && s.subList(0, s.size - 1) == done.subList(0, done.size - 1)) {
            paint(s.last(), max(last.pts.size - 1, 0), fresh = false)
        } else {
            px.fill(0)
            for (st in s) paint(st)
        }
        // Una copia: la lista recibida puede ser una vista de otra.
        done = s.toList()
        return true
    }

    private fun Stroke.extends(o: Stroke) =
        pts.size > o.pts.size && copy(pts = o.pts, press = o.press) == o &&
            pts.subList(0, o.pts.size) == o.pts && press.take(o.press.size) == o.press

    /** Pinta desde el punto [from]; [fresh] es falso si continúa el trazo que ya se estaba pintando. */
    private fun paint(s: Stroke, from: Int = 0, fresh: Boolean = true) {
        if (s.pts.isEmpty()) return
        if (s.opacity < 1f && fresh) {
            under = under?.also { px.copyInto(it) } ?: px.copyOf()
            cover = cover?.also { it.fill(0) } ?: ByteArray(SIZE * SIZE)
        }
        for (i in from until max(s.pts.size - 1, 1)) segment(s, i, min(i + 1, s.pts.lastIndex))
    }

    private fun segment(s: Stroke, from: Int, to: Int) {
        // Se trabaja en unidades del lado largo para que el pincel sea redondo.
        val kx = if (aspect >= 1f) 1f else aspect
        val ky = if (aspect >= 1f) 1f / aspect else 1f
        val p = s.pts[from]
        val q = s.pts[to]
        val r0 = s.radiusAt(from)
        val r1 = s.radiusAt(to)
        val widest = max(r0, r1)
        val hard = s.hardness.coerceIn(0f, 0.98f)
        val x0 = ((min(p.x, q.x) - widest / kx) * SIZE).toInt().coerceIn(0, SIZE)
        val x1 = ((max(p.x, q.x) + widest / kx) * SIZE + 1).toInt().coerceIn(0, SIZE)
        val y0 = ((min(p.y, q.y) - widest / ky) * SIZE).toInt().coerceIn(0, SIZE)
        val y1 = ((max(p.y, q.y) + widest / ky) * SIZE + 1).toInt().coerceIn(0, SIZE)
        val ax = p.x * kx
        val ay = p.y * ky
        val vx = q.x * kx - ax
        val vy = q.y * ky - ay
        val len = (vx * vx + vy * vy).coerceAtLeast(1e-12f)
        for (y in y0 until y1) {
            val fy = (y + 0.5f) / SIZE * ky - ay
            for (x in x0 until x1) {
                val fx = (x + 0.5f) / SIZE * kx - ax
                val t = ((fx * vx + fy * vy) / len).coerceIn(0f, 1f)
                val dx = fx - vx * t
                val dy = fy - vy * t
                val d2 = dx * dx + dy * dy
                val r = r0 + (r1 - r0) * t
                if (d2 >= r * r) continue
                val n = ((1f - Filters.smoothstep(r * hard, r, sqrt(d2))) * 255f + 0.5f).toInt()
                val i = y * SIZE + x
                if (s.opacity < 1f) blend(i, n, s) else {
                    val up = i * 2 + (if (s.erase) 1 else 0)
                    val down = i * 2 + (if (s.erase) 0 else 1)
                    px[up] = max(px[up].toInt() and 255, n).toByte()
                    px[down] = min(px[down].toInt() and 255, 255 - n).toByte()
                }
            }
        }
    }

    /** Un trazo a medias se mezcla con lo que había debajo, no consigo mismo. */
    private fun blend(i: Int, n: Int, s: Stroke) {
        val covered = cover!!
        val below = under!!
        if (n <= covered[i].toInt() and 255) return
        covered[i] = n.toByte()
        val k = n / 255f * s.opacity
        fun mix(j: Int, to: Float) {
            val v = (below[j].toInt() and 255).toFloat()
            px[j] = (v + (to - v) * k + 0.5f).toInt().toByte()
        }
        mix(i * 2, if (s.erase) 0f else 255f)
        mix(i * 2 + 1, if (s.erase) 255f else 0f)
    }

    companion object {
        const val SIZE = 1024
    }
}
