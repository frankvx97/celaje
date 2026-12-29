package app.celaje.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.view.InputDevice
import android.view.MotionEvent
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.celaje.ContraluzApp
import app.celaje.R
import app.celaje.ai.AiException
import app.celaje.ai.Extra
import app.celaje.ai.OpenRouter
import app.celaje.ai.Target
import app.celaje.data.ExportOptions
import app.celaje.data.Photos
import app.celaje.model.Changes
import app.celaje.model.Crop
import app.celaje.model.Edit
import app.celaje.model.Heal
import app.celaje.model.Layer
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.MaskOp
import app.celaje.model.Param
import app.celaje.model.Params
import app.celaje.model.Preset
import app.celaje.model.Presets
import app.celaje.model.Pt
import app.celaje.model.Step
import app.celaje.model.Stroke
import app.celaje.model.Timeline
import app.celaje.render.AiMaps
import app.celaje.render.Analysis
import app.celaje.render.AreaCodec
import app.celaje.render.AutoTune
import app.celaje.render.Device
import app.celaje.render.Exporter
import app.celaje.render.Frame
import app.celaje.render.Geometry
import app.celaje.render.Healer
import app.celaje.render.Histogram
import app.celaje.render.Layers
import app.celaje.render.MaskProgram
import app.celaje.render.PhotoRenderer
import app.celaje.render.PhotoView
import app.celaje.render.downscale
import app.celaje.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

/** Herramientas del editor, en el orden de la barra. */
enum class Tool(@param:StringRes private val title: Int) {
    Presets(R.string.presets), Crop(R.string.crop), Light(R.string.light), Color(R.string.color), Effects(R.string.effects), Blur(R.string.blur),
    Masks(R.string.masks), Heal(R.string.heal), Detail(R.string.detail), Optics(R.string.optics), Ai(R.string.ai);

    val label get() = str(title)

    /** Ocupa el panel completo, sin la barra de herramientas, para dejarle más espacio a la foto. */
    val alone get() = this == Masks || this == Ai
}

/** Grupos de ajustes dentro de una máscara. */
enum class MaskModule(@param:StringRes private val title: Int, val params: List<Param>) {
    Shape(R.string.shape, emptyList()), Light(R.string.light, Params.light), Color(R.string.color, Params.localColor + Params.localTint + Params.localTintHue),
    Effects(R.string.effects, Params.effects), Detail(R.string.detail, Params.localDetail), Optics(R.string.optics, Params.localOptics);

    val label get() = str(title)
}

class EditorModel(app: Application) : AndroidViewModel(app) {
    private val host = app as ContraluzApp
    private val store = host.store

    var uri: Uri? = null
        private set
    var edit by mutableStateOf(Edit())
        private set
    var ready by mutableStateOf(false)
        private set
    var tool by mutableStateOf(Tool.Light)
        private set
    /** A dónde se vuelve al cerrar una herramienta que ocupa todo el panel. */
    private var lastTool = Tool.Light
    /** El historial está abierto en lugar del panel de la herramienta. */
    var history by mutableStateOf(false)
        private set
    var message by mutableStateOf<Toast?>(null)
    /** Texto del trabajo en curso; bloquea la edición mientras no sea nulo. */
    var busy by mutableStateOf<String?>(null)
        private set
    var progress by mutableFloatStateOf(-1f)
        private set
    var detecting by mutableStateOf(false)
        private set
    var hasAi by mutableStateOf(false)
        private set
    var histogram by mutableStateOf<Histogram?>(null)
    var comparing by mutableStateOf(false)
        private set
    var srcSize by mutableStateOf(1 to 1)
        private set
    /** Lado largo de la foto a tamaño completo, que puede ser mayor que el de trabajo. */
    var fullSide by mutableStateOf(1)
        private set

    // Vista
    var canvas by mutableStateOf(Size.Zero)
    var zoom by mutableFloatStateOf(1f)
        private set
    var pan by mutableStateOf(Offset.Zero)
        private set

    // Máscaras, pinceles y parches
    var maskId by mutableStateOf<Long?>(null)
        private set
    var maskModule by mutableStateOf(MaskModule.Light)
        private set
    /** Se está eligiendo qué máscara crear. */
    var addingMask by mutableStateOf(false)
    /** La tira flotante de máscaras está desplegada. */
    var maskRail by mutableStateOf(true)
    var brushing by mutableStateOf(false)
    var erasing by mutableStateOf(false)
    var brushSize by mutableFloatStateOf(0.05f)
    var brushHard by mutableFloatStateOf(0.3f)
    var brushOpacity by mutableFloatStateOf(1f)
    /** Hay un lápiz que mide cuánto se presiona. */
    val hasPressurePen = InputDevice.getDeviceIds().any { id ->
        // Muchas pantallas declaran el dedo y el lápiz como una sola fuente combinada.
        InputDevice.getDevice(id)?.motionRanges?.any { it.axis == MotionEvent.AXIS_PRESSURE && it.isFromSource(InputDevice.SOURCE_STYLUS) } == true
    }
    /** La presión del lápiz cambia el grosor del trazo. */
    var pressing by mutableStateOf(host.settings.penPressure)
        private set
    /** Grosor del trazo en curso según la presión, de 0 a 1. */
    private var penWidth = 1f
    var overlay by mutableStateOf(false)
    /** Se está moviendo el borde de la máscara y hay que ver qué abarca. */
    var refining by mutableStateOf(false)
    /** Se está eligiendo con qué combinar la máscara abierta. */
    var combining by mutableStateOf<MaskOp?>(null)
    /** Se está buscando en la foto lo que se pidió con palabras. */
    var tracing by mutableStateOf(false)
        private set
    private var traceJob: Job? = null
    private var traceApi: OpenRouter? = null
    private var flashJob: Job? = null
    /** Los controles del pincel están en uso y hay que mostrar cómo queda. */
    var brushShown by mutableStateOf(false)
    var picking by mutableStateOf(false)
    var healSize by mutableFloatStateOf(0.025f)
    var healClone by mutableStateOf(false)
    var healIndex by mutableStateOf<Int?>(null)
    val studio = AiStudio(this, host, viewModelScope)
    /** Capa que se está probando, sin aceptarla todavía. */
    private var trial: Layer? = null
    private var penAt = 0L

