package app.celaje.ai

import app.celaje.render.Filters
import app.celaje.render.Filters.smoothstep
import app.celaje.render.Plane
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Separa el cielo de las hojas y ramas que lo tapan. Quien traza el contorno solo ve la zona grande; aquí se
 * mira cuánto contrasta cada píxel con el cielo que debería haber en ese punto.
 *
 * Todo píxel es una mezcla de dos colores: el del cielo cercano y el de lo que tiene delante. Conociendo los
 * dos, su posición entre ambos dice cuánto cielo deja ver, y por eso una hoja desenfocada queda a medias en
 * lugar de recortada. El cielo que aparece entre las hojas enseña de qué color es más adentro, así que se repite
 * unas cuantas veces.
 */
class SkyMatte(private val px: IntArray, private val w: Int, private val h: Int) {
    private val n = w * h
    private val side = max(w, h)
    private val c = Array(3) { k -> Plane(w, h, FloatArray(n) { (px[it] shr (16 - 8 * k) and 255) / 255f }) }

    /** Pesa sobre todo el azul: es donde más se distinguen el cielo y la vegetación. */
    val guide = Plane(w, h, FloatArray(n) { weigh(c[0].d[it], c[1].d[it], c[2].d[it]) })

    /** Radios pensados para un lado de 1024 píxeles. */
    private fun r(k: Int) = max((k * side / 1024f).roundToInt(), 1)

    /** [outline] es el contorno aproximado del cielo y [subject], lo que nunca es cielo. Todo de 0 a 1. */
    fun refine(outline: Plane, subject: Plane): Plane {
        val inside = outline.map { if (it > 0.5f) 1f else 0f }
        val (ga, gb) = Filters.guided(guide, outline, max(side / 60, 1), 0.0008f)
        val contour = Plane(w, h, FloatArray(n) { smoothstep(0.25f, 0.8f, ga.d[it] * guide.d[it] + gb.d[it]) })
        // Sin las partes delgadas: una rama a veces se detecta como sujeto, con un halo de cielo alrededor.
        val body = Filters.extreme(Filters.extreme(subject, r(6), false), r(8), true)
        val rim = Filters.extreme(subject, r(2), true)

        val mean = Filters.box(guide, r(3))
        val power = Filters.box(guide.map { it * it }, r(3))
        val eroded = Filters.extreme(inside, r(6), false)
        val sure = Plane(w, h, FloatArray(n) {
            val rough = sqrt(max(power.d[it] - mean.d[it] * mean.d[it], 0f))
            if (eroded.d[it] > 0f && rough < 0.05f && subject.d[it] < 0.1f) 1f else 0f
        }).let { s -> if (s.d.sum() >= 200f) s else inside.zip(subject) { a, b -> if (b < 0.1f) a else 0f } }
        if (sure.d.sum() < 1f) return contour.zip(subject) { a, s -> a * (1f - smoothstep(0.3f, 0.7f, s)) }

        // Por dónde se puede avanzar desde el contorno, en cuadros de STEP píxeles.
        val gw = (w + STEP - 1) / STEP
        val gh = (h + STEP - 1) / STEP
        var region = cells(gw, gh) { inside.d[it] > 0f }
        var known = sure
        val lowest = IntArray(gw) { x -> (gh - 1 downTo 0).firstOrNull { region.d[it * gw + x] > 0f } ?: -1 }
        var among = region
        val open = FloatArray(n)
        val drop = FloatArray(n)
        val trust = FloatArray(n)
        for (round in 1..ROUNDS) {
            measure(known, open, trust, drop)
            among = amongLeaves(cells(gw, gh) { drop[it] > 0.18f && subject.d[it] < 0.3f }, lowest)
            val found = cells(gw, gh) { open[it] > 0.8f && trust[it] > 0.5f && blue(it) > 0.05f && body.d[it] < 0.3f }
            for (i in 0 until REACH) {
                val next = Filters.extreme(region, 4, true).zip(found) { a, b -> min(a, b) }.zip(among) { a, b -> min(a, b) }.zip(region) { a, b -> max(a, b) }
                if (next.d.contentEquals(region.d)) break
                region = next
            }
            if (round < ROUNDS) known = Plane(w, h, FloatArray(n) {
                val seen = region.d[it / w / STEP * gw + it % w / STEP] > 0f && open[it] > 0.9f && trust[it] > 0.5f && blue(it) > 0.05f && body.d[it] < 0.1f
                if (seen) 1f else sure.d[it]
            })
        }

        // Un cielo blanco no se distingue por color de una roca al sol: solo se acepta cerca del contorno y entre hojas oscuras.
        val reach = Filters.gauss(Filters.extreme(region, 1, true).zip(among) { a, b -> min(a, b) }.resize(w, h), 2f)
        val around = Filters.gauss(Filters.extreme(region, 2, true).resize(w, h), 4f)
        val near = Filters.gauss(Filters.extreme(inside, max(side / 40, 1), true), side / 200f)
        val dark = Filters.box(guide.zip(subject) { g, s -> if (g < 0.62f && s < 0.3f) 1f else 0f }, max(side / 32, 1))
        return Plane(w, h, FloatArray(n) {
            val b = blue(it)
            val white = max(near.d[it], around.d[it]) * smoothstep(0.05f, 0.15f, dark.d[it]) * smoothstep(-0.04f, 0f, b) * smoothstep(0.8f, 0.93f, c[2].d[it])
            val k = contour.d[it]
            val t = trust[it] * max(max(reach.d[it] * smoothstep(0.04f, 0.13f, b), white), k)
            // Cielo muy claro alrededor de algo delgado que se tomó por sujeto.
            val thin = open[it] * t * smoothstep(0.2f, 0.35f, b) * (1f - smoothstep(0.1f, 0.4f, body.d[it]))
            val out = open[it] * t * max(1f - smoothstep(0.1f, 0.4f, rim.d[it]), thin)
            val within = (1f - (1f - open[it]) * t) * max(1f - smoothstep(0.3f, 0.7f, subject.d[it]), thin)
            (out * (1f - k) + within * k).coerceIn(0f, 1f)
        })
    }

