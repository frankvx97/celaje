package app.celaje.ai

import app.celaje.render.Filters
import app.celaje.render.Plane
import kotlin.math.abs
import kotlin.math.max

/**
 * Hace que lo que devolvió el modelo encaje en la foto. Los modelos suelen mover la imagen unos
 * píxeles y alterar un poco el color incluso donde no se les pidió nada; lo que queda fuera de la
 * zona sirve de referencia para corregir ambas cosas.
 *
 * Las imágenes son píxeles ARGB y las máscaras van de 0 a 1.
 */
object Blend {
    class Pixels(val w: Int, val h: Int, val px: IntArray) {
        fun plane(shift: Int) = Plane(w, h, FloatArray(px.size) { (px[it] shr shift and 255).toFloat() })
        fun luma() = Plane(
            w, h,
            FloatArray(px.size) { val c = px[it]; 0.3f * (c shr 16 and 255) + 0.59f * (c shr 8 and 255) + 0.11f * (c and 255) },
        )
    }

    /** El punto (x, y) de la foto está en (0.5 + (x - 0.5) * scale + dx, …) del resultado. Unidades de 0 a 1. */
    data class Shift(val dx: Float = 0f, val dy: Float = 0f, val scale: Float = 1f)

    /** Busca el desplazamiento y la escala que mejor alinean el resultado fuera de la zona. */
    fun align(photo: Pixels, result: Pixels, zone: Plane): Shift {
        val a = photo.luma()
        val b = result.luma()
        val usable = BooleanArray(zone.d.size) { zone.d[it] < 0.02f }
        if (usable.count { it } < zone.d.size / 10) return Shift()

        fun cost(s: Shift, skip: Int): Float {
            var sum = 0f
            var n = 0
            var mean = 0f
            val diffs = FloatArray((a.w / skip + 1) * (a.h / skip + 1))
            for (y in 0 until a.h step skip) for (x in 0 until a.w step skip) {
                val i = y * a.w + x
                if (!usable[i]) continue
                val u = (0.5f + ((x + 0.5f) / a.w - 0.5f) * s.scale + s.dx) * b.w - 0.5f
                val v = (0.5f + ((y + 0.5f) / a.h - 0.5f) * s.scale + s.dy) * b.h - 0.5f
                if (u < 0 || v < 0 || u > b.w - 1.001f || v > b.h - 1.001f) continue
                val x0 = u.toInt()
                val y0 = v.toInt()
                val fx = u - x0
                val fy = v - y0
                val j = y0 * b.w + x0
                val x1 = if (x0 < b.w - 1) 1 else 0
                val y1 = if (y0 < b.h - 1) b.w else 0
                val p = (b.d[j] * (1 - fx) + b.d[j + x1] * fx) * (1 - fy) + (b.d[j + y1] * (1 - fx) + b.d[j + y1 + x1] * fx) * fy
                val d = p - a.d[i]
                diffs[n++] = d
                mean += d
            }
            if (n < 64) return Float.MAX_VALUE
            mean /= n
            // Se limita cada diferencia para que un cambio real no domine la búsqueda.
            for (k in 0 until n) sum += minOf(abs(diffs[k] - mean), 40f)
            return sum / n
        }

        val still = cost(Shift(), 2)
        var best = Shift()
        var low = Float.MAX_VALUE
        for (k in intArrayOf(0, -2, 2, -4, 4)) for (iy in -4..4) for (ix in -4..4) {
            val s = Shift(ix * 0.009f, iy * 0.009f, 1f + k * 0.008f)
            val c = cost(s, 4)
            if (c < low) { low = c; best = s }
        }
        low = cost(best, 2)
        var step = 0.0045f
        while (step > 0.0004f) {
            var moved = false
            for (t in listOf(
                best.copy(dx = best.dx - step), best.copy(dx = best.dx + step), best.copy(dy = best.dy - step),
                best.copy(dy = best.dy + step), best.copy(scale = best.scale - 2 * step), best.copy(scale = best.scale + 2 * step),
            )) {
                val c = cost(t, 2)
                if (c < low) { low = c; best = t; moved = true }
            }
            if (!moved) step /= 2
        }
        // Sin una mejora clara es preferible no tocar nada.
        return if (low < still * 0.94f) best else Shift()
    }

    /**
     * Corrección de color, suave en el espacio, que iguala el resultado con la foto en el contorno de
     * la zona. Devuelve lo que hay que sumar a cada canal (R, G, B).
     */
    fun colorField(photo: Pixels, result: Pixels, zone: Plane): Array<Plane> {
        val w = photo.w
        val h = photo.h
        val diff = Array(3) { c -> photo.plane(16 - 8 * c).zip(result.plane(16 - 8 * c)) { p, r -> p - r } }
        val weight = Plane(w, h)
        for (i in weight.d.indices) {
            if (zone.d[i] >= 0.02f) continue
            val m = max(abs(diff[0].d[i]), max(abs(diff[1].d[i]), abs(diff[2].d[i])))
            weight.d[i] = 1f - Filters.smoothstep(24f, 60f, m)
        }
        val total = weight.d.sum()
        if (total < w * h * 0.02f) return Array(3) { Plane(w, h) }
        val near = Filters.gauss(weight, max(w, h) * 0.05f)
        return Array(3) { c ->
            val base = diff[c].zip(weight) { d, k -> d * k }
            val global = base.d.sum() / total
            val blurred = Filters.gauss(base, max(w, h) * 0.05f)
            // Lejos del contorno se usa la corrección media.
            Plane(w, h, FloatArray(w * h) { ((blurred.d[it] + global * 0.02f) / (near.d[it] + 0.02f)).coerceIn(-28f, 28f) })
        }
    }

    /**
     * Ciñe una zona aproximada a lo que de verdad cambió. Si no se distingue ningún cambio,
     * devuelve la zona tal cual.
     */
    fun tighten(photo: Pixels, result: Pixels, field: Array<Plane>, zone: Plane): Plane {
        val w = photo.w
        val h = photo.h
        val side = max(w, h)
        var d = Plane(w, h)
        for (c in 0..2) {
            val p = photo.plane(16 - 8 * c)
            val r = result.plane(16 - 8 * c)
            for (i in d.d.indices) d.d[i] = max(d.d[i], abs(r.d[i] + field[c].d[i] - p.d[i]))
        }
        d = Filters.box(d, max(side / 256, 1))
        val changed = Plane(w, h, FloatArray(w * h) { if (zone.d[it] > 0.02f) Filters.smoothstep(9f, 26f, d.d[it]) else 0f })
        if (changed.d.count { it > 0.5f } < max(w * h / 1500, 12)) return zone
        // Cierra huecos y deja un margen para incluir sombras y contornos.
        val grown = Filters.extreme(Filters.extreme(changed, side / 28, true), side / 64, false)
        val soft = Filters.gauss(grown, side / 110f)
        return soft.zip(zone) { s, z -> (s * z).coerceIn(0f, 1f) }
    }
}