    var userPresets by mutableStateOf<List<Preset>>(emptyList())
        private set
    val presetThumbs = mutableStateMapOf<String, Bitmap>()
    private var thumbsFor: Any? = null

    /** Pasos dados en la foto y puntos de restauración guardados. */
    var timeline by mutableStateOf(Timeline())
        private set
    val canUndo get() = timeline.canUndo
    val canRedo get() = timeline.canRedo
    val stepThumbs = mutableStateMapOf<Long, Bitmap>()
    private var stepJob: Job? = null
    private var gesture by mutableStateOf<Edit?>(null)

    private var photo: Bitmap? = null
    private var shown: Bitmap? = null
    private var analysis: Analysis? = null
    private var maps by mutableStateOf<AiMaps?>(null)
    private var mapsFor: Uri? = null
    private var view: PhotoView? = null
    private var detectJob: Job? = null
    private var saveJob: Job? = null
    private var healJob: Job? = null
    private var healAgain = false
    private var thumbJob: Job? = null
    private val saving = Mutex()

    // --- Carga ---

    fun open(source: Uri) {
        if (uri == source) return
        uri = source
        ready = false
        hasAi = false
        maps = null
        zoom = 1f
        pan = Offset.Zero
        timeline = Timeline()
        stepThumbs.clear()
        presetThumbs.clear()
        thumbsFor = null
        userPresets = store.userPresets()
        viewModelScope.launch {
            try {
                val (e, past) = withContext(Dispatchers.IO) { store.load(source) to store.timeline(source) }
                edit = e
                // La edición pudo cambiar fuera del editor, por ejemplo al pegar ajustes en la galería.
                timeline = when (val last = past.current?.edit) {
                    e -> past
                    null -> past.push(step(if (e.isIdentity) str(R.string.original) else str(R.string.edit_saved)))
                    else -> past.push(step(Changes.describe(last, e)))
                }
                loadBase(e)
                ready = true
                captureStep()
            } catch (t: Throwable) {
                android.util.Log.e("Contraluz", "Abrir foto", t)
                message = failure(str(R.string.photo_open_failed))
                uri = null
            }
        }
    }

    private suspend fun loadBase(e: Edit) {
        val source = store.source(uri!!, e)
        val key = store.mapsKey(uri!!, e)
        var full: Int? = null
        withContext(Dispatchers.Default) {
            full = Photos.longSide(getApplication(), source)
            val b = host.diary.time("Abrir foto") { Photos.decode(getApplication(), source, Device.limits.previewSide) }
            host.diary.note("Vista previa de ${b.width} x ${b.height}")
            val healed = Layers.apply(b, e, store.layers)
            val a = host.diary.time("Preparar foto") { Analysis.of(healed) }
            photo = b
            shown = healed
            composedLayers = e.layers
            analysis = a
            maps = store.loadMaps(key)
            mapsFor = key
        }
        srcSize = photo!!.width to photo!!.height
        fullSide = max(full ?: 0, max(srcSize.first, srcSize.second))
        hasAi = maps != null
        upload()
        if (e.needsAi) detect(auto = true)
    }

    private fun upload() {
        val b = shown ?: return
        val a = analysis
        val m = maps
        view?.withRenderer {
            it.setPhoto(b, a)
            it.setAi(m)
        }
        thumbsFor = null
    }

    fun attach(v: PhotoView) { view = v }

    fun detach(v: PhotoView) { if (view === v) view = null }

    /** El contexto GL es nuevo (o se perdió): hay que volver a subir todo. */
    fun onContext() = upload()

    // --- Historial ---

    fun begin() { if (gesture == null) gesture = edit }

    fun change(e: Edit) {
        // Deshacer con otro dedo cierra el gesto; si el primero sigue moviéndose, empieza uno nuevo.
        begin()
        put(e)
    }

    private fun put(e: Edit) {
        val old = edit
        edit = e
        if (e.heals != old.heals || e.layers != old.layers) reheal()
        if (e.needsAi && e.layers == old.layers) detect()
    }

    /** Cierra el gesto en curso y lo anota en el historial. Sin [label], el nombre sale de lo que cambió. */
    fun commit(label: String? = null) {
        val g = gesture ?: return
        gesture = null
        if (g == edit) return
        record(label ?: Changes.describe(g, edit))
    }

    private fun record(label: String) {
        timeline = timeline.push(step(label))
        captureStep()
        save()
    }

    private fun step(label: String) = Step(newId(), label, System.currentTimeMillis(), edit)

    /** Cambio de un solo paso. */
    fun apply(e: Edit, label: String? = null) {
        change(e)
        commit(label)
    }

    /** Pone la foto como estaba en un paso, sin perder los demás. */
    fun goTo(index: Int) {
        // Un gesto a medias se descarta: lo que se ve pasa a ser el paso elegido.
        gesture = null
        val to = timeline.move(index)
        val e = to.current?.edit ?: return
        timeline = to
        show(e)
        // Si el paso duró tan poco que no alcanzó a tener miniatura, ahora sí.
        if (to.current?.id !in stepThumbs) captureStep()
        save()
    }

    fun undo() = goTo(timeline.now - 1)
    fun redo() = goTo(timeline.now + 1)

    private fun show(e: Edit) {
        val old = edit
        if (e.masks.none { it.id == maskId }) selectMask(null)
        healIndex = null
        if (e.baseFile != old.baseFile) rebase(e) else put(e)
    }

    /** Guarda cómo está la foto ahora para poder volver a ella siempre. */
    fun savePoint(name: String) {
        val p = step(name.trim())
        timeline = timeline.keep(p)
        capture(p)
        save()
        message = success(str(R.string.point_saved, p.label))
    }

    /** Vuelve a un punto guardado. Es un paso más del historial, así que se puede deshacer. */
    fun restore(p: Step) {
        gesture = null
        if (p.edit == edit) return
        show(p.edit)
        record(str(R.string.point_step, p.label))
        message = success(str(R.string.point_restored, p.label))
    }

    fun renamePoint(p: Step, name: String) {
        timeline = timeline.rename(p.id, name.trim())
        save()
    }

