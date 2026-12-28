package app.celaje.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.celaje.CelajeApp
import app.celaje.ai.AiException
import app.celaje.ai.ModelCatalog
import app.celaje.ai.OpenRouter
import app.celaje.ai.Recommended
import app.celaje.ai.RegionEdit
import app.celaje.ai.Target
import app.celaje.model.Layer
import app.celaje.model.Pt
import app.celaje.model.Stroke
import app.celaje.render.Device
import app.celaje.render.Layers
import app.celaje.render.downscale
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
enum class ZoneBase(val label: String) { Subject("Sujeto"), Background("Fondo"), Sky("Cielo"), All("Toda la foto") }

enum class Pen { Paint, Lasso }

/** Resultado de un modelo para el pedido en curso. */
class Candidate(val model: Recommended) {
    var layer by mutableStateOf<Layer?>(null)
    /** Vista de la ventana editada, para compararla con las demás. */
    var preview by mutableStateOf<Bitmap?>(null)
    var error by mutableStateOf<String?>(null)
    var cost by mutableStateOf<Double?>(null)
    val pending get() = layer == null && error == null
}

/** Edición de zonas con IA: el pedido, la zona, los modelos y los resultados por comparar. */
class AiStudio(private val m: EditorModel, private val app: CelajeApp, private val scope: CoroutineScope) {
    var wish by mutableStateOf("")

    // Zona. Sin nada elegido, la busca el modelo a partir del pedido.
    var base by mutableStateOf<ZoneBase?>(null)
        private set
    var strokes by mutableStateOf<List<Stroke>>(emptyList())
        private set
    var pen by mutableStateOf<Pen?>(null)
        private set
    var erasing by mutableStateOf(false)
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

    val automatic get() = base == null && strokes.isEmpty() && pen == null
    val lasso get() = pen == Pen.Lasso && retouching == null
    val working get() = status != null
    val painting get() = retouching != null || pen != null && candidates.isEmpty() && !working
    val canCreate get() = !working && (wish.isNotBlank() || strokes.isNotEmpty())

    private fun initialModels(): List<Recommended> {
        val saved = app.settings.imageModels.take(ModelCatalog.MAX).map(app.models::find)
        return saved.ifEmpty { app.models.recommended.run { listOf(find { it.first } ?: first()) } }
    }

    fun choose(list: List<Recommended>) {
        if (list.isEmpty()) return
        models = list.take(ModelCatalog.MAX)
        app.settings.imageModels = models.map { it.id }
    }

    // --- Zona ---

    fun automaticZone() {
        base = null
        strokes = emptyList()
        pen = null
        erasing = false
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
        erasing = false
        if (base == ZoneBase.All) {
            base = null
            refresh()
        }
    }

    fun undoStroke() {
        strokes = strokes.dropLast(1)
        refresh()
    }

    /** El lápiz tocó la foto: si no había nada elegido, empieza a pintar. */
    fun penDown(button: Boolean) {
        if (retouching == null && pen == null && candidates.isEmpty() && !working) pickPen(Pen.Paint)
        if (button) erasing = true
    }

