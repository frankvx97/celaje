package app.celaje.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.celaje.ContraluzApp
import app.celaje.R
import app.celaje.ai.AiException
import app.celaje.ai.Extra
import app.celaje.ai.Mark
import app.celaje.ai.ModelCatalog
import app.celaje.ai.OpenRouter
import app.celaje.ai.Recommended
import app.celaje.ai.RegionEdit
import app.celaje.ai.Sketch
import app.celaje.ai.Target
import app.celaje.data.Photos
import app.celaje.model.Layer
import app.celaje.model.Pt
import app.celaje.model.Stroke
import app.celaje.render.Device
import app.celaje.render.Layers
import app.celaje.render.Plane
import app.celaje.render.downscale
import app.celaje.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Parte de la foto que se reconoce sola, como punto de partida de la zona. */
enum class ZoneBase(@param:StringRes private val title: Int) {
    Subject(R.string.subject), Background(R.string.background), Sky(R.string.sky), All(R.string.zone_all);

    val label get() = str(title)
}

enum class Pen { Paint, Lasso }

/** De dónde parte la máscara de una capa, antes de retocarla con el pincel. */
enum class MaskStart(@param:StringRes private val title: Int) {
    Change(R.string.start_change), All(R.string.start_all), NoSubject(R.string.start_no_subject), Sky(R.string.start_sky);

    val label get() = str(title)
}

/** Resultado de un modelo para el pedido en curso. */
class Candidate(val model: Recommended) {
    var layer by mutableStateOf<Layer?>(null)
    /** Vista de la ventana editada, para compararla con las demás. */
    var preview by mutableStateOf<Bitmap?>(null)
    var error by mutableStateOf<String?>(null)
    var cost by mutableStateOf<Double?>(null)
    val pending get() = layer == null && error == null
}

/** Imagen adjunta al pedido: una foto de la galería, la original, o la foto con dibujos encima. */
data class Attachment(val id: Long, val role: Extra.Role, val base: Bitmap, val marks: List<Mark> = emptyList()) {
    /** La imagen tal como se envía. */
    val image: Bitmap = Sketch.over(base, marks)
    val label get() = when (role) {
        Extra.Role.Notes -> str(R.string.attachment_sketch)
        Extra.Role.Original -> str(R.string.original)
        Extra.Role.Reference -> str(R.string.attachment_reference)
    }
    fun extra() = Extra(image, role, marks.isNotEmpty())
}

/** Edición de zonas con IA: el pedido, la zona, los modelos y los resultados por comparar. */
class AiStudio(private val m: EditorModel, private val app: ContraluzApp, private val scope: CoroutineScope) {
    var wish by mutableStateOf("")

    /** Imágenes que acompañan al pedido. */
    var attachments by mutableStateOf<List<Attachment>>(emptyList())
        private set
    /** Imagen abierta para dibujar sobre ella. */
    var drawing by mutableStateOf<Attachment?>(null)
    var attaching by mutableStateOf(false)
        private set
    private val drawn get() = attachments.any { it.marks.isNotEmpty() }

    // Zona. Sin nada elegido, la busca el modelo a partir del pedido.
    var base by mutableStateOf<ZoneBase?>(null)
        private set
    var strokes by mutableStateOf<List<Stroke>>(emptyList())
        private set
    var pen by mutableStateOf<Pen?>(null)
        private set
    /** El panel para marcar la zona está abierto. No se abre a mitad de un trazo: movería la foto bajo el lápiz. */
    var marking by mutableStateOf(false)
        private set
    var erasing by mutableStateOf(false)
    /** Verdadero si lo pintado es el borde del cambio y no solo una guía. */
    var exact by mutableStateOf(false)
    /** Muestra la máscara de la capa que se está retocando. */
    var showMask by mutableStateOf(false)
    var live by mutableStateOf<Stroke?>(null)
    var overlay by mutableStateOf<Bitmap?>(null)
        private set
    private var overlayJob: Job? = null

