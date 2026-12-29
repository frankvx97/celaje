package app.celaje.render

import app.celaje.model.Edit
import app.celaje.model.Params
import app.celaje.model.Pt
import app.celaje.model.Stroke
import kotlin.math.max
import kotlin.math.sqrt

/** Mapas que produce la IA local para una foto, todos de 0 a 1 y con el mismo tamaño. */
class AiMaps(val w: Int, val h: Int, val depth: Plane, val subject: Plane, val sky: Plane) {
    /** Cercanía que abarca el sujeto, o null si la foto no tiene uno claro. */
    val subjectZone: ClosedFloatingPointRange<Float>? by lazy {
        val d = FloatArray(subject.d.count { it > 0.7f })
        var n = 0
        for (i in subject.d.indices) if (subject.d[i] > 0.7f) d[n++] = depth.d[i]
        if (n < subject.d.size * 0.004f) null else Filters.percentile(d, 0.05f)..Filters.percentile(d, 0.95f)
    }

    /** Lo que queda nítido si nadie elige otra cosa: el sujeto o, si no hay, lo que está más cerca. */
    val zone: ClosedFloatingPointRange<Float> by lazy {
        subjectZone?.let { (it.start - 0.03f).coerceAtLeast(0f)..(it.endInclusive + 0.05f).coerceAtMost(1f) }
            ?: ((Filters.percentile(depth.d, 0.75f) - 0.05f).coerceIn(0f, 0.9f)..1f)
    }

    /** Qué parte de la foto está a cada distancia, de lejos a cerca, de 0 a 1. */
    val distances: FloatArray by lazy {
        val n = FloatArray(DISTANCES)
        for (v in depth.d) n[(v * DISTANCES).toInt().coerceIn(0, DISTANCES - 1)]++
        // Un cielo liso cae entero en una barra: la raíz deja ver también las demás.
        val peak = n.max().coerceAtLeast(1f)
        FloatArray(DISTANCES) { sqrt(n[it] / peak) }
    }

    companion object {
        const val DISTANCES = 40

        /** Zona nítida de una edición; [auto] es la de la foto. */
        fun zone(e: Edit, auto: ClosedFloatingPointRange<Float>): ClosedFloatingPointRange<Float> {
            val at = e[Params.focus]
            if (at < 0f) return auto
            return ((at - e[Params.focusRange]) / 100f).coerceIn(0f, 1f)..((at + e[Params.focusRange]) / 100f).coerceIn(0f, 1f)
        }
    }
}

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