    fun strokeDone() {
        val s = live ?: return
        live = null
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
        val maps = if (base != null) m.sceneMaps() ?: throw AiException("No se pudo detectar esa parte. Píntala sobre la foto.") else null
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
            m.message = "Agrega tu clave de OpenRouter en Ajustes para usar esta función"
            return
        }
        clearResults()
        pen = null
        val client = app.openRouter(key)
        api = client
        val chosen = models
        status = "Preparando…"
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) { runCatching { app.models.load(client) } }
                var kind = base
                var marks = strokes
                var loose = false
                name = prompt.ifBlank { "Quitar" }
                if (kind == null && marks.isEmpty()) {
                    status = "Buscando la zona…"
                    val t = m.withComposed { shown ->
                        val small = withContext(Dispatchers.Default) {
                            val k = min(1f, 1280f / max(shown.width, shown.height))
                            shown.downscale((shown.width * k).toInt(), (shown.height * k).toInt()).let { if (it === shown) it.copy(Bitmap.Config.ARGB_8888, false) else it }
                        }
                        withContext(Dispatchers.IO) { client.locate(app.settings.textModel, prompt, small) }
                    } ?: return@launch
                    if (t.label.isNotBlank()) name = t.label
                    kind = when (t.kind) {
                        Target.Kind.Area -> null
                        Target.Kind.Subject -> ZoneBase.Subject
                        Target.Kind.Background -> ZoneBase.Background
                        Target.Kind.Sky -> ZoneBase.Sky
                        Target.Kind.All -> ZoneBase.All
                    }
                    if (kind == null) {
                        marks = t.boxes.map(::boxStroke)
                        loose = true
                    }
                }
                val area = if (kind == ZoneBase.All) null else zone(kind, marks)
                overlay = area
                val frames = m.withComposed { frames(it, area, chosen) } ?: return@launch
                candidates.addAll(chosen.map(::Candidate))
                status = if (chosen.size == 1) "Creando con ${chosen[0].name}…" else "Creando con ${chosen.size} modelos…"
                val runs = candidates.toList().zip(frames).map { (c, f) -> launch { run(client, c, f, area, loose, prompt) } }
                runs.forEach { it.join() }
                if (candidates.none { it.layer != null } && candidates.size == 1) {
                    m.message = candidates[0].error
                    clearResults()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.e("Celaje", "Edición con IA", t)
                app.diary.note("Edición con IA: ${t.javaClass.simpleName}")
                m.message = when (t) {
                    is AiException -> t.message
                    is OutOfMemoryError -> "No hay memoria suficiente para editar esta foto con IA."
                    else -> "No se pudo preparar la edición"
                }
                clearResults()
            } finally {
                if (api === client) status = null
            }
        }
    }

    private suspend fun frames(shown: Bitmap, area: Bitmap?, chosen: List<Recommended>) = withContext(Dispatchers.Default) {
        val need = area?.let { RegionEdit.context(it, shown.width, shown.height) }
        val side = need?.let { max(it.width(), it.height()) } ?: max(shown.width, shown.height)
        // La vista previa basta salvo que la zona sea pequeña y la foto tenga más detalle que ella.
        val reduced = max(shown.width, shown.height) >= Device.limits.previewSide
        val photo = (if (reduced && side < RegionEdit.SEND) m.composedFull() else null) ?: shown
        chosen.map { RegionEdit.frame(photo, area, it) }
    }

    private suspend fun run(client: OpenRouter, c: Candidate, f: RegionEdit.Frame, area: Bitmap?, loose: Boolean, prompt: String) {
        try {
            val id = System.nanoTime()
            val layer = withContext(Dispatchers.IO) {
                val g = client.editImage(c.model, RegionEdit.prompt(prompt, f), f)
                c.cost = g.cost
                val p = RegionEdit.patch(area, loose, f, g.image)
                val (image, mask) = app.store.saveLayer(id, p.image, p.mask)
                c.preview = preview(f, p)
                Layer(id, name.trim().replaceFirstChar(Char::uppercase).take(40), c.model.name, image, mask, p.window.left, p.window.top, p.window.right, p.window.bottom)
            }
            c.layer = layer
            if (selected == null) select(c)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            android.util.Log.w("Celaje", "Modelo ${c.model.id}", t)
            app.diary.note("${c.model.id}: ${t.javaClass.simpleName}")
            c.error = if (t is AiException) t.message else "No se pudo leer el resultado de este modelo."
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
            drawBitmap(RegionEdit.masked(p.image.downscale(out.width, out.height), p.mask), null, all, paint)
        }
        return out
    }

    /** Una caja como trazo cerrado, con un margen para no cortar el contorno del objeto. */
    private fun boxStroke(b: Target.Box): Stroke {
        val mx = (b.r - b.l) * 0.08f + 0.008f
        val my = (b.b - b.t) * 0.08f + 0.008f
        val l = (b.l - mx).coerceAtLeast(0f)
        val r = (b.r + mx).coerceAtMost(1f)
        val t = (b.t - my).coerceAtLeast(0f)
        val d = (b.b + my).coerceAtMost(1f)
        return Stroke(listOf(Pt(l, t), Pt(r, t), Pt(r, d), Pt(l, d)), 0.001f, 1f, fill = true)
    }

    // --- Resultados ---

    fun select(c: Candidate) {
        val l = c.layer ?: return
        selected = c
        overlay = null
        m.tryLayer(l)
    }

    fun accept() {
        val l = selected?.layer ?: return
        stop()
        candidates.clear()
        selected = null
        m.addLayer(l)
        wish = ""
        automaticZone()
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
        live = null
    }

    /** Se cambió de herramienta: los resultados se conservan, pero la foto vuelve a su estado real. */
    fun leave() {
        live = null
        pen = null
        retouching = null
        m.tryLayer(null)
    }

    fun enter() {
        if (retouching == null) selected?.layer?.let(m::tryLayer)
    }

    /** Botón atrás. Devuelve verdadero si había algo que cerrar aquí. */
    fun back(): Boolean = when {
        retouching != null -> { retouch(null); true }
        candidates.isNotEmpty() || working -> { discard(); true }
        pen != null -> { pen = null; true }
        else -> false
    }
}
