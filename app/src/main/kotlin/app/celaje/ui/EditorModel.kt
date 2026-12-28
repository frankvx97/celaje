package app.celaje.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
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
import app.celaje.CelajeApp
import app.celaje.ai.AiException
import app.celaje.ai.OpenRouter
import app.celaje.ai.RegionEdit
import app.celaje.data.ExportOptions
import app.celaje.data.Photos
import app.celaje.model.Crop
import app.celaje.model.Edit
import app.celaje.model.Heal
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.Params
import app.celaje.model.Preset
import app.celaje.model.Presets
import app.celaje.model.Pt
import app.celaje.model.Stroke
import app.celaje.render.AiMaps
import app.celaje.render.Analysis
import app.celaje.render.AutoTune
import app.celaje.render.Device
import app.celaje.render.Exporter
import app.celaje.render.Frame
import app.celaje.render.Geometry
import app.celaje.render.Healer
import app.celaje.render.Histogram
import app.celaje.render.PhotoRenderer
import app.celaje.render.PhotoView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max

enum class Tool(val label: String) {
    Presets("Presets"), Crop("Encuadre"), Light("Luz"), Color("Color"), Effects("Efectos"), Blur("Fondo"),
    Masks("Máscaras"), Heal("Corregir"), Detail("Detalle"), Optics("Óptica"), Ai("IA")
}

class EditorModel(app: Application) : AndroidViewModel(app) {
    private val celaje = app as CelajeApp
    private val store = celaje.store

    var uri: Uri? = null
        private set
    var edit by mutableStateOf(Edit())
        private set
    var ready by mutableStateOf(false)
        private set
    var tool by mutableStateOf(Tool.Light)
        private set
    var message by mutableStateOf<String?>(null)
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
    var srcSize by mutableStateOf(1 to 1)
        private set

    // Vista
    var canvas by mutableStateOf(Size.Zero)
    var zoom by mutableFloatStateOf(1f)
        private set
    var pan by mutableStateOf(Offset.Zero)
        private set

    // Máscaras, pinceles y parches
    var maskId by mutableStateOf<Long?>(null)
    var brushing by mutableStateOf(false)
    var erasing by mutableStateOf(false)
    var brushSize by mutableFloatStateOf(0.05f)
    var brushHard by mutableFloatStateOf(0.3f)
    var overlay by mutableStateOf(false)
    var picking by mutableStateOf(false)
    var healSize by mutableFloatStateOf(0.025f)
    var healClone by mutableStateOf(false)
    var healIndex by mutableStateOf<Int?>(null)
    var aiStrokes by mutableStateOf<List<Stroke>>(emptyList())

    var userPresets by mutableStateOf<List<Preset>>(emptyList())
        private set
    val presetThumbs = mutableStateMapOf<String, Bitmap>()
    private var thumbsFor: Any? = null

    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    private var gesture: Edit? = null

