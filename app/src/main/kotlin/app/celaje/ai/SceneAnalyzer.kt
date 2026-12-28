package app.celaje.ai

import ai.onnxruntime.OnnxTensor
import android.content.Context
import android.graphics.Bitmap
import app.celaje.data.Diary
import app.celaje.render.AiMaps
import app.celaje.render.Filters
import app.celaje.render.Plane
import app.celaje.render.downscale
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Detecta sujeto, profundidad y cielo en el propio teléfono, sin conexión. */
class SceneAnalyzer(context: Context, private val diary: Diary) {
    private val onnx = Onnx(context)
    private val segmenter = Segmenter(onnx)

    /** Si un análisis anterior cerró la app no se repite solo; hay que pedirlo. */
    val risky get() = diary.failures(JOB) > 0

    @Synchronized
    fun analyze(photo: Bitmap): AiMaps {
        diary.enter(JOB)
        try {
            return diary.time("Análisis de la escena") { run(photo) }.also { diary.forgive(JOB) }
        } finally {
            diary.leave()
        }
    }

    /** Lee la foto para trazar después una selección. Es lo que más tarda, así que conviene adelantarlo. */
    @Synchronized
    fun read(photo: Bitmap): Segmenter.Reading = guarded("Lectura de la foto") { segmenter.read(photo, risky) }

    /** Une en una sola máscara el contorno de todo lo que señalan las pistas; null si no se pudo trazar nada. */
    @Synchronized
    fun select(r: Segmenter.Reading, hints: List<Hint>): Plane? = guarded("Selección") {
        val found = segmenter.trace(r, hints, risky).filterNotNull()
        if (found.isEmpty()) null else Segmenter.soft(found.reduce { a, b -> a.zip(b) { x, y -> max(x, y) } })
    }

    private fun <T> guarded(label: String, work: () -> T): T {
        diary.enter(JOB)
        try {
            return diary.time(label, work)
        } finally {
            diary.leave()
        }
    }

    /** Varios contornos de lo mismo, partiendo de más o menos puntos: así se nota cuando uno se equivoca. */
    private fun outlines(r: Segmenter.Reading, from: Plane, counts: IntRange, whole: Boolean): List<Plane> {
        val hints = counts.map { Hint(null, Segmenter.spread(from, it), whole = whole) }.filter { it.inside.isNotEmpty() }
        return if (hints.isEmpty()) emptyList() else segmenter.trace(r, hints, risky).filterNotNull()
    }

    /** El primer modelo a veces pierde partes que se confunden con el fondo; el segundo las recupera. */
    private fun whole(r: Segmenter.Reading, subject: Plane): Plane {
        if (subject.d.count { it > 0.5f } < subject.d.size * 0.004f) return subject
        return Segmenter.complete(subject, outlines(r, subject, 2..6, true).map { it.resize(subject.w, subject.h) })
    }

    private fun run(photo: Bitmap): AiMaps {
        val s = min(1f, SIDE.toFloat() / max(photo.width, photo.height))
        val w = max((photo.width * s).toInt(), 16)
        val h = max((photo.height * s).toInt(), 16)
        val small = photo.downscale(w, h)
        val reading = segmenter.read(small, risky)
        val subject = whole(reading, subject(photo).resize(w, h).map { it.coerceIn(0f, 1f) })
        val rawDepth = depth(photo).resize(w, h)

        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val guide = Plane(w, h, FloatArray(w * h) {
            val c = px[it]
            ((c shr 16 and 255) * 0.2126f + (c shr 8 and 255) * 0.7152f + (c and 255) * 0.0722f) / 255f
        })
        var total = 0f
        var focus = 0f
        for (i in subject.d.indices) {
            total += subject.d[i]
            focus += subject.d[i] * rawDepth.d[i]
        }
        val hasSubject = total / subject.d.size > 0.004f
        val depth = separate(rawDepth, subject, guide)
        val sky = sky(reading, small, px, rawDepth, subject)
        return AiMaps(w, h, depth, subject, sky, if (hasSubject) focus / total else 1f)
    }

