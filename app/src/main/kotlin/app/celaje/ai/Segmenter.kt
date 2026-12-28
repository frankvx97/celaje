package app.celaje.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import app.celaje.model.Pt
import app.celaje.render.Filters
import app.celaje.render.Plane
import app.celaje.render.downscale
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Pistas para trazar un objeto, en coordenadas de 0 a 1. Con [whole] se prefiere el objeto entero a una de sus partes. */
data class Hint(val box: Target.Box?, val inside: List<Pt>, val outside: List<Pt> = emptyList(), val whole: Boolean = false)

/**
 * Traza el contorno exacto de un objeto a partir de puntos o de una caja, en el propio teléfono.
 * Primero se lee la foto una vez y después cada pista cuesta muy poco.
 */
class Segmenter(private val onnx: Onnx) {
    /** La foto ya leída por el modelo. */
    class Reading(val w: Int, val h: Int, internal val data: FloatArray)

    fun read(photo: Bitmap, safe: Boolean): Reading {
        val k = SIDE.toFloat() / max(photo.width, photo.height)
        val w = (photo.width * k).roundToInt().coerceIn(16, SIDE)
        val h = (photo.height * k).roundToInt().coerceIn(16, SIDE)
        val small = photo.downscale(min(w, photo.width), min(h, photo.height)).let {
            if (it.width == w && it.height == h) it else Bitmap.createScaledBitmap(it, w, h, true)
        }
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val data = FloatBuffer.allocate(w * h * 3)
        for (i in px.indices) for (c in 0..2) data.put(i * 3 + c, (px[i] shr (16 - 8 * c) and 255).toFloat())
        return onnx.open("trace-encoder.onnx", safe).use { s ->
            OnnxTensor.createTensor(onnx.env, data, longArrayOf(h.toLong(), w.toLong(), 3)).use { t ->
                s.run(mapOf(s.inputNames.first() to t)).use { r ->
                    val b = (r[0] as OnnxTensor).floatBuffer
                    Reading(w, h, FloatArray(b.remaining()).also(b::get))
                }
            }
        }
    }

    /** Un contorno por pista: positivo dentro, negativo fuera. Null donde el modelo no está seguro. */
    fun trace(r: Reading, hints: List<Hint>, safe: Boolean): List<Plane?> =
        onnx.open("trace-decoder.onnx", safe).use { s -> hints.map { run(s, r, it) } }

    private fun run(s: OrtSession, r: Reading, h: Hint): Plane? {
        val pts = ArrayList<Triple<Float, Float, Float>>()
        fun add(x: Float, y: Float, label: Float) { pts += Triple(x * r.w, y * r.h, label) }
        h.inside.forEach { add(it.x, it.y, 1f) }
        h.outside.forEach { add(it.x, it.y, 0f) }
        if (h.box != null) {
            add(h.box.l, h.box.t, 2f)
            add(h.box.r, h.box.b, 3f)
        } else pts += Triple(0f, 0f, -1f)
        val n = pts.size.toLong()
        val env = onnx.env
        fun tensor(d: FloatArray, vararg shape: Long) = OnnxTensor.createTensor(env, FloatBuffer.wrap(d), shape)
        val inputs = mapOf(
            "image_embeddings" to tensor(r.data, 1, 256, 64, 64),
            "point_coords" to tensor(FloatArray(pts.size * 2) { if (it % 2 == 0) pts[it / 2].first else pts[it / 2].second }, 1, n, 2),
            "point_labels" to tensor(FloatArray(pts.size) { pts[it].third }, 1, n),
            "mask_input" to tensor(FloatArray(256 * 256), 1, 1, 256, 256),
            "has_mask_input" to tensor(FloatArray(1), 1),
            "orig_im_size" to tensor(floatArrayOf(r.h.toFloat(), r.w.toFloat()), 2),
        )
        try {
            s.run(inputs, setOf("masks", "iou_predictions")).use { out ->
                val scores = (out["iou_predictions"].get() as OnnxTensor).floatBuffer
                // La primera respuesta es la más fiel a las pistas y la última, la que abarca más.
                val pick = if (h.whole) 3 else 0
                if (scores.get(pick) < SURE) return null
                val b = (out["masks"].get() as OnnxTensor).floatBuffer
                val d = FloatArray(r.w * r.h)
                b.position(pick * d.size)
                b.get(d)
                return Plane(r.w, r.h, d)
            }
        } finally {
            inputs.values.forEach { it.close() }
        }
    }

