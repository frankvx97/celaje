package app.celaje.render

import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.Pt
import app.celaje.model.Stroke
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.sqrt

/** Mapas que produce la IA local para una foto, todos de 0 a 1 y con el mismo tamaño. */
class AiMaps(val w: Int, val h: Int, val depth: Plane, val subject: Plane, val sky: Plane, val focus: Float)

/**
 * Capa de máscara de SIZE x SIZE con dos canales: lo que se suma y lo que se resta.
 * Guarda los trazos ya pintados para no repetirlos mientras se dibuja.
 */
class MaskRaster(private val aspect: Float) {
    val buf: ByteBuffer = ByteBuffer.allocateDirect(SIZE * SIZE * 2).order(ByteOrder.nativeOrder())
    private val add = FloatArray(SIZE * SIZE)
    private val sub = FloatArray(SIZE * SIZE)
    private var kind: MaskKind? = null
    private var hadAi = false
    private var done: List<Stroke> = emptyList()

    /** Actualiza la capa y devuelve verdadero si cambió. */
    fun update(mask: Mask, ai: AiMaps?): Boolean {
        val s = mask.strokes
        val aiNow = ai != null && mask.kind.usesAi
        if (kind == mask.kind && hadAi == aiNow && done == s) return false
        val last = done.lastOrNull()
        val sameBase = kind == mask.kind && hadAi == aiNow
        var dirty = Rect4(0, 0, SIZE, SIZE)
        if (sameBase && s.size > done.size && s.subList(0, done.size) == done) {
            dirty = Rect4.EMPTY
            for (i in done.size until s.size) dirty = dirty.union(paint(s[i], 0))
        } else if (sameBase && last != null && s.size == done.size && s.last().extends(last) &&
            s.subList(0, s.size - 1) == done.subList(0, done.size - 1)
        ) {
            dirty = paint(s.last(), max(last.pts.size - 1, 0))
        } else {
            base(mask.kind, ai)
            for (st in s) paint(st, 0)
        }
        kind = mask.kind
        hadAi = aiNow
        done = s
        for (y in dirty.t until dirty.b) for (x in dirty.l until dirty.r) {
            val i = y * SIZE + x
            buf.put(i * 2, (add[i] * 255f + 0.5f).toInt().toByte())
            buf.put(i * 2 + 1, (sub[i] * 255f + 0.5f).toInt().toByte())
        }
        return true
    }

    private fun Stroke.extends(o: Stroke) =
        radius == o.radius && hardness == o.hardness && erase == o.erase && pts.size > o.pts.size &&
            pts.subList(0, o.pts.size) == o.pts

    private fun base(kind: MaskKind, ai: AiMaps?) {
        sub.fill(0f)
        val src = when (kind) {
            MaskKind.Subject, MaskKind.Background -> ai?.subject
            MaskKind.Sky -> ai?.sky
            else -> null
        }
        if (src == null) {
            add.fill(0f)
            return
        }
        val r = src.resize(SIZE, SIZE).d
        val inv = kind == MaskKind.Background
        for (i in add.indices) add[i] = (if (inv) 1f - r[i] else r[i]).coerceIn(0f, 1f)
    }

    private fun paint(s: Stroke, from: Int): Rect4 {
        // Se trabaja en unidades del lado largo para que el pincel sea redondo.
        val kx = if (aspect >= 1f) 1f else aspect
        val ky = if (aspect >= 1f) 1f / aspect else 1f
        val r = s.radius
        val inner = r * s.hardness.coerceIn(0f, 0.98f)
        var box = Rect4.EMPTY
        val pts = s.pts
        if (pts.isEmpty()) return box
        for (i in from until max(pts.size - 1, 1)) {
            val p = pts[i]
            val q = pts.getOrElse(i + 1) { p }
            box = box.union(segment(p, q, r, inner, kx, ky, s.erase))
        }
        return box
    }

    private fun segment(p: Pt, q: Pt, r: Float, inner: Float, kx: Float, ky: Float, erase: Boolean): Rect4 {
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
                val i = y * SIZE + x
                if (erase) {
                    sub[i] = max(sub[i], v)
                    add[i] = minOf(add[i], 1f - v)
                } else {
                    add[i] = max(add[i], v)
                    sub[i] = minOf(sub[i], 1f - v)
                }
            }
        }
        return Rect4(x0, y0, x1, y1)
    }

    private data class Rect4(val l: Int, val t: Int, val r: Int, val b: Int) {
        fun union(o: Rect4) = when {
            r <= l || b <= t -> o
            o.r <= o.l || o.b <= o.t -> this
            else -> Rect4(minOf(l, o.l), minOf(t, o.t), maxOf(r, o.r), maxOf(b, o.b))
        }

        companion object {
            val EMPTY = Rect4(0, 0, 0, 0)
        }
    }

    companion object {
        const val SIZE = 1024
    }
}