    fun deletePoint(p: Step) {
        timeline = timeline.forget(p.id)
        stepThumbs.remove(p.id)
        save()
    }

    /** Miniatura del paso actual, cuando la foto ya se ve como quedó. */
    private fun captureStep() {
        stepJob?.cancel()
        stepJob = timeline.current?.let(::capture)
    }

    private fun capture(s: Step): Job = viewModelScope.launch {
        delay(300)
        healJob?.join()
        if (s.edit.needsAi) detectJob?.join()
        renderStep(s)
    }

    /** Dibuja la miniatura de [s] si la foto cargada tiene las mismas capas y parches. */
    private suspend fun renderStep(s: Step) {
        val u = uri ?: return
        if (s.edit.needsAi && !hasAi) return
        if (comparing || trial != null || s.edit.layers != edit.layers || s.edit.heals != edit.heals || s.edit.baseFile != edit.baseFile) return
        val b = render { it.thumbnail(s.edit, 180) } ?: return
        stepThumbs[s.id] = b
        withContext(Dispatchers.IO) { runCatching { store.saveStepThumb(u, s, b) } }
    }

    /** Busca la miniatura de un paso: en memoria, guardada en el teléfono o dibujándola ahora. */
    suspend fun loadStepThumb(s: Step) {
        val u = uri ?: return
        if (s.id in stepThumbs) return
        val saved = withContext(Dispatchers.IO) { store.stepThumb(u, s) }
        if (saved != null) stepThumbs[s.id] = saved else renderStep(s)
    }

    private fun rebase(e: Edit) {
        edit = e
        maps = null
        hasAi = false
        viewModelScope.launch {
            runCatching { loadBase(e) }.onFailure { message = failure(str(R.string.version_lost)) }
        }
    }