    private var photo: Bitmap? = null
    private var shown: Bitmap? = null
    private var analysis: Analysis? = null
    private var maps: AiMaps? = null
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
        undo.clear()
        redo.clear()
        syncHistory()
        presetThumbs.clear()
        thumbsFor = null
        userPresets = store.userPresets()
        viewModelScope.launch {
            try {
                val e = withContext(Dispatchers.IO) { store.load(source) }
                edit = e
                loadBase(e)
                ready = true
            } catch (t: Throwable) {
                message = "No se pudo abrir la foto. Puede que se haya movido o que el formato no sea compatible."
                uri = null
            }
        }
    }

    private suspend fun loadBase(e: Edit) {
        val source = store.source(uri!!, e)
        withContext(Dispatchers.Default) {
            val b = celaje.diary.time("Abrir foto") { Photos.decode(getApplication(), source, Device.limits.previewSide) }
            celaje.diary.note("Vista previa de ${b.width} x ${b.height}")
            val healed = Healer.apply(b, e.heals)
            val a = celaje.diary.time("Preparar foto") { Analysis.of(healed) }
            photo = b
            shown = healed
            analysis = a
            maps = store.loadMaps(source)
        }
        srcSize = photo!!.width to photo!!.height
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
        val old = edit
        edit = e
        if (e.heals != old.heals) reheal()
        if (e.needsAi && maps == null) detect()
    }

    fun commit() {
        val g = gesture ?: return
        gesture = null
        if (g == edit) return
        undo.addLast(g)
        if (undo.size > 100) undo.removeFirst()
        redo.clear()
        syncHistory()
        save()
    }

    /** Cambio de un solo paso. */
    fun apply(e: Edit) {
        begin()
        change(e)
        commit()
    }

    private fun travel(from: ArrayDeque<Edit>, to: ArrayDeque<Edit>) {
        val e = from.removeLastOrNull() ?: return
        gesture = null
        val old = edit
        to.addLast(old)
        syncHistory()
        if (e.masks.none { it.id == maskId }) selectMask(null)
        healIndex = null
        if (e.baseFile != old.baseFile) rebase(e) else change(e)
        save()
    }

    fun undo() = travel(undo, redo)
    fun redo() = travel(redo, undo)

    private fun syncHistory() {
        canUndo = undo.isNotEmpty()
        canRedo = redo.isNotEmpty()
    }

    private fun rebase(e: Edit) {
        edit = e
        maps = null
        hasAi = false
        viewModelScope.launch {
            runCatching { loadBase(e) }.onFailure { message = "No se pudo recuperar esa versión de la foto." }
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
        val thumb = if (e.isIdentity) null else render { it.preview(e, 640) }
        runCatching { withContext(Dispatchers.IO) { store.save(u, e, thumb) } }
            .onFailure { if (it is CancellationException) throw it else message = "No se pudo guardar la edición. Revisa el espacio libre." }
        Unit
    }

    fun close(done: () -> Unit) {
        saveJob?.cancel()
        commit()
        saveJob?.cancel()
        viewModelScope.launch {
            if (ready) saveNow()
            uri = null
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

    private val cropping get() = tool == Tool.Crop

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
        val brushOn = overlay || brushing
        return Frame(
            e, r.left, r.top, r.width, r.height,
            showMask = if (tool == Tool.Masks && brushOn) maskId else null, original = comparing,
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

    fun selectTool(t: Tool) {
        commit()
        tool = t
        brushing = false
        picking = false
        healIndex = null
        aiStrokes = emptyList()
        if (t != Tool.Masks) selectMask(null)
        if (t == Tool.Crop) {
            zoom = 1f
            pan = Offset.Zero
        }
        if (t == Tool.Presets) presetPreviews()
        if (t == Tool.Blur) detect()
    }

    // --- Presets y ajuste automático ---

    fun presetPreviews() {
        val key = listOf(uri, edit.baseFile, edit.crop, userPresets.size)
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

    fun usePreset(p: Preset?) = apply(if (p == null) edit.withLook(Edit()) else p.applyTo(edit, 1f))

    fun savePreset(name: String) {
        val look = edit.look()
        val p = Preset("mine/${System.currentTimeMillis()}", name.trim(), MINE, look.values, look.curves)
        userPresets = listOf(p) + userPresets
        store.saveUserPresets(userPresets)
        message = "Preset «${p.name}» guardado"
        if (tool == Tool.Presets) presetPreviews()
    }

    fun deletePreset(p: Preset) {
        userPresets = userPresets.filter { it.id != p.id }
        presetThumbs.remove(p.id)
        store.saveUserPresets(userPresets)
    }

    fun auto() = analysis?.let { apply(AutoTune.apply(edit, it.stats)) }

    fun copyLook() {
        celaje.clipboard = edit.look()
        message = "Ajustes copiados"
    }

    val canPaste get() = celaje.clipboard != null

    fun pasteLook() { celaje.clipboard?.let { apply(edit.withLook(it)) } }

    fun reset() {
        selectMask(null)
        healIndex = null
        if (edit.baseFile == null) apply(Edit()) else {
            undo.addLast(edit)
            redo.clear()
            syncHistory()
            rebase(Edit())
            save()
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
        picking = mask?.kind == MaskKind.Color && mask?.a?.getOrNull(3) == 0f
    }

    fun addMask(kind: MaskKind) {
        if (edit.masks.size >= PhotoRenderer.MAX_MASKS) {
            message = "Puedes usar hasta ${PhotoRenderer.MAX_MASKS} máscaras por foto"
            return
        }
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
        val m = Mask(System.currentTimeMillis(), kind, if (n == 0) kind.label else "${kind.label} ${n + 1}", a = a, b = b)
        apply(edit.copy(masks = edit.masks + m))
        selectMask(m.id)
        if (kind != MaskKind.Brush && kind != MaskKind.Color) flashOverlay()
    }

    /** Muestra la máscara en rojo un momento para que se vea qué abarca. */
    private fun flashOverlay() {
        overlay = true
        viewModelScope.launch {
            detectJob?.join()
            delay(1200)
            overlay = false
        }
    }

    fun updateMask(f: (Mask) -> Mask) {
        val id = maskId ?: return
        change(edit.copy(masks = edit.masks.map { if (it.id == id) f(it) else it }))
    }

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

    fun strokeStart(at: Offset) {
        val s = Stroke(listOf(toSource(at)), brushRadius(), brushHard, erasing)
        if (tool == Tool.Ai) {
            aiStrokes = aiStrokes + s
            return
        }
        begin()
        updateMask { it.copy(strokes = it.strokes + s) }
    }

    fun strokeMove(at: Offset) {
        val p = toSource(at)
        fun extend(l: List<Stroke>): List<Stroke> {
            val s = l.lastOrNull() ?: return l
            return l.dropLast(1) + s.copy(pts = s.pts + p)
        }
        if (tool == Tool.Ai) aiStrokes = extend(aiStrokes) else updateMask { it.copy(strokes = extend(it.strokes)) }
    }

    fun strokeEnd() { if (tool != Tool.Ai) commit() }

    /** Dos dedos sobre la foto: era un gesto de zoom, no un trazo. */
    fun strokeCancel() {
        if (tool == Tool.Ai) aiStrokes = aiStrokes.dropLast(1)
        else gesture?.let { edit = it; gesture = null }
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
        apply(edit.copy(heals = edit.heals.filterIndexed { k, _ -> k != i }))
    }

    private fun reheal() {
        // Una sola copia a la vez: al arrastrar llegan cambios más rápido de lo que se aplican.
        healAgain = true
        if (healJob?.isActive == true) return
        healJob = viewModelScope.launch {
            while (healAgain) {
                healAgain = false
                val b = photo ?: return@launch
                val h = edit.heals
                val out = try {
                    withContext(Dispatchers.Default) { Healer.apply(b, h) }
                } catch (e: OutOfMemoryError) {
                    message = "No hay memoria suficiente para esta corrección"
                    return@launch
                }
                if (photo !== b) return@launch
                val old = shown
                shown = out
                val done = CompletableDeferred<Unit>()
                val v = view ?: return@launch
                v.withRenderer { r ->
                    r.setPhoto(out, null)
                    done.complete(Unit)
                }
                // La copia anterior ya no la usa nadie cuando la nueva está en la GPU.
                if (withTimeoutOrNull(2000) { done.await() } != null && old != null && old !== b && old !== out) old.recycle()
            }
        }
    }

    // --- IA en el teléfono ---

    fun detect(auto: Boolean = false) {
        if (maps != null || detectJob?.isActive == true) return
        if (auto && celaje.scene.risky) {
            message = "El análisis de la escena falló la última vez. Entra a Fondo para reintentarlo."
            return
        }
        val b = photo ?: return
        val source = store.source(uri ?: return, edit)
        detecting = true
        detectJob = viewModelScope.launch {
            try {
                val m = withContext(Dispatchers.Default) { celaje.scene.analyze(b).also { store.saveMaps(source, it) } }
                if (photo !== b) return@launch
                maps = m
                hasAi = true
                view?.withRenderer { it.setAi(m) }
            } catch (t: Throwable) {
                android.util.Log.e("Celaje", "Detección", t)
                message = "No se pudo analizar la escena"
            } finally {
                detecting = false
            }
        }
    }

    fun autoFocus() = maps?.focus?.times(100f) ?: 100f

    fun focusAt(at: Offset) {
        val m = maps ?: return
        val p = toSource(at)
        val x = (p.x * m.w).toInt().coerceIn(0, m.w - 1)
        val y = (p.y * m.h).toInt().coerceIn(0, m.h - 1)
        val i = y * m.w + x
        apply(
            edit.set(Params.focus, m.depth.d[i] * 100f).set(Params.protectSubject, if (m.subject.d[i] > 0.4f) 1f else 0f)
                .let { if (it[Params.lensBlur] == 0f) it.set(Params.lensBlur, 50f) else it },
        )
        picking = false
    }

    // --- IA con OpenRouter ---

    val hasKey get() = celaje.settings.apiKey != null

    private fun online(label: String, work: suspend (OpenRouter) -> Unit) {
        val key = celaje.settings.apiKey ?: run {
            message = "Agrega tu clave de OpenRouter en Ajustes para usar esta función"
            return
        }
        if (busy != null) return
        busy = label
        progress = -1f
        viewModelScope.launch {
            try {
                work(OpenRouter(key))
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                android.util.Log.e("Celaje", "OpenRouter", t)
                celaje.diary.note("IA en línea: ${t.javaClass.simpleName}")
                message = if (t is OutOfMemoryError) "No hay memoria suficiente para editar esta foto con IA."
                else (t as? AiException)?.message ?: "No se pudo completar la edición"
            } finally {
                busy = null
            }
        }
    }

    fun aiSuggest(wish: String) = online("Pensando los ajustes…") { api ->
        val base = render { it.preview(edit.withLook(Edit()).copy(masks = emptyList()), 1024) } ?: return@online
        val e = withContext(Dispatchers.IO) { api.suggest(celaje.settings.textModel, wish, base, edit) }
        apply(e)
        message = "Listo. Puedes afinar cada control."
    }

    fun aiEdit(prompt: String) = online("Creando la nueva versión…") { api ->
        val u = uri ?: return@online
        val from = edit
        val strokes = aiStrokes
        val path = withContext(Dispatchers.IO) {
            val full = Photos.decode(getApplication(), store.source(u, from), null)
            val healed = Healer.apply(full, from.heals)
            val model = celaje.settings.imageModel
            val out = if (strokes.isEmpty()) {
                RegionEdit.whole(healed) {
                    api.editImage(
                        model,
                        "Edit this photo as requested, keeping the same framing, perspective and everything not mentioned " +
                            "unchanged. The result must look like a real photograph. Request: $prompt",
                        it,
                    )
                }
            } else {
                RegionEdit.region(healed, strokes) { photo, marked ->
                    api.editImage(
                        model,
                        "The first image is the photo to edit. The second image is the same photo with the target area painted red, " +
                            "for reference only. Return the first image with this change applied only inside the red area, matching " +
                            "lighting, texture, grain and perspective, with no trace of red: " +
                            prompt.ifBlank { "remove what is there and fill in the natural background" },
                        photo, marked,
                    )
                }
            }
            store.saveBase(out)
        }
        aiStrokes = emptyList()
        undo.addLast(from)
        redo.clear()
        syncHistory()
        rebase(edit.copy(baseFile = path, heals = emptyList()))
        save()
        message = "Nueva versión lista. Puedes deshacerla cuando quieras."
    }

    // --- Exportar ---

    fun export(o: ExportOptions, done: (Uri) -> Unit) {
        val u = uri ?: return
        if (busy != null) return
        busy = "Exportando…"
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
                android.util.Log.e("Celaje", "Exportar", t)
                message = if (t is OutOfMemoryError) "No hay memoria suficiente. Prueba con un tamaño menor."
                else "No se pudo exportar la foto"
            } finally {
                busy = null
                progress = -1f
            }
        }
    }

    companion object {
        const val ORIGINAL = "original"
        const val MINE = "Míos"
        private val ZERO = listOf(0f, 0f, 0f, 0f)
    }
}

/** Exportación de una foto con sus ajustes; la usan el editor y la galería. */
object Export {
    private val lock = Any()

    fun run(app: Application, uri: Uri, e: Edit, o: ExportOptions, progress: (Float) -> Unit = {}): Uri = synchronized(lock) {
        val c = app as CelajeApp
        val source = c.store.source(uri, e)
        val full = Photos.decode(app, source, null)
        val maps = if (e.needsAi) c.store.loadMaps(source) ?: c.scene.analyze(full).also { c.store.saveMaps(source, it) } else null
        val out = c.diary.time("Exportar") { Exporter.render(app.assets, full, e, maps, o.maxSide, disposable = true, progress = progress) }
        Photos.save(app, out, uri, o).also { out.recycle() }
    }
}
