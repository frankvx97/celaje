package app.celaje.render

import app.celaje.model.Crop
import app.celaje.model.Pt
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Matriz 3x3 por filas. */
class Mat3(val m: DoubleArray) {
    operator fun times(o: Mat3): Mat3 {
        val r = DoubleArray(9)
        for (i in 0..2) for (j in 0..2) for (k in 0..2) r[i * 3 + j] += m[i * 3 + k] * o.m[k * 3 + j]
        return Mat3(r)
    }

    fun map(x: Float, y: Float): Pt {
        val w = m[6] * x + m[7] * y + m[8]
        return Pt(((m[0] * x + m[1] * y + m[2]) / w).toFloat(), ((m[3] * x + m[4] * y + m[5]) / w).toFloat())
    }

    fun weight(x: Float, y: Float) = m[6] * x + m[7] * y + m[8]

    fun inverse(): Mat3 {
        val (a, b, c) = m
        val d = m[3]; val e = m[4]; val f = m[5]; val g = m[6]; val h = m[7]; val i = m[8]
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        val k = if (abs(det) < 1e-12) 0.0 else 1 / det
        return Mat3(
            doubleArrayOf(
                (e * i - f * h) * k, (c * h - b * i) * k, (b * f - c * e) * k,
                (f * g - d * i) * k, (a * i - c * g) * k, (c * d - a * f) * k,
                (d * h - e * g) * k, (b * g - a * h) * k, (a * e - b * d) * k,
            ),
        )
    }

    /** Orden por columnas, como lo pide OpenGL. */
    fun columnMajor() = FloatArray(9) { m[(it % 3) * 3 + it / 3].toFloat() }

    companion object {
        fun of(vararg v: Double) = Mat3(v)
    }
}

/** Relaciona el encuadre final con la foto original. Las coordenadas van de 0 a 1 con y hacia abajo. */
object Geometry {
    /** Tamaño de la foto ya girada en pasos de 90°. */
    fun frame(srcW: Int, srcH: Int, c: Crop): Pair<Float, Float> =
        if (c.quarter % 2 == 0) srcW.toFloat() to srcH.toFloat() else srcH.toFloat() to srcW.toFloat()

    fun outputSize(srcW: Int, srcH: Int, c: Crop): Pair<Float, Float> {
        val (fw, fh) = frame(srcW, srcH, c)
        return (fw * c.w).coerceAtLeast(1f) to (fh * c.h).coerceAtLeast(1f)
    }

