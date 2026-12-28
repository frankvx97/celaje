package app.celaje.model

/** Interpolación cúbica monótona (Fritsch–Carlson): la curva nunca se pasa de los puntos. */
object CurveMath {
    fun sample(pts: List<Pt>, n: Int = 256): FloatArray {
        val m = pts.size
        if (m < 2) return FloatArray(n) { it / (n - 1f) }
        val d = FloatArray(m - 1) { (pts[it + 1].y - pts[it].y) / (pts[it + 1].x - pts[it].x).coerceAtLeast(1e-4f) }
        val t = FloatArray(m)
        t[0] = d[0]
        t[m - 1] = d[m - 2]
        for (i in 1 until m - 1) t[i] = if (d[i - 1] * d[i] <= 0f) 0f else 2f * d[i - 1] * d[i] / (d[i - 1] + d[i])
        for (i in 0 until m - 1) {
            if (d[i] == 0f) { t[i] = 0f; t[i + 1] = 0f; continue }
            val a = t[i] / d[i]
            val b = t[i + 1] / d[i]
            val s = a * a + b * b
            if (s > 9f) {
                val k = 3f / kotlin.math.sqrt(s)
                t[i] = k * a * d[i]
                t[i + 1] = k * b * d[i]
            }
        }
        var seg = 0
        return FloatArray(n) { idx ->
            val x = idx / (n - 1f)
            when {
                x <= pts[0].x -> pts[0].y
                x >= pts[m - 1].x -> pts[m - 1].y
                else -> {
                    while (seg < m - 2 && x > pts[seg + 1].x) seg++
                    val h = (pts[seg + 1].x - pts[seg].x).coerceAtLeast(1e-4f)
                    val u = (x - pts[seg].x) / h
                    val u2 = u * u
                    val u3 = u2 * u
                    ((2 * u3 - 3 * u2 + 1) * pts[seg].y + (u3 - 2 * u2 + u) * h * t[seg] +
                        (-2 * u3 + 3 * u2) * pts[seg + 1].y + (u3 - u2) * h * t[seg + 1]).coerceIn(0f, 1f)
                }
            }
        }
    }

    /** Tabla RGBA de 256 entradas con la curva general aplicada antes que la de cada canal. */
    fun compose(c: Curves): FloatArray {
        val master = sample(c.rgb)
        val ch = listOf(sample(c.r), sample(c.g), sample(c.b))
        val out = FloatArray(256 * 4)
        for (i in 0 until 256) {
            val v = master[i] * 255f
            val lo = v.toInt().coerceIn(0, 254)
            val f = v - lo
            for (k in 0..2) out[i * 4 + k] = ch[k][lo] * (1 - f) + ch[k][lo + 1] * f
            out[i * 4 + 3] = 1f
        }
        return out
    }
}