    /** Capa cuyo borde se está retocando. */
    var retouching by mutableStateOf<Long?>(null)
        private set

    var models by mutableStateOf(initialModels())
        private set

    val candidates = mutableStateListOf<Candidate>()
    var selected by mutableStateOf<Candidate?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    private var job: Job? = null
    private var api: OpenRouter? = null
    private var name = ""

    val automatic get() = base == null && strokes.isEmpty() && (pen == null || !marking)
    val lasso get() = pen == Pen.Lasso && retouching == null
    val working get() = status != null
    val painting get() = retouching != null || pen != null && candidates.isEmpty() && !working
    val canCreate get() = !working && !attaching && (wish.isNotBlank() || strokes.isNotEmpty() || drawn)

    private fun initialModels(): List<Recommended> {
        val saved = app.settings.imageModels.take(ModelCatalog.MAX).map(app.models::find)
        return saved.ifEmpty { app.models.recommended.run { listOf(find { it.first } ?: first()) } }
    }

    fun choose(list: List<Recommended>) {
        if (list.isEmpty()) return
        models = list.take(ModelCatalog.MAX)
        app.settings.imageModels = models.map { it.id }
    }

    // --- Imágenes del pedido ---

    val roomForImages get() = MAX_IMAGES - attachments.size

    fun addPhotos(uris: List<Uri>) = attach {
        val fit = uris.take(roomForImages)
        val read = withContext(Dispatchers.IO) { fit.mapNotNull { u -> runCatching { Photos.decode(app, u, RegionEdit.SEND) }.getOrNull() } }
        if (read.size < fit.size) m.message = failure(if (fit.size == 1) str(R.string.image_open_failed) else str(R.string.images_open_failed))
        else if (fit.size < uris.size) m.message = warning(str(R.string.images_limit, MAX_IMAGES))
        read.forEach { add(Extra.Role.Reference, it) }
    }

    fun addOriginal() = attach { m.original(RegionEdit.SEND)?.let { add(Extra.Role.Original, it) } }

    /** Toma la foto como se ve ahora y la abre para dibujar encima. */
    fun startSketch() = attach {
        val b = m.capture(RegionEdit.SEND)
        if (b == null) m.message = failure(str(R.string.sketch_failed))
        else drawing = Attachment(System.nanoTime(), Extra.Role.Notes, b)
    }

    fun sketched(a: Attachment, marks: List<Mark>) {
        drawing = null
        val new = a.copy(marks = marks)
        attachments = when {
            // Un boceto sin dibujos no aporta nada.
            marks.isEmpty() && a.role == Extra.Role.Notes -> attachments.filter { it.id != a.id }
            attachments.any { it.id == a.id } -> attachments.map { if (it.id == a.id) new else it }
            else -> attachments + new
        }
    }

    fun detach(a: Attachment) { attachments = attachments.filter { it.id != a.id } }

    private fun add(role: Extra.Role, b: Bitmap) { attachments = attachments + Attachment(System.nanoTime(), role, b) }

    private fun attach(work: suspend () -> Unit) {
        if (attaching || roomForImages <= 0) return
        attaching = true
        val photo = m.uri
        scope.launch {
            try {
                work()
            } finally {
                attaching = false
                // Se cerró la foto mientras tanto.
                if (m.uri != photo) forget()
            }
        }
    }

    fun extras() = attachments.map { it.extra() }.sortedBy { it.role }

    /** Olvida el pedido al cambiar de foto. */
    fun forget() {
        attachments = emptyList()
        drawing = null
        wish = ""
        automaticZone()
    }

    // --- Zona ---

    fun automaticZone() {
        base = null
        strokes = emptyList()
        closePen()
        exact = false
        refresh()
    }

    fun pickBase(b: ZoneBase) {
        base = if (base == b) null else b
        if (b == ZoneBase.All) {
            strokes = emptyList()
            pen = null
        }
        refresh()
    }

