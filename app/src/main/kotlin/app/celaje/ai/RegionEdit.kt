package app.celaje.ai

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import app.celaje.R
import app.celaje.render.Filters
import app.celaje.render.Plane
import app.celaje.render.Relight
import app.celaje.render.downscale
import app.celaje.str
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Recorta la parte de la foto que hace falta enviar y convierte la respuesta en una capa que encaja en ella. */
object RegionEdit {
    const val SEND = 1536
    private const val MEASURE = 384
    private val COMMON = listOf("1:1", "3:2", "2:3", "4:3", "3:4", "16:9", "9:16")

    /**
     * Lo que se envía a un modelo. [window] es la ventana en píxeles de la foto e [inner] la parte de
     * [photo] que ocupa; difieren cuando hubo que rellenar para llegar a una proporción admitida.
     */
    class Frame(
        val photo: Bitmap, val marked: Bitmap?, val mask: Bitmap?, val ratio: String, val window: Rect, val inner: Rect,
        /** Tamaño de la foto completa. */
        val fullW: Int, val fullH: Int,
        /** El cambio altera la luz de toda la escena, no solo la zona. */
        val light: Boolean = false,
    ) {
        /** Las imágenes que ocupan un lugar entre las que admite el modelo. */
        val sent get() = listOfNotNull(photo, marked)
    }

    /** Las imágenes adjuntas que caben en lo que admite el modelo, empezando por las más importantes. */
    fun fitting(model: Recommended, frame: Frame, extras: List<Extra>): List<Extra> =
        extras.sortedBy { it.role }.take(max(model.info.references - frame.sent.size, 0))

    /** El pedido, o lo que se entiende cuando no se escribió nada. */
    fun wish(text: String, extras: List<Extra>) = text.ifBlank {
        if (extras.any { it.role == Extra.Role.Notes || it.marked }) "do what the user's hand-drawn notes ask for"
        else if (extras.any { it.role == Extra.Role.Reference }) "make what is marked look the way it does in the reference images"
        else if (extras.isNotEmpty()) "bring back what is marked the way it is in the original photo"
        else "remove what is marked and fill in the natural background"
    }

    /**
     * Si la zona señala algo distinto del sujeto y solo lo roza. Un mapa puede tomar por sujeto justo lo que
     * se quiere cambiar, como un poste en un paisaje: entonces no hay que protegerlo.
     */
    fun apart(zone: Bitmap, subject: Plane): Boolean {
        val z = zonePlane(zone, RectF(0f, 0f, zone.width.toFloat(), zone.height.toFloat()), subject.w, subject.h)
        var both = 0f
        for (i in z.d.indices) both += min(z.d[i], subject.d[i])
        return both < 0.5f * min(z.d.sum(), subject.d.sum())
    }

    /** Cuánto puede salirse el cambio de la zona. */
    enum class Reach {
        /** Nada: la zona es el borde. */
        Exact,
        /** Un poco: la zona es una parte reconocida, como el fondo, con un contorno imperfecto. */
        Near,
        /** Hasta donde llegue el cambio: la zona solo señala el lugar. */
        Guide,
    }

    /**
     * Resultado listo para usarse como capa: imagen y máscara de la misma ventana. [light] es el cambio de luz
     * para toda la foto, que va debajo de la imagen.
     */
    class Patch(val image: Bitmap, val mask: Bitmap, val window: RectF, val light: Relight? = null)