    private fun infer(name: String, photo: Bitmap, side: Int, norm: (Int, Float) -> Float): Plane {
        val input = Bitmap.createScaledBitmap(
            photo.downscale(min(photo.width, max(side, 1)), min(photo.height, max(side, 1))), side, side, true,
        )
        val px = IntArray(side * side)
        input.getPixels(px, 0, side, 0, 0, side, side)
        val n = side * side
        val data = FloatBuffer.allocate(n * 3)
        for (i in 0 until n) for (k in 0..2) data.put(k * n + i, norm(k, (px[i] shr (16 - 8 * k) and 255) / 255f))
        return onnx.open(name, risky).use { s ->
            OnnxTensor.createTensor(onnx.env, data, longArrayOf(1, 3, side.toLong(), side.toLong())).use { t ->
                s.run(mapOf(s.inputNames.first() to t), setOf(s.outputNames.first())).use { r ->
                    val b = (r[0] as OnnxTensor).floatBuffer
                    val out = FloatArray(n)
                    b.get(out)
                    Plane(side, side, out)
                }
            }
        }
    }

    private fun subject(photo: Bitmap) = infer("subject.onnx", photo, 1024) { _, v -> v - 0.5f }

    /** Cercanía relativa de 0 (lejos) a 1 (cerca). */
    private fun depth(photo: Bitmap): Plane {
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val d = infer("depth.onnx", photo, 256) { k, v -> (v - mean[k]) / std[k] }
        val lo = Filters.percentile(d.d, 0.01f)
        val hi = Filters.percentile(d.d, 0.99f)
        return d.map { ((it - lo) / (hi - lo + 1e-6f)).coerceIn(0f, 1f) }
    }

    /**
     * El mapa de profundidad es borroso y "derrama" al sujeto sobre el fondo. Aquí se reconstruye
     * el fondo que rodea al sujeto con la profundidad de sus alrededores.
     */
    private fun separate(d: Plane, subject: Plane, guide: Plane): Plane {
        val side = max(d.w, d.h)
        val k = side / 40
        val near = Filters.extreme(subject.map { if (it > 0.3f) 1f else 0f }, k, true)
        val weight = near.map { 1f - it }
        val num = d.zip(weight) { a, b -> a * b }
        val bg = Plane(d.w, d.h)
        val acc = Plane(d.w, d.h)
        for (r in intArrayOf(k / 2, k * 2, k * 6)) {
            val n = Filters.box(num, r)
            val q = Filters.box(weight, r)
            for (i in bg.d.indices) {
                val t = (1f - acc.d[i]) * (q.d[i] * 20f).coerceIn(0f, 1f)
                bg.d[i] += t * n.d[i] / max(q.d[i], 1e-5f)
                acc.d[i] += t
            }
        }
        val keep = Filters.box(weight, k / 2)
        val out = Plane(d.w, d.h, FloatArray(d.d.size) { i ->
            val back = if (acc.d[i] > 0.01f) bg.d[i] / max(acc.d[i], 0.01f) else d.d[i]
            val b = back * (1f - keep.d[i]) + d.d[i] * keep.d[i]
            b * (1f - subject.d[i]) + d.d[i] * subject.d[i]
        })
        // Alinea los bordes de profundidad con los de la imagen.
        val (a, b) = Filters.guided(guide, out, max(side / 90, 2), 0.002f)
        return Plane(d.w, d.h, FloatArray(out.d.size) { (a.d[it] * guide.d[it] + b.d[it]).coerceIn(0f, 1f) })
    }

