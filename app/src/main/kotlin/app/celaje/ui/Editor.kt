package app.celaje.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Camera
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Details
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material.icons.rounded.Healing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.LensBlur
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.celaje.ContraluzApp
import app.celaje.R
import app.celaje.model.Edit
import app.celaje.render.Histogram
import app.celaje.render.PhotoView
import app.celaje.str

val Tool.icon: ImageVector
    get() = when (this) {
        Tool.Presets -> Icons.Rounded.Style
        Tool.Crop -> Icons.Rounded.Crop
        Tool.Light -> Icons.Rounded.LightMode
        Tool.Color -> Icons.Rounded.Palette
        Tool.Effects -> Icons.Rounded.Flare
        Tool.Blur -> Icons.Rounded.LensBlur
        Tool.Masks -> Icons.Rounded.Tonality
        Tool.Heal -> Icons.Rounded.Healing
        Tool.Detail -> Icons.Rounded.Details
        Tool.Optics -> Icons.Rounded.Camera
        Tool.Ai -> Icons.Rounded.AutoAwesome
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(m: EditorModel, onClose: () -> Unit, onSettings: () -> Unit) {
    var exporting by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var ratio by remember { mutableStateOf<Float?>(null) }
    // Con el teclado abierto solo queda lo necesario para escribir: el resto del alto es para la foto.
    val writing = WindowInsets.isImeVisible && m.tool.alone && !m.history

    BackHandler {
        when {
            m.busy != null -> Unit
            m.history -> m.openHistory(false)
            m.tool == Tool.Ai -> if (!m.studio.back()) m.leaveTool()
            m.tracing -> m.stopTracing()
            m.combining != null -> m.combining = null
            m.brushing || m.picking -> { m.brushing = false; m.picking = false }
            m.maskId != null -> m.selectMask(null)
            m.addingMask && m.edit.masks.isNotEmpty() -> m.addingMask = false
            m.tool == Tool.Masks -> m.leaveTool()
            else -> onClose()
        }
    }

    Column(Modifier.fillMaxSize().background(Ink.back)) {
        if (writing) Spacer(Modifier.statusBarsPadding())
        else TopBar(m, onClose, onExport = { exporting = true }, onSavePreset = { naming = true })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PhotoCanvas(m)
            if (m.cropping) CropOverlay(m, ratio, Modifier.fillMaxSize())
            else PhotoGestures(m, Modifier.fillMaxSize())
            if (!m.history && m.tool in setOf(Tool.Light, Tool.Color, Tool.Effects, Tool.Presets)) m.histogram?.let {
                HistogramView(it, Modifier.align(Alignment.TopEnd).padding(10.dp))
            }
            BrushPreview(
                m.brushOnScreen(), 1f - m.brushHard, m.brushShown && !m.comparing, Modifier.fillMaxSize(),
                if (if (m.tool == Tool.Ai) m.studio.erasing else m.erasing) Color.White else Ink.accent,
                m.strokeOpacity,
            )
            if (!m.ready) CircularProgressIndicator(Modifier.align(Alignment.Center).size(34.dp), color = Ink.accent, trackColor = Ink.line)
            if (m.ready && !writing) PhotoButtons(m, Modifier.align(Alignment.BottomStart).padding(10.dp))
            if (m.tool == Tool.Masks && !m.history && !writing && m.edit.masks.isNotEmpty())
                MaskRail(m, Modifier.align(Alignment.CenterEnd).padding(vertical = 10.dp, horizontal = 8.dp))
            Status(m, Modifier.align(Alignment.TopCenter))
            // Por encima de los botones de la foto, para que se puedan usar mientras se lee.
            ToastHost(m.message, Modifier.align(Alignment.BottomCenter).padding(bottom = if (m.ready && !writing) 50.dp else 0.dp)) { m.message = null }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Ink.panel)
                .imePadding().navigationBarsPadding(),
        ) {
            when {
                m.ready && m.history -> HistoryPanel(m)
                m.ready && m.tool == Tool.Masks -> MaskPanel(m, writing, onSettings)
                m.ready && m.tool == Tool.Ai -> AiPanel(m, writing, onSettings)
                else -> {
                    Box(Modifier.fillMaxWidth().height(if (m.tool == Tool.Presets) 212.dp else 248.dp)) {
                        if (m.ready) ToolPanel(m, ratio) { ratio = it }
                    }
                    ToolBar(m)
                }
            }
        }
    }

    m.studio.drawing?.let { SketchEditor(it, { m.studio.drawing = null }) { marks -> m.studio.sketched(it, marks) } }
    Box(Modifier.fillMaxSize()) { Working(m.busy, m.progress) }
    if (exporting) ExportSheet(m) { exporting = false }
    if (naming) NameDialog(str(R.string.preset_save), str(R.string.name), str(R.string.save), { naming = false }) { m.savePreset(it); naming = false }
}

