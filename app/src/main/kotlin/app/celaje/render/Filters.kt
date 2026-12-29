package app.celaje.render

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Plano de una sola componente en punto flotante. */
class Plane(val w: Int, val h: Int, val d: FloatArray = FloatArray(w * h)) {
    inline fun map(f: (Float) -> Float) = Plane(w, h, FloatArray(d.size) { f(d[it]) })
    inline fun zip(o: Plane, f: (Float, Float) -> Float) = Plane(w, h, FloatArray(d.size) { f(d[it], o.d[it]) })
    fun mean() = d.sum() / d.size

    fun resize(nw: Int, nh: Int): Plane {
        if (nw == w && nh == h) return this
        val out = Plane(nw, nh)
        for (y in 0 until nh) {
            val sy = ((y + 0.5f) * h / nh - 0.5f).coerceIn(0f, h - 1f)
            val y0 = sy.toInt()
            val y1 = min(y0 + 1, h - 1)
            val fy = sy - y0
            for (x in 0 until nw) {
                val sx = ((x + 0.5f) * w / nw - 0.5f).coerceIn(0f, w - 1f)
                val x0 = sx.toInt()
                val x1 = min(x0 + 1, w - 1)
                val fx = sx - x0
                val a = d[y0 * w + x0] * (1 - fx) + d[y0 * w + x1] * fx
                val b = d[y1 * w + x0] * (1 - fx) + d[y1 * w + x1] * fx
                out.d[y * nw + x] = a * (1 - fy) + b * fy
            }
        }
        return out
    }
}

object Filters {
    /** Reparte [n] filas o columnas entre los núcleos. */
    private inline fun split(n: Int, crossinline work: (Int, Int) -> Unit) {
        val parts = min(Runtime.getRuntime().availableProcessors().coerceIn(1, 6), max(n / 64, 1))
        if (parts == 1) return work(0, n)
        IntStream.range(0, parts).parallel().forEach { work(n * it / parts, n * (it + 1) / parts) }
    }

    private val decode = FloatArray(256) { srgbToLinear(it / 255f) }
    fun linear(byte: Int) = decode[byte]
    fun srgbToLinear(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    fun linearToSrgb(c: Float) = if (c <= 0.0031308f) max(c, 0f) * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f
    fun smoothstep(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3 - 2 * t)
    }

    /** Promedio en una ventana (2r+1)², repitiendo los bordes. */
    fun box(p: Plane, r: Int): Plane {
        if (r <= 0) return p
        val w = p.w
        val h = p.h
        val tmp = FloatArray(w * h)
        val k = 1f / (2 * r + 1)
        split(h) { y0, y1 -> for (y in y0 until y1) {
            val o = y * w
            var s = 0f
            for (i in -r..r) s += p.d[o + i.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[o + x] = s * k
                s += p.d[o + min(x + r + 1, w - 1)] - p.d[o + max(x - r, 0)]
            }
        } }
        val out = Plane(w, h)
        split(w) { x0, x1 ->
            val col = FloatArray(x1 - x0)
            for (i in -r..r) {
                val o = i.coerceIn(0, h - 1) * w
                for (x in x0 until x1) col[x - x0] += tmp[o + x]
            }
            for (y in 0 until h) {
                val o = y * w
                val add = min(y + r + 1, h - 1) * w
                val sub = max(y - r, 0) * w
                for (x in x0 until x1) {
                    out.d[o + x] = col[x - x0] * k
                    col[x - x0] += tmp[add + x] - tmp[sub + x]
                }
            }
        }
        return out
    }

    /** Aproximación gaussiana con tres promedios. */
    fun gauss(p: Plane, sigma: Float): Plane {
        val r = ((sqrt(4 * sigma * sigma + 1) - 1) / 2).roundToInt().coerceAtLeast(1)
        return box(box(box(p, r), r), r)
    }

