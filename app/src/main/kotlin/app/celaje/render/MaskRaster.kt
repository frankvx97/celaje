package app.celaje.render

import app.celaje.model.Pt
import app.celaje.model.Stroke
import kotlin.math.max
import kotlin.math.sqrt

/** Mapas que produce la IA local para una foto, todos de 0 a 1 y con el mismo tamaño. */
class AiMaps(val w: Int, val h: Int, val depth: Plane, val subject: Plane, val sky: Plane, val focus: Float)

/**
 * Trazos de pincel en SIZE x SIZE con dos canales: lo que se suma y lo que se resta.
 * Guarda los trazos ya pintados para no repetirlos mientras se dibuja.
 */
class MaskRaster(private val aspect: Float) {
    /** Pares (suma, resta) de 0 a 255. */
    val px = ByteArray(SIZE * SIZE * 2)
    private var done: List<Stroke> = emptyList()

    /** Actualiza la capa y devuelve verdadero si cambió. */
    fun update(s: List<Stroke>): Boolean {
        if (done == s) return false
        val last = done.lastOrNull()
        if (s.size > done.size && s.subList(0, done.size) == done) {
            for (i in done.size until s.size) paint(s[i], 0)
        } else if (last != null && s.size == done.size && s.last().extends(last) && s.subList(0, s.size - 1) == done.subList(0, done.size - 1)) {
            paint(s.last(), max(last.pts.size - 1, 0))
        } else {
            px.fill(0)
            for (st in s) paint(st, 0)
        }
        // Una copia: la lista recibida puede ser una vista de otra.
        done = s.toList()
        return true
    }

    private fun Stroke.extends(o: Stroke) =
        radius == o.radius && hardness == o.hardness && erase == o.erase && pts.size > o.pts.size &&
            pts.subList(0, o.pts.size) == o.pts

    private fun paint(s: Stroke, from: Int) {
        // Se trabaja en unidades del lado largo para que el pincel sea redondo.
        val kx = if (aspect >= 1f) 1f else aspect
        val ky = if (aspect >= 1f) 1f / aspect else 1f
        val r = s.radius
        val inner = r * s.hardness.coerceIn(0f, 0.98f)
        val pts = s.pts
        if (pts.isEmpty()) return
        for (i in from until max(pts.size - 1, 1)) {
            val p = pts[i]
            val q = pts.getOrElse(i + 1) { p }
            segment(p, q, r, inner, kx, ky, s.erase)
        }
    }

    private fun segment(p: Pt, q: Pt, r: Float, inner: Float, kx: Float, ky: Float, erase: Boolean) {
        val x0 = ((minOf(p.x, q.x) - r / kx) * SIZE).toInt().coerceIn(0, SIZE)
        val x1 = ((maxOf(p.x, q.x) + r / kx) * SIZE + 1).toInt().coerceIn(0, SIZE)
        val y0 = ((minOf(p.y, q.y) - r / ky) * SIZE).toInt().coerceIn(0, SIZE)
        val y1 = ((maxOf(p.y, q.y) + r / ky) * SIZE + 1).toInt().coerceIn(0, SIZE)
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
                if (d2 >= r * r) continue
                val v = 1f - Filters.smoothstep(inner, r, sqrt(d2))
                val i = (y * SIZE + x) * 2
                val up = if (erase) i + 1 else i
                val down = if (erase) i else i + 1
                val n = (v * 255f + 0.5f).toInt()
                px[up] = max(px[up].toInt() and 255, n).toByte()
                px[down] = minOf(px[down].toInt() and 255, 255 - n).toByte()
            }
        }
    }

    companion object {
        const val SIZE = 1024
    }
}