    fun pickPen(p: Pen) {
        pen = if (pen == p) null else p
        marking = pen != null && live == null
        erasing = false
        if (base == ZoneBase.All) {
            base = null
            refresh()
        }
    }

    /** Deja la zona como está y vuelve al pedido. */
    fun closePen() {
        pen = null
        marking = false
        erasing = false
    }

    fun undoStroke() {
        strokes = strokes.dropLast(1)
        refresh()
    }

    /** El lápiz tocó la foto: si no había nada elegido, empieza a pintar. */
    fun penDown(button: Boolean) {
        if (retouching == null && pen == null && candidates.isEmpty() && !working) {
            pickPen(Pen.Paint)
            marking = false
        }
        if (button) erasing = true
    }

    fun strokeDone() {
        val s = live ?: return
        live = null
        marking = pen != null
        if (s.fill && s.pts.size < 3) return
        val id = retouching
        if (id != null) {
            m.begin()
            m.updateLayer(id) { it.copy(strokes = it.strokes + s) }
            m.commit()
        } else {
            strokes = strokes + s
            refresh()
        }
    }

    private fun refresh() {
        overlayJob?.cancel()
        if (base == null && strokes.isEmpty() || base == ZoneBase.All) {
            overlay = null
            return
        }
        overlayJob = scope.launch { overlay = runCatching { zone(base, strokes) }.getOrElse { if (it is CancellationException) throw it else null } }
    }

    /** Máscara de toda la foto en el canal alfa. */
    private suspend fun zone(base: ZoneBase?, strokes: List<Stroke>): Bitmap {
        val maps = if (base != null) m.sceneMaps() ?: throw AiException(str(R.string.detect_failed_paint_it)) else null
        val (sw, sh) = m.srcSize
        return withContext(Dispatchers.Default) {
            val k = 1024f / max(sw, sh)
            val w = max((sw * k).roundToInt(), 1)
            val h = max((sh * k).roundToInt(), 1)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            if (maps != null) {
                val p = (if (base == ZoneBase.Sky) maps.sky else maps.subject).resize(w, h)
                val inverse = base == ZoneBase.Background
                out.setPixels(
                    IntArray(w * h) {
                        val v = (if (inverse) 1f - p.d[it] else p.d[it]).coerceIn(0f, 1f)
                        ((v * 255f + 0.5f).toInt() shl 24) or 0xFFFFFF
                    },
                    0, w, 0, 0, w, h,
                )
            }
            Layers.paint(Canvas(out), strokes, RectF(0f, 0f, 1f, 1f), w.toFloat(), h.toFloat(), sw.toFloat() / sh)
            out
        }
    }

    // --- Generar ---