/** Lo que está pasando con la foto, arriba de ella. */
@Composable
private fun Status(m: EditorModel, modifier: Modifier) {
    val status = m.studio.status
    when {
        m.comparing -> Hint(str(R.string.original), modifier)
        m.tool == Tool.Ai && status != null -> Hint(status, modifier, true)
        m.tracing -> Hint(str(R.string.looking_in_photo), modifier, true)
        m.detecting -> Hint(str(R.string.detecting), modifier, true)
        m.picking -> Hint(if (m.tool == Tool.Blur) str(R.string.tap_focus) else str(R.string.tap_color), modifier)
    }
}

/** Fondo de lo que flota sobre la foto. El filo lo separa también del negro que la rodea. */
private fun Modifier.onPhoto() = background(Ink.raised.copy(alpha = 0.86f), CircleShape).border(1.dp, Ink.line, CircleShape)

/** Botones pequeños sobre la foto, al alcance del pulgar: comparar y, en una máscara, verla o invertirla. */
@Composable
private fun PhotoButtons(m: EditorModel, modifier: Modifier) = Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    if (!m.cropping) Box(
        Modifier.size(46.dp).onPhoto().pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                m.compare(true)
                waitForUpOrCancellation()
                m.compare(false)
            }
        },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Compare, str(R.string.hold_original), Modifier.size(22.dp), tint = Ink.text) }
    val mask = m.mask
    if (mask != null && m.combining == null) {
        IconAction(if (m.overlay) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, str(R.string.mask_show), Modifier.onPhoto(), tint = if (m.overlay) Ink.accent else Ink.text) { m.overlay = !m.overlay }
        IconAction(Icons.Rounded.InvertColors, str(R.string.mask_invert), Modifier.onPhoto(), tint = if (mask.invert) Ink.accent else Ink.text) { m.changeMask(mask.id) { it.copy(invert = !it.invert) } }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier, spin: Boolean = false) = Row(
    modifier.padding(12.dp).background(Ink.back.copy(alpha = 0.78f), CircleShape).padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    if (spin) CircularProgressIndicator(Modifier.size(13.dp), color = Ink.accent, trackColor = Ink.line, strokeWidth = 2.dp)
    Text(text, style = MaterialTheme.typography.labelMedium, color = Ink.text)
}

@Composable
private fun PhotoCanvas(m: EditorModel) {
    var view by remember { mutableStateOf<PhotoView?>(null) }
    val frame = m.frame()
    AndroidView(
        factory = { c ->
            PhotoView(c, { m.onContext() }, { h -> view?.post { m.histogram = h } }, { e ->
                android.util.Log.e("Contraluz", "Dibujar la foto", e)
                (c.applicationContext as ContraluzApp).diary.note("Dibujar la foto: ${e.message ?: e.javaClass.simpleName}")
                view?.post { m.message = failure(str(R.string.draw_failed)) }
            }).also {
                view = it
                m.attach(it)
            }
        },
        modifier = Modifier.fillMaxSize().onSizeChanged { m.canvas = Size(it.width.toFloat(), it.height.toFloat()) }
            .semantics { contentDescription = str(R.string.photo_editing) },
        update = { it.show(frame) },
    )
    LifecycleResumeEffect(view) {
        view?.onResume()
        onPauseOrDispose { view?.onPause() }
    }
    DisposableEffect(Unit) { onDispose { view?.let(m::detach) } }
}