    /** Mínimo (o máximo) en una ventana (2r+1)². */
    fun extreme(p: Plane, r: Int, maximum: Boolean): Plane {
        val w = p.w
        val h = p.h
        val s = if (maximum) -1f else 1f
        val a = FloatArray(w * h) { p.d[it] * s }
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        fun pass(src: FloatArray, dst: FloatArray, n: Int, lines: Int, step: Int, line: Int) {
            split(lines) { l0, l1 ->
              val dq = IntArray(n)
              for (l in l0 until l1) {
                val o = l * line
                var head = 0
                var tail = 0
                var next = 0
                for (i in 0 until n) {
                    while (next <= min(i + r, n - 1)) {
                        val v = src[o + next * step]
                        while (tail > head && src[o + dq[tail - 1] * step] >= v) tail--
                        dq[tail++] = next++
                    }
                    while (dq[head] < i - r) head++
                    dst[o + i * step] = src[o + dq[head] * step]
                }
              }
            }
        }
        pass(a, tmp, w, h, 1, w)
        pass(tmp, out, h, w, w, 1)
        if (maximum) for (i in out.indices) out[i] = -out[i]
        return Plane(w, h, out)
    }

    /** Expande lo claro [r] píxeles, o lo contrae si es negativo, sin perder los bordes suaves. */
    fun grow(p: Plane, r: Float): Plane {
        if (r == 0f) return p
        val s = if (r > 0f) 1f else -1f
        val w = p.w
        val h = p.h
        var from = FloatArray(p.d.size) { p.d[it] * s }
        var to = FloatArray(p.d.size)
        var left = abs(r)
        var diagonal = 0f
        while (left > 0.01f) {
            // Dos cruces por cada cuadrado, más o menos, abren un octágono: casi un círculo.
            // El último paso puede ser una fracción de píxel.
            val part = min(left, 1f)
            val a = from
            val b = to
            diagonal += 0.414f
            val corners = diagonal >= 1f
            if (corners) diagonal -= 1f
            split(h) { y0, y1 -> for (y in y0 until y1) {
                val o = y * w
                val up = max(y - 1, 0) * w
                val down = min(y + 1, h - 1) * w
                for (x in 0 until w) {
                    val l = max(x - 1, 0)
                    val q = min(x + 1, w - 1)
                    val v = a[o + x]
                    var m = max(max(max(a[o + l], a[o + q]), max(a[up + x], a[down + x])), v)
                    if (corners) m = max(m, max(max(a[up + l], a[up + q]), max(a[down + l], a[down + q])))
                    b[o + x] = v + (m - v) * part
                }
            } }
            from = b
            to = a
            left -= part
        }
        return Plane(w, h, FloatArray(from.size) { from[it] * s })
    }

    /** Desenfoca con cualquier [sigma]; por debajo de un píxel mezcla con el original. */
    fun soften(p: Plane, sigma: Float): Plane =
        if (sigma <= 0f) p else gauss(p, sigma).let { g -> if (sigma >= 1f) g else p.zip(g) { a, b -> a + (b - a) * sigma } }

    /** Filtro guiado: coeficientes (a, b) tales que salida = a * guía + b. */
    fun guided(guide: Plane, input: Plane, r: Int, eps: Float): Pair<Plane, Plane> {
        val mi = box(guide, r)
        val mp = box(input, r)
        val ip = box(guide.zip(input) { a, b -> a * b }, r)
        val ii = box(guide.map { it * it }, r)
        val a = Plane(guide.w, guide.h)
        val b = Plane(guide.w, guide.h)
        for (i in a.d.indices) {
            val v = ii.d[i] - mi.d[i] * mi.d[i]
            a.d[i] = (ip.d[i] - mi.d[i] * mp.d[i]) / (v + eps)
            b.d[i] = mp.d[i] - a.d[i] * mi.d[i]
        }
        return box(a, r) to box(b, r)
    }

    fun percentile(d: FloatArray, q: Float): Float {
        val s = d.copyOf()
        s.sort()
        return s[((s.size - 1) * q).toInt()]
    }
}

object Oklab {
    /** De sRGB lineal a Oklab. */
    fun of(r: Float, g: Float, b: Float): FloatArray {
        val l = Math.cbrt((0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b).toDouble()).toFloat()
        val m = Math.cbrt((0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b).toDouble()).toFloat()
        val s = Math.cbrt((0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b).toDouble()).toFloat()
        return floatArrayOf(
            0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
            1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
            0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
        )
    }
}