    /** Transforma coordenadas de salida en coordenadas de la foto original. */
    fun outToSrc(srcW: Int, srcH: Int, c: Crop): Mat3 {
        val (fw0, fh0) = frame(srcW, srcH, c)
        val fw = fw0.toDouble()
        val fh = fh0.toDouble()
        val crop = Mat3.of(c.w.toDouble(), 0.0, c.l.toDouble(), 0.0, c.h.toDouble(), c.t.toDouble(), 0.0, 0.0, 1.0)
        val center = Mat3.of(fw, 0.0, -fw / 2, 0.0, fh, -fh / 2, 0.0, 0.0, 1.0)
        val a = Math.toRadians(-c.angle.toDouble())
        val rot = Mat3.of(cos(a), -sin(a), 0.0, sin(a), cos(a), 0.0, 0.0, 0.0, 1.0)
        val persp = Mat3.of(
            1.0, 0.0, 0.0,
            0.0, 1.0, 0.0,
            c.perspH / 100.0 * 0.7 / fw, c.perspV / 100.0 * 0.7 / fh, 1.0,
        )
        val norm = Mat3.of(1 / fw, 0.0, 0.5, 0.0, 1 / fh, 0.5, 0.0, 0.0, 1.0)
        val flip = Mat3.of(
            if (c.flipH) -1.0 else 1.0, 0.0, if (c.flipH) 1.0 else 0.0,
            0.0, if (c.flipV) -1.0 else 1.0, if (c.flipV) 1.0 else 0.0,
            0.0, 0.0, 1.0,
        )
        val quarter = when (((c.quarter % 4) + 4) % 4) {
            1 -> Mat3.of(0.0, 1.0, 0.0, -1.0, 0.0, 1.0, 0.0, 0.0, 1.0)
            2 -> Mat3.of(-1.0, 0.0, 1.0, 0.0, -1.0, 1.0, 0.0, 0.0, 1.0)
            3 -> Mat3.of(0.0, -1.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)
            else -> Mat3.of(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        }
        return quarter * flip * norm * persp * rot * center * crop
    }

    /** Verdadero si el encuadre queda completo dentro de la foto. */
    fun fits(srcW: Int, srcH: Int, c: Crop): Boolean {
        val m = outToSrc(srcW, srcH, c)
        // Solo el error de redondeo: con más, asomaría una línea negra en el borde de la foto exportada.
        val e = 1e-5f
        for (p in CORNERS) {
            if (m.weight(p.x, p.y) <= 0.05) return false
            val q = m.map(p.x, p.y)
            if (q.x < -e || q.y < -e || q.x > 1 + e || q.y > 1 + e) return false
        }
        return true
    }

    /** El encuadre sin nada fuera de la foto. Los guardados por versiones anteriores podían salirse un 0,1 %. */
    fun settle(srcW: Int, srcH: Int, c: Crop): Crop = when {
        fits(srcW, srcH, c) -> c
        c.angle == 0f && c.perspV == 0f && c.perspH == 0f ->
            c.copy(l = c.l.coerceIn(0f, 1f), t = c.t.coerceIn(0f, 1f), r = c.r.coerceIn(0f, 1f), b = c.b.coerceIn(0f, 1f))
        else -> shrinkToFit(srcW, srcH, c)
    }

    /**
     * Lo más lejos que se puede llevar el encuadre de [from] hacia [to] sin salirse de la foto. Con [slide], lo que
     * no cabe en un sentido no frena el otro: el encuadre resbala por el borde. Sin él se conserva la proporción.
     */
    fun approach(srcW: Int, srcH: Int, from: Crop, to: Crop, slide: Boolean): Crop {
        fun toward(a: Crop, b: Crop): Crop {
            if (fits(srcW, srcH, b)) return b
            fun mix(s: Float) = b.copy(l = a.l + (b.l - a.l) * s, t = a.t + (b.t - a.t) * s, r = a.r + (b.r - a.r) * s, b = a.b + (b.b - a.b) * s)
            var lo = 0f
            var hi = 1f
            repeat(16) {
                val mid = (lo + hi) / 2
                if (fits(srcW, srcH, mix(mid))) lo = mid else hi = mid
            }
            return if (lo == 0f) a else mix(lo)
        }
        val near = toward(from, to)
        if (!slide || near == to) return near
        val side = toward(near, near.copy(l = to.l, r = to.r))
        return toward(side, side.copy(t = to.t, b = to.b))
    }

    /** Reduce el encuadre alrededor de su centro hasta que no asome ninguna esquina vacía. */
    fun shrinkToFit(srcW: Int, srcH: Int, c: Crop): Crop {
        if (fits(srcW, srcH, c)) return c
        fun at(s: Float, center: Float): Crop {
            // center = 0 conserva el centro del encuadre; 1 lo lleva al centro de la foto.
            val cx = (c.l + c.r) / 2 * (1 - center) + 0.5f * center
            val cy = (c.t + c.b) / 2 * (1 - center) + 0.5f * center
            val hw = c.w / 2 * s
            val hh = c.h / 2 * s
            return c.copy(l = cx - hw, t = cy - hh, r = cx + hw, b = cy + hh)
        }
        for (center in listOf(0f, 0.5f, 1f)) {
            if (!fits(srcW, srcH, at(0.1f, center))) continue
            var lo = 0.1f
            var hi = 1f
            repeat(18) {
                val mid = (lo + hi) / 2
                if (fits(srcW, srcH, at(mid, center))) lo = mid else hi = mid
            }
            return at(lo, center)
        }
        return at(0.1f, 1f)
    }

    /** El encuadre más grande y centrado con la proporción pedida (ancho/alto en píxeles). */
    fun cropForRatio(srcW: Int, srcH: Int, c: Crop, ratio: Float?): Crop {
        val (fw, fh) = frame(srcW, srcH, c)
        val full = if (ratio == null) c.copy(l = 0f, t = 0f, r = 1f, b = 1f) else {
            val w = minOf(1f, ratio * fh / fw)
            val h = minOf(1f, fw / (ratio * fh))
            c.copy(l = 0.5f - w / 2, t = 0.5f - h / 2, r = 0.5f + w / 2, b = 0.5f + h / 2)
        }
        return shrinkToFit(srcW, srcH, full)
    }

    /** Gira 90° a la derecha llevando el encuadre consigo. */
    fun rotateRight(c: Crop): Crop =
        c.copy(
            l = 1 - c.b, t = c.l, r = 1 - c.t, b = c.r,
            quarter = (c.quarter + 1) % 4,
            flipH = c.flipV, flipV = c.flipH,
            perspV = c.perspH, perspH = -c.perspV,
        )

    private val CORNERS = listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(0f, 1f), Pt(1f, 1f))
}