    private fun save() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(700)
            saveNow()
        }
    }

    private suspend fun saveNow() = saving.withLock {
        val u = uri ?: return@withLock
        val e = edit
        val past = timeline
        val thumb = if (e.isIdentity) null else render { it.preview(e, 640) }
        runCatching {
            withContext(Dispatchers.IO) {
                store.save(u, e, thumb)
                store.saveTimeline(u, past)
            }
        }
            .onFailure { if (it is CancellationException) throw it else message = failure(str(R.string.edit_save_failed)) }
        Unit
    }

    fun close(done: () -> Unit) {
        saveJob?.cancel()
        commit()
        saveJob?.cancel()
        studio.discard()
        stopTracing()
        viewModelScope.launch {
            healJob?.join()
            if (ready) saveNow()
            withContext(Dispatchers.IO) { runCatching { store.pruneLayers() } }
            uri = null
            studio.forget()
            ready = false
            selectTool(Tool.Light)
            done()
        }
    }

    /** Ejecuta algo en el hilo GL y espera el resultado. */
    private suspend fun <T : Any> render(block: (PhotoRenderer) -> T): T? {
        val v = view ?: return null
        val d = CompletableDeferred<T?>()
        v.withRenderer { r -> d.complete(if (r.ready) runCatching { block(r) }.getOrNull() else null) }
        return withTimeoutOrNull(8000) { d.await() }
    }

    // --- Vista ---

    val cropping get() = tool == Tool.Crop && !history

    /** Encuadre que se muestra: completo mientras se recorta. */
    fun shownCrop(): Crop = if (cropping) edit.crop.copy(l = 0f, t = 0f, r = 1f, b = 1f) else edit.crop

    /** Rectángulo de la foto en pantalla, en píxeles. */
    fun imageRect(): Rect {
        if (canvas == Size.Zero) return Rect.Zero
        val (w, h) = Geometry.outputSize(srcSize.first, srcSize.second, shownCrop())
        val m = if (cropping) 56f else 0f
        val k = minOf((canvas.width - m) / w, (canvas.height - m) / h)
        val z = if (cropping) 1f else zoom
        val p = if (cropping) Offset.Zero else pan
        val sw = w * k * z
        val sh = h * k * z
        return Rect(
            Offset((canvas.width - sw) / 2 + p.x, (canvas.height - sh) / 2 + p.y), Size(sw, sh),
        )
    }

    fun frame(): Frame {
        val r = imageRect()
        val e = if (cropping) edit.copy(crop = shownCrop(), values = edit.values - Params.vignette.key) else edit
        val brushOn = overlay || refining || brushing || combining != null
        return Frame(
            e, r.left, r.top, r.width, r.height,
            showMask = if (tool == Tool.Masks && brushOn) maskId else null, original = comparing,
            draft = gesture?.let { g -> g.masks != edit.masks || Params.blurGroup.any { g[it] != edit[it] } } ?: false,
        )
    }

    fun transform(center: Offset, move: Offset, factor: Float) {
        if (cropping) return
        val z = (zoom * factor).coerceIn(1f, 16f)
        val f = z / zoom
        val c = Offset(canvas.width / 2, canvas.height / 2)
        val p = (pan - (center - c)) * f + (center - c) + move
        zoom = z
        pan = clampPan(p)
    }

    private fun clampPan(p: Offset): Offset {
        val r = imageRect()
        val mx = max((r.width - canvas.width) / 2, 0f)
        val my = max((r.height - canvas.height) / 2, 0f)
        return Offset(p.x.coerceIn(-mx, mx), p.y.coerceIn(-my, my))
    }

    fun toggleZoom(at: Offset) {
        if (zoom > 1.05f) {
            zoom = 1f
            pan = Offset.Zero
        } else transform(at, Offset.Zero, 3f)
    }

    fun toSource(o: Offset): Pt {
        val r = imageRect()
        val m = Geometry.outToSrc(srcSize.first, srcSize.second, shownCrop())
        return m.map((o.x - r.left) / r.width, (o.y - r.top) / r.height)
    }

    fun toScreen(p: Pt): Offset {
        val r = imageRect()
        val q = Geometry.outToSrc(srcSize.first, srcSize.second, shownCrop()).inverse().map(p.x, p.y)
        return Offset(r.left + q.x * r.width, r.top + q.y * r.height)
    }

    /** Píxeles de pantalla que ocupa una fracción del lado largo de la foto. */
    fun screenRadius(f: Float): Float {
        val (w, _) = Geometry.outputSize(srcSize.first, srcSize.second, shownCrop())
        return f * max(srcSize.first, srcSize.second) * imageRect().width / w
    }

    fun openHistory(on: Boolean) {
        commit()
        if (on) {
            stopTools()
            stopTracing()
            // Un resultado de IA sin aceptar no es parte de la foto: el historial muestra pasos reales.
            studio.leave()
            selectMask(null)
        } else if (tool == Tool.Ai) studio.enter()
        history = on
    }

    /** Cierra la herramienta que ocupa todo el panel y vuelve a la anterior. */
    fun leaveTool() = selectTool(lastTool)

    private fun stopTools() {
        brushShown = false
        refining = false
        brushing = false
        picking = false
        healIndex = null
    }

    fun selectTool(t: Tool) {
        commit()
        if (!tool.alone) lastTool = tool
        tool = t
        history = false
        addingMask = false
        // Un «listo» de lo que se hizo antes ya no viene al caso.
        if (message?.tone == Tone.Success) message = null
        stopTools()
        studio.leave()
        stopTracing()
        selectMask(null)
        if (t == Tool.Crop) {
            zoom = 1f
            pan = Offset.Zero
        }
        if (t == Tool.Presets) presetPreviews()
        if (t == Tool.Blur) detect()
    }

    // --- Presets y ajuste automático ---

    fun presetPreviews() {
        val key = listOf(uri, edit.baseFile, edit.layers, edit.crop, userPresets.size)
        if (thumbsFor == key || !ready) return
        thumbsFor = key
        val base = edit.copy(masks = emptyList(), values = emptyMap(), curves = Edit.EMPTY.curves)
        val list = userPresets + Presets.builtIn
        thumbJob?.cancel()
        thumbJob = viewModelScope.launch {
            render { it.thumbnail(base, 180) }?.let { presetThumbs[ORIGINAL] = it }
            for (p in list) render { it.thumbnail(p.applyTo(base, 1f), 180) }?.let { presetThumbs[p.id] = it }
        }
    }

    fun findPreset(id: String?) = (userPresets + Presets.builtIn).find { it.id == id }

    fun usePreset(p: Preset?) = apply(if (p == null) edit.withLook(Edit()) else p.applyTo(edit, 1f), p?.let { str(R.string.preset_step, it.title) })

    fun savePreset(name: String) {
        val look = edit.look()
        val p = Preset("mine/${System.currentTimeMillis()}", name.trim(), MINE, look.values, look.curves)
        userPresets = listOf(p) + userPresets
        store.saveUserPresets(userPresets)
        message = success(str(R.string.preset_saved, p.name))
        if (tool == Tool.Presets) presetPreviews()
    }

    fun deletePreset(p: Preset) {
        userPresets = userPresets.filter { it.id != p.id }
        presetThumbs.remove(p.id)
        store.saveUserPresets(userPresets)
    }

    fun auto() = analysis?.let { apply(AutoTune.apply(edit, it.stats), str(R.string.auto_step)) }

    fun copyLook() {
        host.clipboard = edit.look()
        message = info(str(R.string.look_copied))
    }

    val canPaste get() = host.clipboard != null

    fun pasteLook() { host.clipboard?.let { apply(edit.withLook(it), str(R.string.look_pasted)) } }

    fun reset() {
        selectMask(null)
        healIndex = null
        if (edit.baseFile == null) apply(Edit(), str(R.string.reset_all)) else {
            rebase(Edit())
            record(str(R.string.reset_all))
        }
    }

    // --- Encuadre ---

    private var cropAnchor: Crop? = null

    fun setCrop(c: Crop) { change(edit.copy(crop = c)) }

    /** Endereza o corrige la perspectiva encogiendo el encuadre solo lo necesario. */
    fun warp(f: (Crop) -> Crop) {
        val anchor = cropAnchor ?: edit.crop.also { cropAnchor = it }
        val c = f(edit.crop)
        setCrop(Geometry.shrinkToFit(srcSize.first, srcSize.second, c.copy(l = anchor.l, t = anchor.t, r = anchor.r, b = anchor.b)))
    }

    fun forgetCropAnchor() { cropAnchor = null }

    fun ratio(r: Float?) {
        forgetCropAnchor()
        apply(edit.copy(crop = Geometry.cropForRatio(srcSize.first, srcSize.second, edit.crop, r)))
    }

    fun rotate() {
        forgetCropAnchor()
        apply(edit.copy(crop = Geometry.rotateRight(edit.crop)))
    }

    fun flip() {
        forgetCropAnchor()
        val c = edit.crop
        apply(edit.copy(crop = c.copy(flipH = !c.flipH, l = 1 - c.r, r = 1 - c.l, angle = -c.angle, perspH = -c.perspH)))
    }

    // --- Máscaras ---

    val mask get() = edit.masks.find { it.id == maskId }

    fun selectMask(id: Long?) {
        maskId = id
        brushing = mask?.kind == MaskKind.Brush && mask?.strokes.isNullOrEmpty()
        erasing = false
        overlay = false
        combining = null
        picking = mask?.kind == MaskKind.Color && mask?.a?.getOrNull(3) == 0f
        maskModule = if (brushing || picking) MaskModule.Shape else MaskModule.Light
        // Al entrar a una máscara la tira se recoge para no tapar la foto.
        maskRail = id == null
        if (id != null) addingMask = false
    }

    fun openModule(module: MaskModule) {
        maskModule = module
        if (module != MaskModule.Shape) {
            brushing = false
            picking = false
        }
    }

    /** Miniatura de una máscara, o de una de sus partes, en blanco y negro. */
    suspend fun maskThumb(k: Mask): Bitmap? {
        val all = if (edit.masks.any { it.id == k.id }) edit.masks else listOf(k)
        val bare = Edit(crop = edit.crop, masks = all.map { it.copy(values = emptyMap()) })
        return render { it.maskPreview(bare, k.id, 144) }
    }

    fun addMask(kind: MaskKind) = addMask(newMask(kind))

    private fun addMask(m: Mask) {
        if (edit.masks.size >= PhotoRenderer.MAX_MASKS) {
            message = warning(str(R.string.masks_limit, PhotoRenderer.MAX_MASKS))
            return
        }
        if (!MaskProgram.fits(edit.masks + m)) {
            message = warning(CROWDED)
            return
        }
        apply(edit.copy(masks = edit.masks + m))
        selectMask(m.id)
        if (m.kind != MaskKind.Brush && m.kind != MaskKind.Color) flashOverlay()
    }

    private var lastId = 0L
    private fun newId(): Long {
        lastId = max(System.currentTimeMillis(), lastId + 1)
        return lastId
    }

    private fun newMask(kind: MaskKind): Mask {
        val c = toSource(Offset(canvas.width / 2, canvas.height / 2))
        val aspect = srcSize.first.toFloat() / srcSize.second
        val top = toSource(Offset(canvas.width / 2, imageRect().top.coerceAtLeast(0f)))
        val (a, b) = when (kind) {
            MaskKind.Linear -> listOf(top.x, top.y, c.x, c.y) to ZERO
            MaskKind.Radial -> listOf(c.x, c.y, 0.25f * minOf(aspect, 1f), 0.25f * minOf(aspect, 1f)) to listOf(0f, 0.5f, 0f, 0f)
            MaskKind.Luminance -> listOf(0.6f, 1f, 0.15f, 0f) to ZERO
            else -> ZERO to ZERO
        }
        val n = edit.masks.count { it.kind == kind }
        return Mask(newId(), kind, if (n == 0) kind.label else "${kind.label} ${n + 1}", a = a, b = b)
    }

    // --- Combinar máscaras ---

    /** Combina la máscara abierta con una copia de [other]. */
    fun combine(op: MaskOp, other: Mask) {
        val k = mask ?: return
        val next = k.combine(op, other, ::newId)
        if (!MaskProgram.fits(edit.masks.map { if (it.id == k.id) next else it })) {
            message = warning(CROWDED)
            return
        }
        begin()
        updateMask { next }
        commit()
        combining = null
        flashOverlay()
    }

    fun combine(op: MaskOp, kind: MaskKind) = combine(op, newMask(kind).copy(name = kind.label))

    fun removePart(i: Int) {
        begin()
        updateMask { it.without(i) }
        commit()
        flashOverlay()
    }

    /**
     * Selecciona lo que se describe con palabras. Un modelo de OpenRouter ubica el objeto y el contorno
     * se traza en el teléfono. Con [op], el resultado se combina con la máscara abierta.
     */
    fun describeMask(wish: String, op: MaskOp? = null) {
        if (tracing || wish.isBlank()) return
        val target = maskId
        fun use(m: Mask) {
            if (op == null) addMask(m) else if (maskId == target) combine(op, m)
        }
        fun named(kind: MaskKind) = newMask(kind).let { if (op == null) it else it.copy(name = kind.label) }
        // Lo que el teléfono ya sabe detectar no necesita conexión.
        SIMPLE[wish.trim().lowercase().removePrefix("el ").removePrefix("al ").removePrefix("the ")]?.let { return use(named(it)) }
        val key = host.settings.apiKey ?: run {
            message = warning(str(R.string.key_needed_select))
            return
        }
        val source = uri
        val api = host.openRouter(key)
        traceApi = api
        tracing = true
        traceJob = viewModelScope.launch {
            try {
                val made = withComposed { shown ->
                    // La copia reducida es propia: la foto en pantalla puede liberarse mientras tanto.
                    val small = withContext(Dispatchers.Default) {
                        val k = min(1f, 1280f / max(shown.width, shown.height))
                        shown.downscale((shown.width * k).toInt(), (shown.height * k).toInt()).let { if (it === shown) it.copy(Bitmap.Config.ARGB_8888, false) else it }
                    }
                    // La foto se lee mientras responde el modelo, para no sumar las dos esperas.
                    val reading = async(Dispatchers.Default) { runCatching { host.scene.read(small) } }
                    val found = withContext(Dispatchers.IO) { api.select(host.settings.textModel, wish.trim(), small) }
                    val kind = when (found.kind) {
                        Target.Kind.Subject -> MaskKind.Subject
                        Target.Kind.Background -> MaskKind.Background
                        Target.Kind.Sky -> MaskKind.Sky
                        else -> null
                    }
                    if (kind != null) {
                        reading.cancel()
                        named(kind)
                    } else {
                        val r = reading.await().getOrThrow()
                        val area = withContext(Dispatchers.Default) { host.scene.select(r, found.hints)?.let(AreaCodec::encode) }
                            ?: throw AiException(str(R.string.trace_failed))
                        val name = found.label.ifBlank { wish.trim() }.replaceFirstChar(Char::uppercase).take(30)
                        Mask(newId(), MaskKind.Prompt, name, area = area)
                    }
                }
                if (made != null && uri == source && tool == Tool.Masks) use(made)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.e("Contraluz", "Selección con palabras", t)
                host.diary.note("Selección con palabras: ${t.javaClass.simpleName}")
                message = failure(
                    if (t is OutOfMemoryError) str(R.string.trace_memory)
                    else (t as? AiException)?.message ?: str(R.string.select_failed),
                )
            } finally {
                if (traceApi === api) {
                    tracing = false
                    traceApi = null
                }
            }
        }
    }

    fun stopTracing() {
        traceApi?.abort()
        traceApi = null
        traceJob?.cancel()
        tracing = false
    }

    /** Muestra la máscara en rojo un momento para que se vea qué abarca. */
    private fun flashOverlay() {
        overlay = true
        flashJob?.cancel()
        flashJob = viewModelScope.launch {
            detectJob?.join()
            delay(1600)
            overlay = false
        }
    }

    fun updateMask(f: (Mask) -> Mask) {
        val id = maskId ?: return
        change(edit.withMask(id, f))
    }

    /** Mueve el borde de lo detectado. Deja de compartir el contorno con otras máscaras, así que puede no caber. */
    fun refineMask(f: (Mask) -> Mask) {
        val id = maskId ?: return
        if (MaskProgram.fits(edit.withMask(id, f).masks)) updateMask(f) else message = warning(CROWDED)
    }

    fun changeMask(id: Long, f: (Mask) -> Mask) = apply(edit.withMask(id, f))

    private fun Edit.withMask(id: Long, f: (Mask) -> Mask) = copy(masks = masks.map { if (it.id == id) f(it) else it })

    fun duplicateMask(k: Mask) = addMask(k.copy(id = newId(), name = str(R.string.mask_copy_name, k.name).take(30)))

    fun deleteMask(id: Long) {
        if (maskId == id) selectMask(null)
        apply(edit.copy(masks = edit.masks.filter { it.id != id }))
    }

    fun pickColor(at: Offset) {
        val b = shown ?: return
        val p = toSource(at)
        val x = (p.x * b.width).toInt()
        val y = (p.y * b.height).toInt()
        if (x !in 0 until b.width || y !in 0 until b.height) return
        var r = 0f; var g = 0f; var bl = 0f; var n = 0
        for (dy in -4..4) for (dx in -4..4) {
            val c = b.getPixel((x + dx).coerceIn(0, b.width - 1), (y + dy).coerceIn(0, b.height - 1))
            r += app.celaje.render.Filters.linear(c shr 16 and 255)
            g += app.celaje.render.Filters.linear(c shr 8 and 255)
            bl += app.celaje.render.Filters.linear(c and 255)
            n++
        }
        val lab = app.celaje.render.Oklab.of(r / n, g / n, bl / n)
        begin()
        updateMask { it.copy(a = listOf(lab[0], lab[1], lab[2], if (it.a[3] > 0f) it.a[3] else 0.16f)) }
        commit()
        picking = false
        flashOverlay()
    }

    // --- Pincel ---

    /** Lo que ocupa el pincel en pantalla, en píxeles. */
    fun brushOnScreen() = screenRadius(brushRadius())

    /** Lo mismo para el trazo en curso, que puede ser más fino por la presión del lápiz. */
    fun strokeOnScreen() = brushOnScreen() * penWidth

    /** La zona para la IA solo indica dónde, así que siempre se marca entera. */
    val strokeOpacity get() = if (tool == Tool.Ai && studio.retouching == null) 1f else brushOpacity

    fun setPressure(on: Boolean) {
        pressing = on
        host.settings.penPressure = on
    }

    /** [pressure] es la del lápiz, o null si se pinta con el dedo. */
    fun strokeStart(at: Offset, pressure: Float? = null) {
        // En una máscara invertida, pintar debe seguir agregando a lo que se ve seleccionado.
        val flip = tool == Tool.Masks && mask?.invert == true
        val varies = pressure != null && pressing && !(tool == Tool.Ai && studio.lasso)
        penWidth = if (varies) pressWidth(pressure!!) else 1f
        val s = Stroke(
            listOf(toSource(at)), brushRadius(), brushHard, erasing != flip, opacity = strokeOpacity,
            press = if (varies) listOf(penWidth) else emptyList(),
        )
        if (tool == Tool.Ai) {
            studio.live = s.copy(fill = studio.lasso, erase = studio.erasing)
            return
        }
        begin()
        updateMask { it.copy(strokes = it.strokes + s) }
    }

    fun strokeMove(at: Offset, pressure: Float? = null) {
        val p = toSource(at)
        fun Stroke.plus() = copy(pts = pts + p, press = if (press.isEmpty()) press else press + penWidth)
        val drawing = if (tool == Tool.Ai) studio.live else mask?.strokes?.lastOrNull()
        // Se acerca poco a poco a la presión medida, para que el borde no tiemble.
        if (pressure != null && drawing?.press?.isNotEmpty() == true) penWidth = round((penWidth + (pressWidth(pressure) - penWidth) * 0.4f) * 100f) / 100f
        if (tool == Tool.Ai) {
            studio.live = studio.live?.plus()
            return
        }
        updateMask { k ->
            val s = k.strokes.lastOrNull() ?: return@updateMask k
            k.copy(strokes = k.strokes.dropLast(1) + s.plus())
        }
    }

    fun strokeEnd() { if (tool == Tool.Ai) studio.strokeDone() else commit() }

    /** Dos dedos sobre la foto: era un gesto de zoom, no un trazo. */
    fun strokeCancel() {
        if (tool == Tool.Ai) studio.live = null
        else gesture?.let { edit = it; gesture = null }
    }

    /**
     * Decide si un toque pinta. Mientras se usa el lápiz, los dedos solo mueven la foto; el botón del
     * lápiz borra.
     */
    fun paints(pen: Boolean, button: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (pen) penAt = now
        // Con el historial abierto la foto solo se mira.
        if (history) return false
        val allowed = pen || now - penAt > 20_000
        if (tool == Tool.Ai) {
            if (pen) studio.penDown(button)
            return allowed && studio.painting
        }
        val on = tool == Tool.Masks && brushing && mask != null
        if (on && pen && button) erasing = true
        return on && allowed
    }

    /** El pincel mantiene su tamaño en pantalla, así que al acercarse pinta más fino. */
    fun brushRadius() = brushSize / zoom

    // --- Correcciones ---

    fun healTap(at: Offset) {
        val p = toSource(at)
        val hit = edit.heals.indexOfFirst {
            (toScreen(Pt(it.x, it.y)) - at).getDistance() < max(screenRadius(it.radius), 40f)
        }
        if (hit >= 0) {
            healIndex = if (healIndex == hit) null else hit
            return
        }
        val b = photo ?: return
        if (p.x !in 0f..1f || p.y !in 0f..1f) return
        val r = healSize / zoom
        val (sx, sy) = Healer.findSource(b, p.x, p.y, r)
        apply(edit.copy(heals = edit.heals + Heal(p.x, p.y, sx, sy, r, healClone)))
        healIndex = edit.heals.lastIndex
    }

    fun updateHeal(f: (Heal) -> Heal) {
        val i = healIndex ?: return
        change(edit.copy(heals = edit.heals.mapIndexed { k, h -> if (k == i) f(h) else h }))
    }

    fun deleteHeal() {
        val i = healIndex ?: return
        healIndex = null
        apply(
            edit.copy(
                heals = edit.heals.filterIndexed { k, _ -> k != i },
                layers = edit.layers.map { if (it.heals > i) it.copy(heals = it.heals - 1) else it },
            ),
        )
    }

    private var composedLayers: List<Layer> = emptyList()
    /** Copias que alguien está leyendo y no se pueden liberar todavía. */
    private val inUse = ArrayList<Bitmap>()

    /** Usa los mapas de la escena que corresponden a las capas visibles. */
    private suspend fun refreshMaps() {
        val key = store.mapsKey(uri ?: return, edit)
        if (key == mapsFor && maps != null) return
        val saved = withContext(Dispatchers.IO) { store.loadMaps(key) }
        if (saved == null) {
            if (edit.needsAi) detect(auto = true)
            return
        }
        maps = saved
        mapsFor = key
        hasAi = true
        view?.withRenderer { it.setAi(saved) }
    }

    private fun reheal() {
        // Una sola copia a la vez: al arrastrar llegan cambios más rápido de lo que se aplican.
        healAgain = true
        if (healJob?.isActive == true) return
        healJob = viewModelScope.launch {
            while (healAgain) {
                healAgain = false
                val b = photo ?: return@launch
                val e = trial?.let { edit.copy(layers = edit.layers + it) } ?: edit
                // Una capa puede cambiar mucho la luz de una zona, así que el análisis se rehace.
                val fresh = e.layers != composedLayers
                val (out, a) = try {
                    withContext(Dispatchers.Default) {
                        val o = Layers.apply(b, e, store.layers)
                        o to if (fresh) Analysis.of(o) else null
                    }
                } catch (e: OutOfMemoryError) {
                    message = failure(str(R.string.change_memory))
                    return@launch
                }
                if (photo !== b) return@launch
                val old = shown
                shown = out
                composedLayers = e.layers
                if (a != null) analysis = a
                thumbsFor = null
                val done = CompletableDeferred<Unit>()
                val v = view ?: return@launch
                v.withRenderer { r ->
                    r.setPhoto(out, a)
                    done.complete(Unit)
                }
                // La copia anterior ya no la usa nadie cuando la nueva está en la GPU.
                val free = withTimeoutOrNull(2000) { done.await() } != null
                if (free && old != null && old !== b && old !== out && old !in inUse) old.recycle()
                if (trial == null) refreshMaps()
            }
        }
    }

    // --- Capas generadas ---

    /** La foto tal como se ve ahora, para dibujar encima. */
    suspend fun capture(side: Int): Bitmap? = render { it.preview(edit, side) }

    /** Una copia de la foto original, sin ningún cambio. */
    suspend fun original(side: Int): Bitmap? = withContext(Dispatchers.Default) {
        val u = uri ?: return@withContext null
        // Las ediciones antiguas pueden partir de una imagen generada, que no es la original.
        val b = (if (edit.baseFile == null) photo else runCatching { Photos.decode(getApplication(), u, side) }.getOrNull()) ?: return@withContext null
        val k = min(1f, side / max(b.width, b.height).toFloat())
        b.downscale((b.width * k).toInt(), (b.height * k).toInt()).let { if (it === b) it.copy(Bitmap.Config.ARGB_8888, false) else it }
    }

    /** Muestra una capa sobre la foto sin guardarla en la edición. */
    fun tryLayer(l: Layer?) {
        if (trial == l) return
        trial = l
        reheal()
    }

    fun addLayer(l: Layer) {
        trial = null
        apply(edit.copy(layers = edit.layers + l.copy(heals = edit.heals.size)))
    }

    fun updateLayer(id: Long, f: (Layer) -> Layer) = change(edit.copy(layers = edit.layers.map { if (it.id == id) f(it) else it }))

    fun deleteLayer(id: Long) = apply(edit.copy(layers = edit.layers.filter { it.id != id }))

    /** Presta la foto tal como se ve, con parches y capas pero sin ajustes. */
    suspend fun <T> withComposed(block: suspend (Bitmap) -> T): T? {
        healJob?.join()
        val b = shown ?: return null
        inUse += b
        try {
            return block(b)
        } finally {
            inUse -= b
        }
    }

    /** Lo mismo a tamaño completo. Es costoso: solo cuando la vista previa no alcanza. */
    suspend fun composedFull(): Bitmap? = withContext(Dispatchers.Default) {
        val u = uri ?: return@withContext null
        try {
            val e = edit
            Layers.apply(Photos.decode(getApplication(), store.source(u, e), null), e, store.layers)
        } catch (t: OutOfMemoryError) {
            null
        }
    }

    /** Muestra la foto sin capas ni ajustes mientras se mantiene presionada. */
    fun compare(on: Boolean) {
        if (comparing == on) return
        comparing = on
        if (edit.layers.isEmpty() && trial == null) return
        val b = (if (on) photo else shown) ?: return
        view?.withRenderer { it.setPhoto(b, null) }
    }

    /**
     * Lo mismo cuando solo mejoran el resultado: no insiste donde el análisis ya cerró la app, ni avisa si falla.
     */
    suspend fun spareMaps(): AiMaps? {
        val u = uri ?: return null
        detectJob?.join()
        val key = store.mapsKey(u, edit)
        if (maps == null || mapsFor != key) {
            if (host.scene.risky) return null
            detect(quiet = true)
            detectJob?.join()
        }
        return maps.takeIf { mapsFor == key }
    }

    /** Mapas de la escena actual; los calcula si hace falta. */
    suspend fun sceneMaps(): AiMaps? {
        detect()
        detectJob?.join()
        // Si estaba en marcha un análisis anterior a la última capa, se repite.
        detect()
        detectJob?.join()
        return maps
    }

    // --- IA en el teléfono ---

    fun detect(auto: Boolean = false, quiet: Boolean = false) {
        val u = uri ?: return
        val key = store.mapsKey(u, edit)
        if (maps != null && mapsFor == key || detectJob?.isActive == true) return
        if (auto && host.scene.risky) {
            message = warning(str(R.string.scene_failed_before))
            return
        }
        val b = photo ?: return
        detecting = true
        detectJob = viewModelScope.launch {
            try {
                val m = withComposed { seen ->
                    withContext(Dispatchers.Default) { host.scene.analyze(seen).also { store.saveMaps(key, it) } }
                } ?: return@launch
                if (photo !== b) return@launch
                maps = m
                mapsFor = key
                hasAi = true
                view?.withRenderer { it.setAi(m) }
            } catch (t: Throwable) {
                android.util.Log.e("Contraluz", "Detección", t)
                if (!quiet) message = failure(str(R.string.scene_failed))
            } finally {
                detecting = false
            }
        }
    }

    // --- Desenfoque ---

    /** Qué hay a cada distancia, de lejos a cerca; null mientras no se ha analizado la foto. */
    val distances get() = maps?.distances
    val hasSubject get() = maps?.subjectZone != null

    /** Zona nítida de lejos (0) a cerca (1). */
    val focusZone get() = AiMaps.zone(edit, maps?.zone ?: 0.7f..1f)

    fun withFocus(z: ClosedFloatingPointRange<Float>) =
        edit.set(Params.focus, (z.start + z.endInclusive) * 50f).set(Params.focusRange, (z.endInclusive - z.start) * 50f).set(Params.protectSubject, 1f)

    /** La zona nítida vuelve a seguir al sujeto. */
    fun autoFocus() {
        picking = false
        apply(edit.set(Params.focus, Params.focus.default).set(Params.focusRange, Params.focusRange.default).set(Params.protectSubject, 1f))
    }

    /** Enfoca lo que está a la distancia del punto tocado. */
    fun focusAt(at: Offset) {
        val m = maps ?: return
        val p = toSource(at)
        if (p.x !in 0f..1f || p.y !in 0f..1f) return
        val x = (p.x * m.w).toInt().coerceIn(0, m.w - 1)
        val y = (p.y * m.h).toInt().coerceIn(0, m.h - 1)
        val i = y * m.w + x
        val subject = m.subjectZone
        // Tocar al sujeto lo enfoca entero, no solo la parte que está a esa distancia.
        val zone = if (subject != null && m.subject.d[i] > 0.5f) m.zone
        else (m.depth.d[i] - TOUCHED).coerceAtLeast(0f)..(m.depth.d[i] + TOUCHED).coerceAtMost(1f)
        val e = withFocus(zone)
        apply(if (e[Params.lensBlur] == 0f) e.set(Params.lensBlur, 30f) else e, Params.focus.label)
        picking = false
    }

    // --- IA con OpenRouter ---

    val hasKey get() = host.settings.apiKey != null

    private fun online(label: String, work: suspend (OpenRouter) -> Unit) {
        val key = host.settings.apiKey ?: run {
            message = warning(str(R.string.key_needed))
            return
        }
        if (busy != null) return
        busy = label
        progress = -1f
        viewModelScope.launch {
            try {
                work(host.openRouter(key))
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.e("Contraluz", "OpenRouter", t)
                host.diary.note("IA en línea: ${t.javaClass.simpleName}")
                message = failure(
                    if (t is OutOfMemoryError) str(R.string.memory_ai)
                    else (t as? AiException)?.message ?: str(R.string.edit_failed),
                )
            } finally {
                busy = null
            }
        }
    }

    fun aiSuggest(wish: String, extras: List<Extra> = emptyList()) = online(str(R.string.status_thinking)) { api ->
        val base = render { it.preview(edit.withLook(Edit()).copy(masks = emptyList()), 1024) } ?: return@online
        val e = withContext(Dispatchers.IO) { api.suggest(host.settings.textModel, wish, base, edit, extras) }
        apply(e, str(R.string.style_step, wish.ifBlank { str(R.string.style_automatic) }.take(28)))
        message = success(str(R.string.style_done))
    }

    // --- Exportar ---

    fun export(o: ExportOptions, done: (Uri) -> Unit) {
        val u = uri ?: return
        if (busy != null) return
        busy = str(R.string.status_exporting)
        progress = 0f
        viewModelScope.launch {
            try {
                detectJob?.join()
                val e = edit
                val out = withContext(Dispatchers.Default) {
                    Export.run(getApplication(), u, e, o) { progress = it }
                }
                done(out)
            } catch (t: Throwable) {
                android.util.Log.e("Contraluz", "Exportar", t)
                message = failure(
                    if (t is OutOfMemoryError) str(R.string.export_memory)
                    else str(R.string.export_failed),
                )
            } finally {
                busy = null
                progress = -1f
            }
        }
    }

    companion object {
        const val ORIGINAL = "original"
        const val MINE = "Míos"
        /** Cuánto se extiende la zona nítida a cada lado de la distancia tocada. */
        private const val TOUCHED = 0.07f
        private val CROWDED get() = str(R.string.masks_crowded)
        private val SIMPLE = mapOf("cielo" to MaskKind.Sky, "sujeto" to MaskKind.Subject, "fondo" to MaskKind.Background,
            "sky" to MaskKind.Sky, "subject" to MaskKind.Subject, "background" to MaskKind.Background)
        private val ZERO = listOf(0f, 0f, 0f, 0f)

        /**
         * Parte del grosor del pincel que se usa con una presión de 0 a 1. Se llega al total antes del tope, que
         * es incómodo de alcanzar, y un lápiz que no mide la presión informa siempre 1: pinta con el grosor completo.
         */
        fun pressWidth(pressure: Float) = round((0.4f + 0.6f * (pressure / 0.85f).coerceIn(0f, 1f).pow(0.8f)) * 100f) / 100f
    }
}

/** Exportación de una foto con sus ajustes; la usan el editor y la galería. */
object Export {
    private val lock = Any()

    fun run(app: Application, uri: Uri, e: Edit, o: ExportOptions, progress: (Float) -> Unit = {}): Uri = synchronized(lock) {
        val c = app as ContraluzApp
        val source = c.store.source(uri, e)
        val full = Photos.decode(app, source, null)
        val flat = Layers.apply(full, e, c.store.layers)
        if (flat !== full) full.recycle()
        val key = c.store.mapsKey(uri, e)
        val maps = if (e.needsAi) c.store.loadMaps(key) ?: c.scene.analyze(flat).also { c.store.saveMaps(key, it) } else null
        val rest = e.copy(heals = emptyList(), layers = emptyList())
        val out = c.diary.time("Exportar") { Exporter.render(app.assets, flat, rest, maps, o.maxSide, disposable = true, progress = progress) }
        Photos.save(app, out, uri, o).also { out.recycle() }
    }
}
