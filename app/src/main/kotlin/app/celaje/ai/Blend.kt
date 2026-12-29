package app.celaje.ai

import app.celaje.render.Filters
import app.celaje.render.Plane
import app.celaje.render.Relight
import kotlin.math.abs
import kotlin.math.max

/**
 * Hace que lo que devolvió el modelo encaje en la foto. Los modelos suelen mover la imagen unos
 * píxeles y alterar un poco el color incluso donde no se les pidió nada; lo que queda fuera de la
 * zona sirve de referencia para corregir ambas cosas.
 *
 * Las imágenes son píxeles ARGB y las máscaras van de 0 a 1. Donde se recibe un mapa known, vale 0 en los puntos
 * en que el resultado no dice nada, como la franja adonde no llegó al alinearlo: no se miden ni cuentan como cambio.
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
        // Un cambio grande de color que sobrevive al desenfoque es parte del pedido (un cielo nuevo), no un movimiento.
        val side = max(a.w, a.h)
        val changed = Plane(a.w, a.h)
        for (c in 0..2) {
            val p = Filters.box(photo.plane(16 - 8 * c), side / 40)
            val r = Filters.box(result.plane(16 - 8 * c), side / 40)
            for (i in changed.d.indices) if (abs(p.d[i] - r.d[i]) > 34f) changed.d[i] = 1f
        }
        val apart = Filters.extreme(changed, side / 40, true)
        val usable = BooleanArray(zone.d.size) { zone.d[it] < 0.02f && apart.d[it] < 0.5f }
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
    fun colorField(photo: Pixels, result: Pixels, zone: Plane, known: Plane? = null): Array<Plane> {
        val w = photo.w
        val h = photo.h
        val diff = Array(3) { c -> photo.plane(16 - 8 * c).zip(result.plane(16 - 8 * c)) { p, r -> p - r } }
        val weight = Plane(w, h)
        for (i in weight.d.indices) {
            if (zone.d[i] >= 0.02f) continue
            val m = max(abs(diff[0].d[i]), max(abs(diff[1].d[i]), abs(diff[2].d[i])))
            weight.d[i] = (1f - Filters.smoothstep(24f, 60f, m)) * (known?.d?.get(i) ?: 1f)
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
     * Mezcla de canales, igual en toda la foto, que mejor explica el resultado. Solo se usa si hace falta, como
     * al pasar a blanco y negro; para lo demás basta con ajustar cada canal.
     */
    fun mix(photo: Pixels, result: Pixels): FloatArray {
        val x = Array(3) { calm(photo.plane(16 - 8 * it)).d }
        val y = Array(3) { calm(result.plane(16 - 8 * it)).d }
        val seen = sure(photo).d
        fun fit(cross: Boolean): Pair<FloatArray, Float> {
            val m = Relight.SAME.copyOf()
            var weight = seen
            var error = 0f
            repeat(4) {
                for (c in 0..2) {
                    // Ecuaciones normales, con una leve preferencia por no mezclar.
                    val n = Array(4) { DoubleArray(5) }
                    for (i in weight.indices) {
                        val k = weight[i].toDouble()
                        if (k == 0.0) continue
                        val v = doubleArrayOf(x[0][i].toDouble(), x[1][i].toDouble(), x[2][i].toDouble(), 1.0)
                        if (!cross) for (q in 0..2) if (q != c) v[q] = 0.0
                        for (r in 0..3) {
                            for (q in 0..3) n[r][q] += k * v[r] * v[q]
                            n[r][4] += k * v[r] * y[c][i]
                        }
                    }
                    val ridge = 1.0 + weight.sum() * 4.0
                    for (r in 0..3) {
                        n[r][r] += ridge * (if (r == 3) 0.01 else 1.0)
                        if (r == c) n[r][4] += ridge
                    }
                    solve(n).forEachIndexed { q, v -> m[c * 4 + q] = v.toFloat() }
                }
                val off = FloatArray(seen.size) { i ->
                    var d = 0f
                    for (c in 0..2) d = max(d, abs(m[c * 4] * x[0][i] + m[c * 4 + 1] * x[1][i] + m[c * 4 + 2] * x[2][i] + m[c * 4 + 3] - y[c][i]))
                    d
                }
                weight = FloatArray(seen.size) { seen[it] * (1f - Filters.smoothstep(40f, 90f, off[it])) }
                // Lo que no se explica cuenta, pero hasta un tope.
                error = off.indices.sumOf { (seen[it] * minOf(off[it], 60f)).toDouble() }.toFloat()
            }
            return m to error
        }
        val (mixed, a) = fit(true)
        val (plain, b) = fit(false)
        return if (a < b * 0.6f) mixed else plain
    }

    private fun solve(n: Array<DoubleArray>): DoubleArray {
        for (p in n.indices) {
            val best = (p until n.size).maxBy { abs(n[it][p]) }
            val t = n[p]; n[p] = n[best]; n[best] = t
            for (r in n.indices) if (r != p) {
                val k = n[r][p] / n[p][p]
                for (q in p..n.size) n[r][q] -= k * n[p][q]
            }
        }
        return DoubleArray(n.size) { n[it][n.size] / n[it][it] }
    }

    /** Lo quemado no dice nada de la luz. */
    private fun sure(photo: Pixels) = calm(photo.luma().map { 1f - Filters.smoothstep(235f, 252f, it) }).map { it * it }

    /** Sin la trama fina: los modelos la suavizan, y al compararla parecería que bajó el contraste. */
    private fun calm(p: Plane) = Filters.box(p, max(max(p.w, p.h) / 190, 1))

    fun mixed(p: Pixels, m: FloatArray): Pixels = lit(p, Relight(m, Array(3) { Plane(p.w, p.h).map { 1f } }, Array(3) { Plane(p.w, p.h) }))

    /** [light] tiene que haberse medido al mismo tamaño que la imagen. */
    fun lit(p: Pixels, light: Relight) = Pixels(p.w, p.h, IntArray(p.px.size) { i ->
        val c = p.px[i]
        val m = light.mix
        var out = 255 shl 24
        for (n in 0..2) {
            val v = m[n * 4] * (c shr 16 and 255) + m[n * 4 + 1] * (c shr 8 and 255) + m[n * 4 + 2] * (c and 255) + m[n * 4 + 3]
            out = out or ((light.a[n].d[i] * v + light.b[n].d[i] + 0.5f).toInt().coerceIn(0, 255) shl (16 - 8 * n))
        }
        out
    })

    /**
     * Qué luz le dio el modelo a la escena, medida donde el contenido es el mismo. Sirve para aplicársela
     * a la foto original sin perder su detalle. [mix] es la mezcla de canales ya medida y [part], el mapa de la
     * persona: su luz se mide aparte, para que un cambio en ella o en el fondo no deje un halo en el contorno.
     */
    fun light(photo: Pixels, result: Pixels, mix: FloatArray, part: Plane? = null, known: Plane? = null): Relight {
        val x = Array(3) { c ->
            calm(Plane(photo.w, photo.h, FloatArray(photo.px.size) {
                val p = photo.px[it]
                mix[c * 4] * (p shr 16 and 255) + mix[c * 4 + 1] * (p shr 8 and 255) + mix[c * 4 + 2] * (p and 255) + mix[c * 4 + 3]
            }))
        }
        val y = Array(3) { calm(result.plane(16 - 8 * it)) }
        val base = sure(photo).let { s -> if (known == null) s else s.zip(known) { a, b -> a * b } }
        val inside = part?.let { steadyLight(x, y, base.zip(it) { b, k -> b * k * k }) }
        val outside = part?.let { steadyLight(x, y, base.zip(it) { b, k -> b * (1f - k) * (1f - k) }) }
        val (a, b) = if (part == null || inside == null || outside == null) {
            steadyLight(x, y, base) ?: Slopes(Array(3) { base.map { 1f } }, Array(3) { Plane(photo.w, photo.h) })
        } else {
            fun join(p: Plane, q: Plane) = Plane(p.w, p.h, FloatArray(p.d.size) { p.d[it] * part.d[it] + q.d[it] * (1f - part.d[it]) })
            Slopes(Array(3) { join(inside.a[it], outside.a[it]) }, Array(3) { join(inside.b[it], outside.b[it]) })
        }
        return Relight(mix, a, b)
    }

    private class Slopes(val a: Array<Plane>, val b: Array<Plane>) {
        operator fun component1() = a
        operator fun component2() = b
    }

    /**
     * Descarta de a poco lo que ningún cambio de luz explica: primero lo que se aparta mucho de sus alrededores,
     * como un objeto nuevo, y después lo que no calza de cerca. Null si no hay de dónde medir.
     */
    private fun steadyLight(x: Array<Plane>, y: Array<Plane>, base: Plane): Slopes? {
        val side = max(base.w, base.h)
        val least = base.d.size * 0.004f
        if (base.d.sum() < least) return null
        fun without(weight: Plane, l: Slopes, from: Float, to: Float): Plane {
            val off = Plane(base.w, base.h)
            for (c in 0..2) for (i in off.d.indices) off.d[i] = max(off.d[i], abs(l.a[c].d[i] * x[c].d[i] + l.b[c].d[i] - y[c].d[i]))
            return weight.zip(Filters.box(off, 1)) { k, d -> k * (1f - Filters.smoothstep(from, to, d)) }
        }
        val wide = fitLight(x, y, base, max(side / 6, 4))
        val same = without(base, wide, 45f, 90f)
        if (same.d.sum() < least) return wide
        val r = max(side / 32, 2)
        val first = fitLight(x, y, same, r)
        val weight = without(same, first, 22f, 55f)
        return if (weight.d.sum() < least) first else fitLight(x, y, weight, r)
    }

    /** Ajuste lineal por vecindades de radio [r]. Lejos de lo que se puede medir vale el de toda la foto. */
    private fun fitLight(x: Array<Plane>, y: Array<Plane>, weight: Plane, r: Int): Slopes {
        val far = 0.02f
        val total = weight.d.sum()
        val near = Filters.box(weight, r)
        fun mean(p: Plane): Plane {
            val k = p.zip(weight) { v, m -> v * m }
            val all = k.d.sum() / total
            return Filters.box(k, r).zip(near) { v, n -> (v + far * all) / (n + far) }
        }
        val a = arrayOfNulls<Plane>(3)
        val b = arrayOfNulls<Plane>(3)
        for (c in 0..2) {
            val mx = mean(x[c])
            val my = mean(y[c])
            val xy = mean(x[c].zip(y[c]) { p, q -> p * q })
            val xx = mean(x[c].map { it * it })
            val slope = Plane(mx.w, mx.h, FloatArray(mx.d.size) {
                ((xy.d[it] - mx.d[it] * my.d[it] + 60f) / (xx.d[it] - mx.d[it] * mx.d[it] + 60f)).coerceIn(0.4f, 2f)
            })
            val rise = Plane(mx.w, mx.h, FloatArray(mx.d.size) { my.d[it] - slope.d[it] * mx.d[it] })
            val sure = near.map { it + far }
            val even = Filters.box(sure, r)
            fun smooth(p: Plane) = Filters.box(p.zip(sure) { v, n -> v * n }, r).zip(even) { v, n -> v / n }
            a[c] = smooth(slope)
            b[c] = smooth(rise)
        }
        return Slopes(a.requireNoNulls(), b.requireNoNulls())
    }

    /**
     * Máscara de lo que el modelo cambió a partir de una guía aproximada. Toma los cambios que tocan
     * la guía y los sigue hasta donde lleguen, para que el borde caiga donde la foto y el resultado
     * ya coinciden. [reach] dice hasta dónde se permite (1) o no (0) salirse. Si no se distingue
     * ningún cambio, devuelve la guía tal cual. Con [guide] en null busca en toda la foto y puede no haber nada.
     */
    fun follow(photo: Pixels, result: Pixels, field: Array<Plane>, guide: Plane?, reach: Plane, known: Plane? = null): Plane {
        val w = photo.w
        val h = photo.h
        val side = max(w, h)
        var d = Plane(w, h)
        // Diferencia de tono sin textura: un cielo apenas distinto se nota en el borde aunque cambie poco.
        val tone = Plane(w, h)
        for (c in 0..2) {
            val p = photo.plane(16 - 8 * c)
            val r = result.plane(16 - 8 * c)
            val e = Plane(w, h, FloatArray(w * h) { (r.d[it] + field[c].d[it] - p.d[it]) * (known?.d?.get(it) ?: 1f) })
            val flat = Filters.box(e, max(side / 64, 1))
            for (i in d.d.indices) {
                d.d[i] = max(d.d[i], abs(e.d[i]))
                tone.d[i] = max(tone.d[i], abs(flat.d[i]))
            }
        }
        d = Filters.box(d, max(side / 256, 1))
        // Cerca de la guía basta un cambio leve; lejos tiene que ser claro, porque los modelos retocan todo un poco.
        val near = guide?.let { Filters.gauss(Filters.extreme(it, side / 20, true), side / 40f) } ?: Plane(w, h)
        val changed = Plane(w, h, FloatArray(w * h) {
            val far = 1f - near.d[it].coerceIn(0f, 1f)
            max(
                Filters.smoothstep(9f + 11f * far, 26f + 14f * far, d.d[it]),
                Filters.smoothstep(8f + 2f * far, 18f + 4f * far, tone.d[it]),
            ) * reach.d[it]
        })
        val linked = Filters.extreme(changed, max(side / 128, 1), true)
        val kept = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var tail = 0
        for (i in kept.indices) if ((guide == null || guide.d[i] > 0.5f) && linked.d[i] > 0.5f) {
            kept[i] = true
            queue[tail++] = i
        }
        var head = 0
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            fun visit(j: Int) {
                if (!kept[j] && linked.d[j] > 0.4f) {
                    kept[j] = true
                    queue[tail++] = j
                }
            }
            if (x > 0) visit(i - 1)
            if (x < w - 1) visit(i + 1)
            if (i >= w) visit(i - w)
            if (i < w * (h - 1)) visit(i + w)
        }
        val part = Plane(w, h, FloatArray(w * h) { if (kept[it]) changed.d[it] else 0f })
        if (part.d.count { it > 0.5f } < max(w * h / 1500, 12)) return guide?.zip(reach) { g, r -> g * r } ?: Plane(w, h)
        // Cierra huecos y deja un margen para incluir sombras y contornos.
        val grown = Filters.extreme(Filters.extreme(part, side / 28, true), side / 64, false)
        val soft = Filters.gauss(grown, side / 110f)
        return soft.zip(reach) { s, r -> (s * r).coerceIn(0f, 1f) }
    }
}