    /**
     * Dónde puede haber cielo que el contorno no vio. El mar, un lago o una pared azul tienen su mismo color, pero
     * quedan debajo de él y despejados; el cielo que falta está más arriba que el borde del contorno ([lowest], en
     * cada columna) o rodeado por tres lados de hojas ([leaves])
     * o de los bordes de la foto, menos el de abajo.
     */
    private fun amongLeaves(leaves: Plane, lowest: IntArray): Plane {
        val gw = leaves.w
        val gh = leaves.h
        val look = max(r(96) / STEP, 1)
        val sides = IntArray(gw * gh)
        fun sweep(count: Int, length: Int, border: Boolean = true, at: (Int, Int) -> Int) {
            for (line in 0 until count) {
                var since = if (border) 0 else look + 1
                for (k in 0 until length) {
                    val i = at(line, k)
                    since = if (leaves.d[i] > 0f) 0 else since + 1
                    if (since <= look) sides[i]++
                }
            }
        }
        sweep(gh, gw) { y, x -> y * gw + x }
        sweep(gh, gw) { y, x -> y * gw + gw - 1 - x }
        sweep(gw, gh) { x, y -> y * gw + x }
        sweep(gw, gh, border = false) { x, y -> (gh - 1 - y) * gw + x }
        return Plane(gw, gh, FloatArray(gw * gh) { if (sides[it] >= 3 || it / gw < lowest[it % gw]) 1f else 0f })
    }

    /**
     * Cuánto cielo se ve en cada píxel ([open]) y cuánto se puede confiar en ese cálculo ([trust]), partiendo de
     * los píxeles que ya se sabe que son cielo. [drop] es cuánto más oscuro es cada uno que ese cielo.
     */
    private fun measure(known: Plane, open: FloatArray, trust: FloatArray, drop: FloatArray) {
        val (sky, _) = spread(known, 4, intArrayOf(3, 10, 28, 75, 200), 12f)
        val gap = FloatArray(n)
        val front = Plane(w, h, FloatArray(n) {
            val sr = sky[0].d[it]
            val sb = sky[2].d[it]
            val pr = c[0].d[it]
            val pg = c[1].d[it]
            val pb = c[2].d[it]
            drop[it] = weigh(sr, sky[1].d[it], sb) - guide.d[it]
            // Más cálido que el cielo es hoja o rama, salvo si sigue siendo muy azul o si está quemado en un cielo claro.
            val warm = ((sb - sr) - (pb - pr)) * (1f - 0.8f * smoothstep(0.25f, 0.45f, pb - pr)) *
                (1f - smoothstep(0.86f, 0.95f, min(pr, min(pg, pb))) * smoothstep(0.3f, 0.55f, sr))
            gap[it] = max(drop[it], warm * 0.8f)
            val f = ((gap[it] - 0.2f) / 0.3f).coerceIn(0f, 1f)
            f * f * (1f - known.d[it])
        })
        val (cover, seen) = spread(front, 2, intArrayOf(5, 14, 40, 90), 40f)
        for (i in 0 until n) {
            var dd = 0f
            var pd = 0f
            var far = 0f
            for (k in 0..2) {
                val d = sky[k].d[i] - cover[k].d[i]
                dd += d * d
                pd += (c[k].d[i] - cover[k].d[i]) * d
                far = max(far, abs(c[k].d[i] - sky[k].d[i]))
            }
            val a = (pd / max(dd, 0.01f)).coerceIn(0f, 1f)
            var off = 0f
            for (k in 0..2) {
                val e = c[k].d[i] - cover[k].d[i] - a * (sky[k].d[i] - cover[k].d[i])
                off += e * e
            }
            val clean = a * (1f - smoothstep(0.12f, 0.3f, sqrt(off)))
            // Con un cielo pálido, a medias suele ser otra cosa clara y no una hoja desenfocada.
            val pale = 1f - smoothstep(0.1f, 0.25f, sky[2].d[i] - sky[0].d[i])
            val same = 1f - smoothstep(0.06f, 0.16f, gap[i])
            open[i] = max(smoothstep(0.12f + 0.33f * pale, 0.88f + 0.07f * pale, clean), same)
            val alike = (1f - smoothstep(0.06f, 0.12f, gap[i])) * smoothstep(0.08f, 0.16f, blue(i)) * (1f - smoothstep(0.16f, 0.26f, far))
            trust[i] = max(smoothstep(0.25f, 0.45f, sqrt(dd)) * (seen.d[i] * 1.5f).coerceIn(0f, 1f), alike)
        }
    }