    fun create(prompt: String = wish) {
        if (working) return
        val key = app.settings.apiKey ?: run {
            m.message = warning(str(R.string.key_needed))
            return
        }
        clearResults()
        pen = null
        val client = app.openRouter(key)
        api = client
        val extras = extras()
        status = str(R.string.status_preparing)
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) { runCatching { app.models.load(client) } }
                // Después de cargar el catálogo ya se sabe cuántas imágenes admite cada uno.
                val chosen = models.map { app.models.find(it.id) }
                var kind = base
                var marks = strokes
                var detail = ""
                var spare = false
                // La luz cambia pareja en toda la foto solo si nadie marcó una zona.
                var light = false
                name = prompt.ifBlank { if (drawn) str(R.string.layer_from_sketch) else str(R.string.remove) }
                if (kind == null && marks.isEmpty()) {
                    status = str(R.string.status_zone)
                    val t = locate(client, prompt, null, extras) ?: return@launch
                    detail = t.instruction
                    spare = t.keepSubject
                    light = t.light
                    if (t.label.isNotBlank()) name = t.label
                    kind = baseOf(t.kind)
                    if (kind == null) marks = t.boxes.map { it.stroke() }
                } else if (!exact && kind != ZoneBase.All || extras.isNotEmpty()) {
                    status = str(R.string.status_request)
                    // Es una ayuda: si falla, se sigue con lo que se marcó.
                    val t = try {
                        locate(client, prompt, if (kind == ZoneBase.All) null else zone(kind, marks), extras) ?: return@launch
                    } catch (e: AiException) {
                        app.diary.note("Interpretar la zona: ${e.cause?.toString()?.take(120) ?: "respuesta no válida"}")
                        null
                    }
                    if (t != null) {
                        detail = t.instruction
                        spare = t.keepSubject
                        if (t.label.isNotBlank()) name = t.label
                        if (kind == null && !exact) {
                            // Sin el mapa de esa parte, lo pintado alcanza como guía.
                            kind = baseOf(t.kind).takeIf { it != ZoneBase.All && m.sceneMaps() != null }
                            // Lo que se borró a mano sigue fuera: va después.
                            marks = t.boxes.map { it.stroke() } + marks
                        }
                    }
                }
                val reach = when {
                    exact -> RegionEdit.Reach.Exact
                    marks.isEmpty() && (kind == ZoneBase.Subject || kind == ZoneBase.Background) -> RegionEdit.Reach.Near
                    else -> RegionEdit.Reach.Guide
                }
                val area = if (kind == ZoneBase.All) null else zone(kind, marks)
                overlay = area
                val subject = if (light || kind == null && spare) m.spareMaps()?.subject else null
                // Si el cambio es del cielo, del fondo o de otra cosa, no se redibuja a la persona.
                val keep = when {
                    exact -> null
                    kind == ZoneBase.Sky || kind == ZoneBase.Background -> m.sceneMaps()?.subject
                    !spare || subject == null -> null
                    kind == null && area != null -> subject.takeIf { withContext(Dispatchers.Default) { RegionEdit.apart(area, it) } }
                    else -> subject.takeIf { light }
                }
                val frames = m.withComposed { frames(it, area, chosen, reach, light) } ?: return@launch
                candidates.addAll(chosen.map(::Candidate))
                warnImages(chosen.zip(frames).associate { (c, f) -> c.name to RegionEdit.fitting(c, f, extras).size }, extras.size)
                status = if (chosen.size == 1) str(R.string.status_creating_one, chosen[0].name) else str(R.string.status_creating, chosen.size)
                val runs = candidates.toList().zip(frames).map { (c, f) -> launch { run(client, c, f, area, reach, prompt, detail, extras, keep, subject) } }
                runs.forEach { it.join() }
                if (candidates.none { it.layer != null } && candidates.size == 1) {
                    m.message = candidates[0].error?.let(::failure)
                    clearResults()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.e("Contraluz", "Edición con IA", t)
                app.diary.note("Edición con IA: ${t.javaClass.simpleName}")
                m.message = failure(
                    when (t) {
                        is AiException -> t.message.orEmpty()
                        is OutOfMemoryError -> str(R.string.memory_ai)
                        else -> str(R.string.ai_prepare_failed)
                    },
                )
                clearResults()
            } finally {
                if (api === client) status = null
            }
        }
    }

    /** Avisa si algún modelo recibe menos imágenes de las adjuntas. Las demás le llegan descritas en el pedido. */
    private fun warnImages(sent: Map<String, Int>, all: Int) {
        val none = sent.filterValues { it == 0 }.keys
        val some = sent.filterValues { it in 1 until all }.keys
        val and = " ${str(R.string.and)} "
        m.message = when {
            all == 0 -> return
            none.isNotEmpty() -> info(str(R.string.images_none_fit, none.joinToString(and)))
            some.isNotEmpty() -> info(str(R.string.images_some_fit, some.joinToString(and)))
            else -> return
        }
    }

    private fun baseOf(k: Target.Kind) = when (k) {
        Target.Kind.Area -> null
        Target.Kind.Subject -> ZoneBase.Subject
        Target.Kind.Background -> ZoneBase.Background
        Target.Kind.Sky -> ZoneBase.Sky
        Target.Kind.All -> ZoneBase.All
    }

    /** Pregunta a qué parte de la foto se refiere el pedido; [guide] es lo que se marcó a mano. */
    private suspend fun locate(client: OpenRouter, prompt: String, guide: Bitmap?, extras: List<Extra>): Target? = m.withComposed { shown ->
        val small = withContext(Dispatchers.Default) {
            val k = min(1f, 1280f / max(shown.width, shown.height))
            val b = shown.downscale((shown.width * k).toInt(), (shown.height * k).toInt()).let { if (it === shown) it.copy(Bitmap.Config.ARGB_8888, false) else it }
            if (guide == null) b else RegionEdit.tint(b, guide)
        }
        withContext(Dispatchers.IO) { client.locate(app.settings.textModel, prompt, small, guide != null, extras) }
    }

    private suspend fun frames(shown: Bitmap, area: Bitmap?, chosen: List<Recommended>, reach: RegionEdit.Reach, light: Boolean) = withContext(Dispatchers.Default) {
        val need = area?.takeIf { !light }?.let { RegionEdit.context(it, shown.width, shown.height, reach) }
        val side = need?.let { max(it.width(), it.height()) } ?: max(shown.width, shown.height)
        // La vista previa basta salvo que la zona sea pequeña y la foto tenga más detalle que ella.
        val reduced = max(shown.width, shown.height) >= Device.limits.previewSide
        val photo = (if (reduced && side < RegionEdit.SEND) m.composedFull() else null) ?: shown
        chosen.map { RegionEdit.frame(photo, area, it, reach, light) }
    }

    private suspend fun run(client: OpenRouter, c: Candidate, f: RegionEdit.Frame, area: Bitmap?, reach: RegionEdit.Reach, prompt: String, detail: String, extras: List<Extra>, keep: Plane?, subject: Plane?) {
        try {
            val id = System.nanoTime()
            val layer = withContext(Dispatchers.IO) {
                val g = RegionEdit.fitting(c.model, f, extras).let { client.editImage(c.model, RegionEdit.prompt(RegionEdit.wish(prompt, extras), f, reach, detail, it), f, it) }
                c.cost = g.cost
                val p = RegionEdit.patch(area, reach, f, g.image, keep, subject)
                val (image, mask) = app.store.saveLayer(id, p.image, p.mask)
                c.preview = preview(f, p)
                Layer(id, name.trim().replaceFirstChar(Char::uppercase).take(40), c.model.name, image, mask, p.window.left, p.window.top, p.window.right, p.window.bottom, light = p.light?.let { app.store.saveLight(id, it) }.orEmpty())
            }
            c.layer = layer
            if (selected == null) select(c)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            android.util.Log.w("Contraluz", "Modelo ${c.model.id}", t)
            app.diary.note("${c.model.id}: ${t.javaClass.simpleName}")
            c.error = if (t is AiException) t.message else str(R.string.result_unreadable)
        }
    }

    private fun preview(f: RegionEdit.Frame, p: RegionEdit.Patch): Bitmap {
        val k = min(1f, 900f / max(f.inner.width(), f.inner.height()))
        val out = Bitmap.createBitmap(max((f.inner.width() * k).toInt(), 1), max((f.inner.height() * k).toInt(), 1), Bitmap.Config.ARGB_8888)
        val all = Rect(0, 0, out.width, out.height)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        Canvas(out).apply {
            drawColor(Color.BLACK)
            drawBitmap(f.photo, f.inner, all, paint)
            p.light?.apply(out)
            drawBitmap(RegionEdit.masked(p.image.downscale(out.width, out.height), p.mask), null, all, paint)
        }
        return out
    }

    // --- Resultados ---

    fun select(c: Candidate) {
        val l = c.layer ?: return
        selected = c
        overlay = null
        enter()
    }

    fun accept() {
        val l = selected?.layer ?: return
        stop()
        candidates.clear()
        selected = null
        m.addLayer(l)
        m.message = success(str(R.string.layer_added))
        attachments = emptyList()
        wish = ""
        automaticZone()
    }

    /** Usa el resultado y abre su máscara para retocarla. */
    fun refine() {
        val id = selected?.layer?.id ?: return
        accept()
        retouch(id)
    }

    /** Vuelve al pedido, sin perder el texto ni la zona. */
    fun discard() {
        stop()
        clearResults()
        refresh()
    }

    private fun clearResults() {
        candidates.clear()
        selected = null
        m.tryLayer(null)
    }

    private fun stop() {
        api?.abort()
        api = null
        job?.cancel()
        status = null
    }

    // --- Capas ---

    fun retouch(id: Long?) {
        retouching = id
        erasing = id != null
        showMask = false
        live = null
        if (id == null) refresh()
    }

    /** Cambia el punto de partida de la máscara. Los retoques con pincel empiezan de nuevo. */
    fun startMask(id: Long, from: MaskStart) {
        if (maskJob?.isActive == true) return
        maskJob = scope.launch {
            val l = m.edit.layers.find { it.id == id } ?: return@launch
            val maps = if (from == MaskStart.NoSubject || from == MaskStart.Sky) m.sceneMaps() else null
            if (maps == null && (from == MaskStart.NoSubject || from == MaskStart.Sky)) {
                m.message = warning(str(R.string.detect_failed_paint))
                return@launch
            }
            val first = app.store.firstMask(l.image)
            val mask = if (from == MaskStart.Change) first else withContext(Dispatchers.Default) {
                val own = if (from == MaskStart.NoSubject) android.graphics.BitmapFactory.decodeFile(java.io.File(app.store.layers, first).path) else null
                val map = when (from) { MaskStart.NoSubject -> maps!!.subject; MaskStart.Sky -> maps!!.sky; else -> null }
                app.store.saveMask(l.image, from.name, RegionEdit.layerMask(RectF(l.l, l.t, l.r, l.b), own, map, from == MaskStart.NoSubject))
            }
            m.begin()
            m.updateLayer(id) { it.copy(mask = mask, strokes = emptyList()) }
            m.commit()
        }
    }
    private var maskJob: Job? = null

    /** De dónde partió la máscara de una capa. */
    fun startOf(l: Layer): MaskStart = MaskStart.entries.find { "-${it.name}-" in l.mask } ?: MaskStart.Change

    /** Pone al día la máscara visible mientras se retoca una capa. */
    suspend fun refreshMask() {
        val l = m.edit.layers.find { it.id == retouching } ?: return
        overlay = if (!showMask) null else withContext(Dispatchers.Default) {
            val (sw, sh) = m.srcSize
            val k = 1024f / max(sw, sh)
            Layers.mask(l, app.store.layers, max((sw * k).roundToInt(), 1), max((sh * k).roundToInt(), 1))
        }
    }

    /** Se cambió de herramienta: los resultados se conservan, pero la foto vuelve a su estado real. */
    fun leave() {
        live = null
        pen = null
        if (retouching != null) retouch(null)
        m.tryLayer(null)
    }

    /** Muestra el resultado elegido, si la foto está a la vista de esta herramienta y no de otra ni del historial. */
    fun enter() {
        if (retouching == null && m.tool == Tool.Ai && !m.history) selected?.layer?.let(m::tryLayer)
    }

    /** Botón atrás. Devuelve verdadero si había algo que cerrar aquí. */
    fun back(): Boolean = when {
        retouching != null -> { retouch(null); true }
        candidates.isNotEmpty() || working -> { discard(); true }
        pen != null -> { closePen(); true }
        else -> false
    }

    companion object {
        const val MAX_IMAGES = 5
    }
}