    /**
     * [zone] es una máscara de toda la foto (canal alfa) a cualquier tamaño; null para la foto completa.
     * Con [light] se envía la foto entera, para que la luz cambie pareja.
     */
    fun frame(photo: Bitmap, zone: Bitmap?, model: Recommended, reach: Reach = Reach.Exact, light: Boolean = false): Frame {
        val need = if (zone == null || light) Rect(0, 0, photo.width, photo.height) else context(zone, photo.width, photo.height, reach)
        val ratios = model.info.ratios.ifEmpty { COMMON }
        val (ratio, window) = fit(need, photo.width, photo.height, ratios)
        val k = min(1f, SEND.toFloat() / max(window.width(), window.height()))
        val w = max((window.width() * k).roundToInt(), 1)
        val h = max((window.height() * k).roundToInt(), 1)
        val cut = Bitmap.createBitmap(photo, window.left, window.top, window.width(), window.height())
        // Nunca se comparte la imagen recibida: quien la prestó puede liberarla.
        val crop = cut.downscale(w, h).let { if (it === photo) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        if (crop !== cut && cut !== photo) cut.recycle()
        val (padded, inner) = pad(crop, OpenRouter.ratio(ratio)!!)
        if (zone == null) return Frame(padded, null, null, ratio, window, inner, photo.width, photo.height, light)
        val src = zoneRect(zone, window, photo.width, photo.height)
        fun over(base: Bitmap, zone: Bitmap, color: Int): Bitmap {
            val tint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }
            Canvas(base).apply {
                save()
                translate(inner.left.toFloat(), inner.top.toFloat())
                scale(inner.width() / src.width(), inner.height() / src.height())
                translate(-src.left, -src.top)
                clipRect(src)
                drawBitmap(zone, 0f, 0f, tint)
                restore()
            }
            return base
        }
        val strict = model.maskProvider != null
        return Frame(
            padded,
            if (!strict && model.info.references >= 2) over(padded.copy(Bitmap.Config.ARGB_8888, true), zone, 0xFFFF2020.toInt()) else null,
            // La luz de toda la escena no cabe en una máscara: ese modelo recibe la foto y el pedido.
            if (strict && !light) over(Bitmap.createBitmap(padded.width, padded.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }, if (reach == Reach.Exact) zone else grow(zone), Color.WHITE) else null,
            ratio, window, inner, photo.width, photo.height, light,
        )
    }

    /** Con máscara estricta el modelo no puede completar lo que quedó a medio pintar: se le da holgura. */
    private fun grow(zone: Bitmap): Bitmap {
        val p = pixels(zone)
        val a = Plane(p.w, p.h, FloatArray(p.px.size) { (p.px[it] ushr 24) / 255f })
        return alpha(Filters.extreme(a, max(p.w, p.h) / 60, true))
    }