    /** Color medio de los píxeles con [weight], tomado de lo más cercano que haya; se calcula [q] veces más pequeño. */
    private fun spread(weight: Plane, q: Int, radii: IntArray, eager: Float): Pair<Array<Plane>, Plane> {
        val sw = max(w / q, 1)
        val sh = max(h / q, 1)
        val mass = shrink(weight.d, null, sw, sh)
        val color = Array(3) { shrink(c[it].d, weight.d, sw, sh) }
        val sum = Array(3) { Plane(sw, sh) }
        val acc = Plane(sw, sh)
        for (radius in radii) {
            val k = max((radius * (if (q == 4) 1f else 1f / q) * side / 1024f).roundToInt(), 1)
            val m = Filters.box(mass, k)
            val b = Array(3) { Filters.box(color[it], k) }
            for (i in acc.d.indices) {
                val t = (1f - acc.d[i]) * (m.d[i] * eager).coerceIn(0f, 1f)
                if (t <= 0f) continue
                for (j in 0..2) sum[j].d[i] += t * b[j].d[i] / max(m.d[i], 1e-5f)
                acc.d[i] += t
            }
        }
        return Array(3) { j -> Plane(sw, sh, FloatArray(sw * sh) { sum[j].d[it] / max(acc.d[it], 1e-3f) }).resize(w, h) } to acc.resize(w, h)
    }

    /** Promedio por bloques, multiplicado por [weight] si lo hay. */
    private fun shrink(d: FloatArray, weight: FloatArray?, sw: Int, sh: Int): Plane {
        val out = Plane(sw, sh)
        for (y in 0 until sh) {
            val y0 = y * h / sh
            val y1 = max((y + 1) * h / sh, y0 + 1)
            for (x in 0 until sw) {
                val x0 = x * w / sw
                val x1 = max((x + 1) * w / sw, x0 + 1)
                var s = 0f
                for (yy in y0 until y1) for (xx in x0 until x1) {
                    val i = yy * w + xx
                    s += if (weight == null) d[i] else d[i] * weight[i]
                }
                out.d[y * sw + x] = s / ((y1 - y0) * (x1 - x0))
            }
        }
        return out
    }

    private inline fun cells(gw: Int, gh: Int, on: (Int) -> Boolean): Plane {
        val out = Plane(gw, gh)
        for (i in 0 until n) if (on(i)) out.d[i / w / STEP * gw + i % w / STEP] = 1f
        return out
    }

    private fun blue(i: Int) = c[2].d[i] - c[0].d[i]

    /**
     * Cuánto cambia la máscara [sky] cuando cambia el brillo de la foto. Con eso el shader recupera, a tamaño
     * completo, las ramas más finas que un píxel de la máscara.
     */
    fun edge(sky: Plane): Plane = Filters.guided(guide, sky, 2, 0.002f).first.map { max(it, 0f) }

    companion object {
        private const val STEP = 4
        private const val ROUNDS = 4
        private const val REACH = 12

        /** Tiene que coincidir con SKY_GUIDE en common.glsl. */
        fun weigh(r: Float, g: Float, b: Float) = 0.1f * r + 0.3f * g + 0.6f * b
    }
}