    companion object {
        const val SIDE = 1024
        private const val SURE = 0.6f

        /** De la salida del modelo a una máscara de 0 a 1 con un borde de un par de píxeles. */
        fun soft(p: Plane) = p.map { 1f / (1f + exp(-it.coerceIn(-20f, 20f))) }

        /** Lo que indica la mayoría de varios contornos del mismo tamaño. */
        fun vote(traces: List<Plane>): Plane {
            val votes = FloatArray(traces.size)
            return Plane(traces[0].w, traces[0].h, FloatArray(traces[0].d.size) { i ->
                for (k in votes.indices) votes[k] = traces[k].d[i]
                votes.sort()
                votes[votes.size / 2]
            })
        }

        /**
         * Agrega a [subject] las partes grandes del mismo objeto que faltan, como un pantalón oscuro
         * sobre un fondo oscuro. [traces] son varios contornos del objeto completo: solo cuenta lo que
         * indica la mayoría. El detalle fino que ya tenía (pelo, dedos) no se toca.
         */
        fun complete(subject: Plane, traces: List<Plane>): Plane {
            if (traces.size < 3) return subject
            val whole = vote(traces)
            var core = 0
            var covered = 0
            for (i in subject.d.indices) if (subject.d[i] > 0.5f) {
                core++
                if (whole.d[i] > 0f) covered++
            }
            // Si no reconoce lo que ya estaba seleccionado, está mirando otra cosa.
            if (core == 0 || covered < core * 0.7f) return subject
            val side = max(subject.w, subject.h)
            val rim = max(side / 80, 1)
            val near = Filters.extreme(subject.map { if (it > 0.3f) 1f else 0f }, rim, true)
            val missing = whole.zip(near) { v, n -> if (v > 0f && n < 0.5f) 1f else 0f }
            val seed = Filters.extreme(missing, max(side / 250, 1), false)
            val area = seed.d.sum()
            if (area < core * 0.02f || area > core * 1.5f) return subject
            val reach = Filters.gauss(Filters.extreme(seed, rim * 6, true), side / 300f)
            val add = soft(whole)
            return Plane(subject.w, subject.h, FloatArray(subject.d.size) { max(subject.d[it], add.d[it] * reach.d[it]) })
        }

        /** [n] puntos repartidos por la máscara, siempre los mismos para la misma máscara. */
        fun spread(mask: Plane, n: Int): List<Pt> {
            val step = max(max(mask.w, mask.h) / 170, 1)
            val xs = ArrayList<Float>()
            val ys = ArrayList<Float>()
            for (y in 0 until mask.h step step) for (x in 0 until mask.w step step) if (mask.d[y * mask.w + x] > 0.8f) {
                xs += (x + 0.5f) / mask.w
                ys += (y + 0.5f) / mask.h
            }
            if (xs.size < n * 4) return emptyList()
            val wide = xs.max() - xs.min() > ys.max() - ys.min()
            val order = xs.indices.sortedBy { if (wide) xs[it] else ys[it] }
            val cx = FloatArray(n) { xs[order[(it * 2 + 1) * order.size / (n * 2)]] }
            val cy = FloatArray(n) { ys[order[(it * 2 + 1) * order.size / (n * 2)]] }
            fun dist(i: Int, x: Float, y: Float) = (xs[i] - x) * (xs[i] - x) + (ys[i] - y) * (ys[i] - y)
            repeat(10) {
                val sum = Array(n) { FloatArray(3) }
                for (i in xs.indices) {
                    val s = sum[(0 until n).minBy { dist(i, cx[it], cy[it]) }]
                    s[0] += xs[i]; s[1] += ys[i]; s[2]++
                }
                for (k in 0 until n) if (sum[k][2] > 0f) {
                    cx[k] = sum[k][0] / sum[k][2]
                    cy[k] = sum[k][1] / sum[k][2]
                }
            }
            // El centro de un grupo puede caer fuera de la máscara: se usa el punto real más cercano.
            return (0 until n).map { k -> xs.indices.minBy { dist(it, cx[k], cy[k]) }.let { Pt(xs[it], ys[it]) } }
        }
    }
}