    /**
     * Cielo. Primero se busca una región lejana, lisa y luminosa o azul que llegue al borde superior, y desde
     * ahí se traza el contorno. Una montaña clara o quemada por el sol se parece al cielo en todo menos en el
     * tono, que es más cálido.
     */
    private fun sky(r: Segmenter.Reading, small: Bitmap, px: IntArray, depth: Plane, subject: Plane): Plane {
        val s = 256f / max(small.width, small.height)
        val w = max((small.width * s).toInt(), 4)
        val h = max((small.height * s).toInt(), 4)
        val q = IntArray(w * h)
        small.downscale(w, h).getPixels(q, 0, w, 0, 0, w, h)
        fun c(i: Int, k: Int) = (q[i] shr (16 - 8 * k) and 255) / 255f
        val lum = Plane(w, h, FloatArray(w * h) { 0.2126f * c(it, 0) + 0.7152f * c(it, 1) + 0.0722f * c(it, 2) })
        val m = Filters.box(lum, 2)
        val m2 = Filters.box(lum.map { it * it }, 2)
        val d = depth.resize(w, h)
        val sub = subject.resize(w, h)
        val ok = BooleanArray(w * h) {
            val r = c(it, 0)
            val g = c(it, 1)
            val b = c(it, 2)
            val rough = sqrt(abs(m2.d[it] - m.d[it] * m.d[it]))
            val blue = b - max(r * 0.92f, g * 0.95f)
            val green = g - max(r, b)
            d.d[it] < 0.42f && rough < 0.11f && sub.d[it] < 0.5f && green < 0.03f && (lum.d[it] > 0.45f || blue > 0.04f)
        }
        /** Lo que se alcanza desde el borde superior; con [step], sin saltos de color entre vecinos. */
        fun flood(ok: BooleanArray, step: Float): Plane {
            val on = Plane(w, h)
            val stack = IntArray(w * h)
            var top = 0
            fun visit(i: Int) {
                on.d[i] = 1f
                stack[top++] = i
            }
            for (i in 0 until min(2 * w, w * h)) if (ok[i]) visit(i)
            while (top > 0) {
                val i = stack[--top]
                val x = i % w
                val y = i / w
                for (n in 0 until 4) {
                    val xx = x + intArrayOf(1, -1, 0, 0)[n]
                    val yy = y + intArrayOf(0, 0, 1, -1)[n]
                    if (xx !in 0 until w || yy !in 0 until h) continue
                    val j = yy * w + xx
                    if (on.d[j] > 0f || !ok[j]) continue
                    if (max(abs(c(i, 0) - c(j, 0)), max(abs(c(i, 1) - c(j, 1)), abs(c(i, 2) - c(j, 2)))) > step) continue
                    visit(j)
                }
            }
            return on
        }
        val broad = flood(ok, 0.07f)
        if (broad.mean() < 0.01f) return Plane(small.width, small.height)
        val cool = Filters.box(Plane(w, h, FloatArray(w * h) { c(it, 2) - c(it, 0) }), 3)
        val sure = Filters.extreme(
            flood(BooleanArray(w * h) { ok[it] && cool.d[it] > -0.012f && sqrt(abs(m2.d[it] - m.d[it] * m.d[it])) < 0.02f }, 1f), 2, false,
        )
        // En un atardecer no hay cielo frío: se parte de toda la región.
        val from = if (sure.mean() > 0.01f) sure else Filters.extreme(broad, 2, false)
        fun trace(p: Plane) = outlines(r, p, 2..4, false).let { if (it.size < 2) null else Segmenter.vote(it).resize(w, h) }
        var found = trace(from)
        // Trozos separados, como el cielo entre dos torres. Solo si son azules, para no sumar otra cosa clara.
        val rest = if (found == null) null else Filters.extreme(
            Plane(w, h, FloatArray(w * h) { if (broad.d[it] > 0f && found!!.d[it] < 0f && cool.d[it] > 0.05f) 1f else 0f }), 2, false,
        )
        if (rest != null && rest.mean() > 0.005f) trace(rest)?.let { t -> found = found!!.zip(t) { a, b -> max(a, b) } }
        val closed = (found?.let(Segmenter::soft) ?: Filters.extreme(Filters.extreme(broad, 2, true), 2, false)).resize(small.width, small.height)
        val guide = Plane(small.width, small.height, FloatArray(px.size) {
            ((px[it] shr 16 and 255) * 0.1f + (px[it] shr 8 and 255) * 0.3f + (px[it] and 255) * 0.6f) / 255f
        })
        val side = max(small.width, small.height)
        val near = Filters.gauss(Filters.extreme(closed.map { if (it > 0.5f) 1f else 0f }, side / 40, true), side / 200f)
        val dark = Filters.box(guide.map { if (it < 0.62f) 1f else 0f }, side / 32)
        val (a, b) = Filters.guided(guide, closed, side / 60, 0.0008f)
        return Plane(small.width, small.height, FloatArray(px.size) {
            val red = (px[it] shr 16 and 255) / 255f
            val blue = (px[it] and 255) / 255f
            // Entre hojas y ramas el contorno se queda corto: ahí manda el color, claro y sin tono cálido. Junto a
            // algo claro, como una montaña al sol, el color no distingue nada y se deja el contorno.
            val gap = near.d[it] * Filters.smoothstep(0.05f, 0.15f, dark.d[it]) * Filters.smoothstep(-0.04f, 0f, blue - red) * Filters.smoothstep(0.78f, 0.92f, blue)
            max(Filters.smoothstep(0.25f, 0.8f, a.d[it] * guide.d[it] + b.d[it]), gap) *
                (1f - Filters.smoothstep(0.3f, 0.7f, subject.d[it]))
        })
    }

    private companion object {
        const val SIDE = 1024
        const val JOB = "analisis"
    }
}