    /** La foto con la zona teñida de rojo, para que el modelo que interpreta vea dónde se pintó. */
    fun tint(photo: Bitmap, zone: Bitmap): Bitmap = photo.copy(Bitmap.Config.ARGB_8888, true).also {
        val p = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(0x80FF2020.toInt(), PorterDuff.Mode.SRC_IN) }
        Canvas(it).drawBitmap(zone, null, Rect(0, 0, it.width, it.height), p)
    }

    /**
     * Máscara para una capa que ocupa [window] (de 0 a 1), tomada de un mapa de toda la foto o de la
     * máscara [own] de la misma capa. Sin nada, muestra la ventana completa.
     */
    fun layerMask(window: RectF, own: Bitmap?, map: Plane?, inverse: Boolean): Bitmap {
        val w = own?.width ?: MEASURE
        val h = own?.height ?: MEASURE
        val base = own?.let(::pixels)
        val part = map?.let { sample(it, window, w, h) }
        val out = edges(w, h, window.left > 0.001f, window.top > 0.001f, window.right < 0.999f, window.bottom < 0.999f)
        for (i in out.d.indices) {
            if (base != null) out.d[i] = min(out.d[i], (base.px[i] ushr 24) / 255f)
            if (part != null) out.d[i] *= if (inverse) 1f - part.d[i] else part.d[i]
        }
        return alpha(out)
    }

    /** La parte de un mapa de toda la foto que cae en [window] (de 0 a 1). */
    private fun sample(map: Plane, window: RectF, w: Int, h: Int) = Plane(w, h, FloatArray(w * h) { i ->
        val x = ((window.left + (i % w + 0.5f) / w * window.width()) * map.w - 0.5f).coerceIn(0f, map.w - 1f)
        val y = ((window.top + (i / w + 0.5f) / h * window.height()) * map.h - 0.5f).coerceIn(0f, map.h - 1f)
        val x1 = min(x.toInt() + 1, map.w - 1)
        val y1 = min(y.toInt() + 1, map.h - 1)
        fun row(r: Int) = map.d[r * map.w + x.toInt()] * (1 - x % 1f) + map.d[r * map.w + x1] * (x % 1f)
        row(y.toInt()) * (1 - y % 1f) + row(y1) * (y % 1f)
    })

    /** [detail] es el pedido ya interpretado; con [reach] distinto de exacto, el área es una pista. */
    fun prompt(wish: String, frame: Frame, reach: Reach = Reach.Exact, detail: String = "", extras: List<Extra> = emptyList()): String {
        val same = "Keep the framing, perspective, scale and everything not mentioned exactly as they are. The result must be " +
            "indistinguishable from a real photograph taken with the same camera, matching light, texture and grain. Match the sharpness " +
            "of the immediate surroundings: whatever you add to an out-of-focus part of the photo must be just as blurred, and areas " +
            "that are blurred now must stay blurred. The result must also make physical sense: nothing may float, end abruptly or " +
            "rest on something that is gone, and shadows and reflections must agree with what is in the scene." +
            if (!frame.light) "" else " This change affects the light of the whole scene: let the exposure, haze, contrast and color of " +
                "everything else, people included, adapt evenly, so that the entire photo looks taken in a single shot. Only the light " +
                "adapts: faces, identity, expression, pose, clothes and shapes stay the same."
        val ask = wish(wish, extras) + if (detail.isBlank()) "" else "\nHow to do it in this photo: $detail"
        val rough = reach != Reach.Exact
        val more = if (extras.isEmpty()) "" else " " + Extra.explain(extras, frame.sent.size)
        return when {
            frame.marked != null -> "The first image is the photo to edit. The second image is the same photo with the target area " +
                "tinted red, only to show where to work. " +
                (if (rough) "The tint is a rough hint, not a border: change the whole object or area it points at, up to its natural " +
                    "edges, with whatever depended on it, and leave alone anything else it happens to cover. Return the first image with this change applied, "
                else "Return the first image with this change applied only inside that area, ") +
                "with no trace of red. $same$more Requested change: $ask"
            frame.mask != null -> "Edit only the masked area of ${if (extras.isEmpty()) "this photo" else "the first image, the photo to edit"}. $same$more Requested change: $ask"
            else -> "Edit ${if (extras.isEmpty()) "this photo" else "the first image, the photo to edit"}. $same$more Requested change: $ask"
        }
    }

    /**
     * Integra la respuesta: la alinea, iguala su color en el contorno y prepara la máscara. Si la
     * zona no es exacta, la máscara sigue lo que de verdad cambió. [keep] es un mapa de toda la foto con
     * lo que no debe cambiar, como la persona cuando se pide otro cielo. Si el cambio altera la luz de la
     * escena, la luz se separa de lo que cambió de contenido, para que lo demás conserve el detalle de la foto;
     * [subject] es el mapa de la persona, cuya luz puede cambiar distinto.
     */
    fun patch(zone: Bitmap?, reach: Reach, frame: Frame, result: Bitmap, keep: Plane? = null, subject: Plane? = null): Patch {
        val cut = unpad(result, frame.inner, frame.photo.width, frame.photo.height)
        val win = frame.window
        val size = RectF(
            win.left / frame.fullW.toFloat(), win.top / frame.fullH.toFloat(), win.right / frame.fullW.toFloat(), win.bottom / frame.fullH.toFloat(),
        )
        // Nunca más grande que la parte de la foto que cubre.
        val k = min(max(cut.width, cut.height).toFloat() / max(win.width(), win.height()), 1f)
        val w = max((win.width() * k).roundToInt(), 1)
        val h = max((win.height() * k).roundToInt(), 1)
        if (zone == null && !frame.light) {
            val full = Bitmap.createBitmap(MEASURE, max(MEASURE * h / w, 1), Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            return Patch(cut.downscale(w, h), full, size)
        }

        val m = MEASURE.toFloat() / max(w, h)
        val mw = max((w * m).roundToInt(), 8)
        val mh = max((h * m).roundToInt(), 8)
        val inner = Bitmap.createBitmap(frame.photo, frame.inner.left, frame.inner.top, frame.inner.width(), frame.inner.height())
        val sent = pixels(inner.downscale(mw, mh))
        val feather = max(mw, mh) / 130f
        // Si cambia la luz de toda la foto, no hay una zona: lo que cambió de contenido se descubre al comparar.
        val drawn = if (zone == null) Plane(mw, mh) else zonePlane(zone, zoneRect(zone, win, frame.fullW, frame.fullH), mw, mh)
        // Una zona aproximada crece antes de suavizarse, para que el original no se trasluzca en su borde.
        val hard = if (reach != Reach.Exact) Filters.extreme(drawn, (feather * 1.5f).roundToInt(), true) else drawn
        val soft = Filters.gauss(hard, feather)
        val answer = pixels(cut.downscale(mw, mh))
        // Se alinea con la luz general ya igualada: si no, una foto que se oscurece entera no tendría con qué compararse.
        val mix = if (frame.light) Blend.mix(sent, answer) else null
        val shift = Blend.align(mix?.let { Blend.mixed(sent, it) } ?: sent, answer, soft)

        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // Si el resultado movido no llega a algún borde, sigue en espejo: la foto de antes asomaría como un marco.
        val whole = BitmapShader(cut.downscale(w, h), Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        whole.setLocalMatrix(
            Matrix().apply {
                postTranslate(-w * (0.5f + shift.dx), -h * (0.5f + shift.dy))
                postScale(1f / shift.scale, 1f / shift.scale)
                postTranslate(w * 0.5f, h * 0.5f)
            },
        )
        Canvas(image).drawPaint(Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = whole })
        val after = pixels(image.downscale(mw, mh))
        val light = mix?.let { Blend.light(sent, after, it, subject?.let { m -> sample(m, size, mw, mh) }, known(mw, mh, shift)) }
        // Con la luz ya igualada, lo que todavía difiere es lo que cambió de contenido.
        val before = light?.let { Blend.lit(sent, it) } ?: sent
        val field = Blend.colorField(before, after, soft)
        correct(image, field)
        val limit = when (reach) {
            Reach.Exact -> null
            Reach.Near -> Filters.gauss(Filters.extreme(hard, max(mw, mh) / 26, true), feather * 2)
            Reach.Guide -> inside(frame, mw, mh)
        }
        val kept = keep?.let { sample(it, size, mw, mh) }
        if (limit != null && kept != null) {
            // Se protege el interior; el contorno queda libre para que el pelo se integre con lo nuevo. Ese margen
            // es más angosto donde no asoma un fondo quemado, para que una cara pequeña no quede a medias.
            val core = Filters.extreme(kept, max(mw, mh) / 48, false)
            val slim = Filters.extreme(kept, max(mw, mh) / 128, false)
            val bright = Filters.extreme(sent.luma(), 1, true)
            for (i in core.d.indices) core.d[i] = max(core.d[i], slim.d[i] * (1f - Filters.smoothstep(215f, 240f, bright.d[i])))
            val safe = Filters.gauss(core, feather)
            for (i in limit.d.indices) limit.d[i] *= 1f - safe.d[i].coerceIn(0f, 1f)
        }
        val mask = if (limit == null) soft else follow(before, after, field, soft.takeIf { zone != null }, limit, shift)
        return Patch(image, alpha(mask), size, light)
    }

    /** Las columnas (o filas), de [n], a las que llega el resultado después de moverlo. */
    private fun reached(n: Int, d: Float, scale: Float): IntRange {
        val from = (0.5f + (-0.5f - d) / scale) * n
        val to = (0.5f + (0.5f - d) / scale) * n
        return ceil(from - 0.01f).toInt().coerceIn(0, n - 1)..(floor(to + 0.01f).toInt() - 1).coerceIn(0, n - 1)
    }

    private fun known(w: Int, h: Int, shift: Blend.Shift): Plane {
        val xs = reached(w, shift.dx, shift.scale)
        val ys = reached(h, shift.dy, shift.scale)
        return Plane(w, h, FloatArray(w * h) { if (it % w in xs && it / w in ys) 1f else 0f })
    }

    /**
     * [Blend.follow], sin tomar por un cambio la franja en espejo adonde no llegó el resultado movido. Ahí la
     * máscara repite la del punto más cercano al que sí llegó.
     */
    private fun follow(before: Blend.Pixels, after: Blend.Pixels, field: Array<Plane>, guide: Plane?, limit: Plane, shift: Blend.Shift): Plane {
        val w = before.w
        val xs = reached(w, shift.dx, shift.scale)
        val ys = reached(before.h, shift.dy, shift.scale)
        fun missing(i: Int) = i % w !in xs || i / w !in ys
        val seen = Blend.Pixels(w, before.h, IntArray(after.px.size) { i ->
            if (!missing(i)) after.px[i] else (0..2).fold(255 shl 24) { c, n ->
                val s = 16 - 8 * n
                c or (((before.px[i] shr s and 255) - field[n].d[i]).roundToInt().coerceIn(0, 255) shl s)
            }
        })
        val mask = Blend.follow(before, seen, field, guide, limit)
        return Plane(w, before.h, FloatArray(mask.d.size) { i ->
            if (missing(i)) min(mask.d[(i / w).coerceIn(ys) * w + (i % w).coerceIn(xs)], limit.d[i]) else mask.d[i]
        })
    }

    /** 1 en toda la ventana, con un desvanecido en los lados que no son el borde de la foto: ahí no puede haber corte. */
    private fun inside(f: Frame, w: Int, h: Int) =
        edges(w, h, f.window.left > 0, f.window.top > 0, f.window.right < f.fullW, f.window.bottom < f.fullH)

    private fun edges(w: Int, h: Int, left: Boolean, top: Boolean, right: Boolean, bottom: Boolean): Plane {
        val fade = max(w, h) * 0.05f
        fun ramp(near: Boolean, d: Float) = if (near) Filters.smoothstep(0f, fade, d) else 1f
        return Plane(w, h, FloatArray(w * h) {
            val x = it % w + 0.5f
            val y = it / w + 0.5f
            ramp(left, x) * ramp(right, w - x) * ramp(top, y) * ramp(bottom, h - y)
        })
    }

    /** Suma a la imagen una corrección de color de baja resolución. */
    private fun correct(b: Bitmap, field: Array<Plane>) {
        val row = IntArray(b.width)
        val f = field[0]
        val xs = FloatArray(b.width) { ((it + 0.5f) * f.w / b.width - 0.5f).coerceIn(0f, f.w - 1f) }
        for (y in 0 until b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            val v = ((y + 0.5f) * f.h / b.height - 0.5f).coerceIn(0f, f.h - 1f)
            val y0 = v.toInt()
            val y1 = min(y0 + 1, f.h - 1)
            val fy = v - y0
            for (x in row.indices) {
                val x0 = xs[x].toInt()
                val x1 = min(x0 + 1, f.w - 1)
                val fx = xs[x] - x0
                val c = row[x]
                var out = 255 shl 24
                for (n in 0..2) {
                    val d = field[n].d
                    val add = (d[y0 * f.w + x0] * (1 - fx) + d[y0 * f.w + x1] * fx) * (1 - fy) + (d[y1 * f.w + x0] * (1 - fx) + d[y1 * f.w + x1] * fx) * fy
                    val s = 16 - 8 * n
                    out = out or (((c shr s and 255) + add + 0.5f).toInt().coerceIn(0, 255) shl s)
                }
                row[x] = out
            }
            b.setPixels(row, 0, b.width, 0, y, b.width, 1)
        }
    }

    /** Zona marcada más un margen, para que el modelo entienda la escena. */
    fun context(zone: Bitmap, w: Int, h: Int, reach: Reach = Reach.Exact): Rect {
        val px = IntArray(zone.width * zone.height)
        zone.getPixels(px, 0, zone.width, 0, 0, zone.width, zone.height)
        var l = zone.width
        var t = zone.height
        var r = 0
        var b = 0
        for (i in px.indices) if (px[i] ushr 24 > 20) {
            val x = i % zone.width
            val y = i / zone.width
            l = min(l, x); r = max(r, x + 1); t = min(t, y); b = max(b, y + 1)
        }
        if (r <= l) throw AiException(str(R.string.error_zone_empty))
        val kx = w / zone.width.toFloat()
        val ky = h / zone.height.toFloat()
        val grow = max(max((r - l) * kx, (b - t) * ky) * (if (reach == Reach.Guide) 0.5f else 0.4f), min(w, h) * (if (reach == Reach.Guide) 0.18f else 0.14f))
        // Si casi llega al borde de la foto, llega: no debe quedar una franja sin cambiar.
        val snap = if (reach == Reach.Guide) min(w, h) * 0.12f else 0f
        fun low(v: Float) = if (v < snap) 0 else v.toInt().coerceAtLeast(0)
        fun high(v: Float, end: Int) = if (v > end - snap) end else v.toInt().coerceAtMost(end)
        return Rect(low(l * kx - grow), low(t * ky - grow), high(r * kx + grow, w), high(b * ky + grow, h))
    }

    /** Amplía la ventana dentro de la foto hasta una proporción admitida; si no cabe, elige la más parecida. */
    fun fit(need: Rect, w: Int, h: Int, ratios: List<String>): Pair<String, Rect> {
        val nw = need.right - need.left
        val nh = need.bottom - need.top
        val best = ratios.mapNotNull { name ->
            val r = OpenRouter.ratio(name)!!
            val ww = max(nw, (nh * r).roundToInt())
            val wh = max(nh, (nw / r).roundToInt())
            if (ww > w || wh > h) null else Triple(name, ww, wh)
        }.minByOrNull { it.second.toLong() * it.third }
        if (best == null) {
            val r = nw / nh.toFloat()
            return ratios.minBy { abs(ln(OpenRouter.ratio(it)!! / r)) } to need
        }
        val l = ((need.left + need.right - best.second) / 2).coerceIn(0, w - best.second)
        val t = ((need.top + need.bottom - best.third) / 2).coerceIn(0, h - best.third)
        return best.first to Rect(l, t, l + best.second, t + best.third)
    }

    private fun zoneRect(zone: Bitmap, window: Rect, w: Int, h: Int): RectF {
        val kx = zone.width / w.toFloat()
        val ky = zone.height / h.toFloat()
        return RectF(window.left * kx, window.top * ky, window.right * kx, window.bottom * ky)
    }

    private fun zonePlane(zone: Bitmap, src: RectF, w: Int, h: Int): Plane {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).apply {
            scale(w / src.width(), h / src.height())
            translate(-src.left, -src.top)
            drawBitmap(zone, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val p = pixels(b)
        return Plane(w, h, FloatArray(w * h) { (p.px[it] ushr 24) / 255f })
    }

    private fun alpha(p: Plane) = Bitmap.createBitmap(
        IntArray(p.d.size) { ((p.d[it].coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or 0xFFFFFF }, p.w, p.h, Bitmap.Config.ARGB_8888,
    )

    private fun pixels(b: Bitmap) = Blend.Pixels(b.width, b.height, IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) })

    /** Extiende los bordes hasta la proporción pedida. Devuelve también la zona útil. */
    private fun pad(b: Bitmap, ratio: Float): Pair<Bitmap, Rect> {
        val w = max(b.width, (b.height * ratio).roundToInt())
        val h = max(b.height, (b.width / ratio).roundToInt())
        if (w - b.width <= 2 && h - b.height <= 2) return b to Rect(0, 0, b.width, b.height)
        val x = (w - b.width) / 2
        val y = (h - b.height) / 2
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        c.drawBitmap(b, Rect(0, 0, 1, b.height), Rect(0, y, x + 1, y + b.height), p)
        c.drawBitmap(b, Rect(b.width - 1, 0, b.width, b.height), Rect(x + b.width - 1, y, w, y + b.height), p)
        c.drawBitmap(b, Rect(0, 0, b.width, 1), Rect(x, 0, x + b.width, y + 1), p)
        c.drawBitmap(b, Rect(0, b.height - 1, b.width, b.height), Rect(x, y + b.height - 1, x + b.width, h), p)
        c.drawBitmap(b, x.toFloat(), y.toFloat(), null)
        return out to Rect(x, y, x + b.width, y + b.height)
    }

    private fun unpad(b: Bitmap, inner: Rect, w: Int, h: Int): Bitmap {
        val kx = b.width / w.toFloat()
        val ky = b.height / h.toFloat()
        val l = (inner.left * kx).roundToInt()
        val t = (inner.top * ky).roundToInt()
        val cw = (inner.width() * kx).roundToInt().coerceAtMost(b.width - l)
        val ch = (inner.height() * ky).roundToInt().coerceAtMost(b.height - t)
        return Bitmap.createBitmap(b, l, t, max(cw, 1), max(ch, 1))
    }

    /** Recorta [b] con la máscara [m]. */
    fun masked(b: Bitmap, m: Bitmap): Bitmap = b.copy(Bitmap.Config.ARGB_8888, true).also {
        Canvas(it).drawBitmap(m, null, Rect(0, 0, it.width, it.height), Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
    }
}