@Composable
private fun TopBar(m: EditorModel, onClose: () -> Unit, onExport: () -> Unit, onSavePreset: () -> Unit) = Row(
    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 6.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    IconAction(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.back), onClick = onClose)
    Box(Modifier.weight(1f))
    IconAction(Icons.AutoMirrored.Rounded.Undo, str(R.string.undo), enabled = m.canUndo) { m.undo() }
    IconAction(Icons.AutoMirrored.Rounded.Redo, str(R.string.redo), enabled = m.canRedo) { m.redo() }
    IconAction(Icons.Rounded.History, str(R.string.history), enabled = m.ready, tint = if (m.history) Ink.accent else Ink.text) { m.openHistory(!m.history) }
    Box {
        var open by remember { mutableStateOf(false) }
        IconAction(Icons.Rounded.MoreVert, str(R.string.more_options)) { open = true }
        DropdownMenu(open, { open = false }, containerColor = Ink.raised) {
            @Composable
            fun item(t: String, enabled: Boolean = true, f: () -> Unit) = MenuItem(t, enabled) { open = false; f() }
            item(str(R.string.look_copy), !m.edit.look().isIdentity) { m.copyLook() }
            item(str(R.string.look_paste), m.canPaste) { m.pasteLook() }
            item(str(R.string.preset_save), !m.edit.look().isIdentity, onSavePreset)
            item(str(R.string.reset_all), !m.edit.isIdentity) { m.reset() }
        }
    }
    PrimaryButton(str(R.string.export), Modifier.padding(start = 4.dp, end = 8.dp), enabled = m.ready, onClick = onExport)
}

@Composable
private fun ToolBar(m: EditorModel) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
) {
    ToolButton(Icons.Rounded.AutoFixHigh, str(R.string.automatic), enabled = m.ready) { m.auto() }
    for (t in Tool.entries) ToolButton(t.icon, t.label, selected = m.tool == t, enabled = m.ready, marked = t.touched(m.edit)) { m.selectTool(t) }
}

private fun Tool.touched(e: Edit): Boolean {
    val p = app.celaje.model.Params
    fun any(l: List<app.celaje.model.Param>) = l.any { it.key in e.values }
    return when (this) {
        Tool.Presets -> e.preset != null
        Tool.Crop -> e.crop != app.celaje.model.Crop()
        Tool.Light -> any(p.light + p.relight) || !e.curves.isIdentity
        Tool.Color -> any(p.color + p.mixHue + p.mixSat + p.mixLum + p.grading + p.mono)
        Tool.Effects -> any(p.effects + p.vignetteGroup + p.grainGroup)
        Tool.Blur -> any(p.blurGroup)
        Tool.Masks -> e.masks.isNotEmpty()
        Tool.Heal -> e.heals.isNotEmpty()
        Tool.Detail -> any(p.detail)
        Tool.Optics -> any(p.optics)
        Tool.Ai -> e.layers.isNotEmpty() || e.baseFile != null
    }
}

@Composable
private fun HistogramView(h: Histogram, modifier: Modifier) = Canvas(
    modifier.size(104.dp, 46.dp).clip(RoundedCornerShape(8.dp)).background(Ink.back.copy(alpha = 0.55f)).padding(5.dp)
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
) {
    for ((ch, c) in listOf(h.r to Color(0xFFD9483F), h.g to Color(0xFF3FAE58), h.b to Color(0xFF3F6FE0))) {
        val p = Path().apply {
            moveTo(0f, size.height)
            ch.forEachIndexed { i, v -> lineTo(size.width * i / (ch.size - 1), size.height * (1 - v)) }
            lineTo(size.width, size.height)
            close()
        }
        drawPath(p, c, alpha = 0.9f, blendMode = BlendMode.Plus)
    }
}
