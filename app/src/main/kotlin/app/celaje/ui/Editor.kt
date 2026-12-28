package app.celaje.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.LensBlur
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import app.celaje.model.Edit
import app.celaje.render.Histogram
import app.celaje.render.PhotoView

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

@Composable
fun EditorScreen(m: EditorModel, onClose: () -> Unit, onSettings: () -> Unit) {
    var exporting by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var ratio by remember { mutableStateOf<Float?>(null) }

    BackHandler {
        when {
            m.busy != null -> Unit
            m.tool == Tool.Ai && m.studio.back() -> Unit
            m.tracing -> m.stopTracing()
            m.combining != null -> m.combining = null
            m.brushing || m.picking -> { m.brushing = false; m.picking = false }
            m.maskId != null -> m.selectMask(null)
            else -> onClose()
        }
    }

    Column(Modifier.fillMaxSize().background(Ink.back)) {
        Column(Modifier.weight(1f)) {
            TopBar(m, onClose, onExport = { exporting = true }, onSavePreset = { naming = true })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                PhotoCanvas(m)
                if (m.tool == Tool.Crop) CropOverlay(m, ratio, Modifier.fillMaxSize())
                else PhotoGestures(m, Modifier.fillMaxSize())
                if (m.tool in setOf(Tool.Light, Tool.Color, Tool.Effects, Tool.Presets)) m.histogram?.let {
                    HistogramView(it, Modifier.align(Alignment.TopEnd).padding(10.dp))
                }
                BrushPreview(
                    m.brushOnScreen(), 1f - m.brushHard, m.brushShown && !m.comparing, Modifier.fillMaxSize(),
                    if (if (m.tool == Tool.Ai) m.studio.erasing else m.erasing) Color.White else Ink.accent,
                )
                if (!m.ready) CircularProgressIndicator(Modifier.align(Alignment.Center).size(34.dp), color = Ink.accent, trackColor = Ink.line)
                if (m.comparing) Hint("Original", Modifier.align(Alignment.TopCenter))
                else if (m.tool == Tool.Ai && m.studio.status != null) Hint(m.studio.status!!, Modifier.align(Alignment.TopCenter), true)
                else if (m.tracing) Hint("Buscando en la foto…", Modifier.align(Alignment.TopCenter), true)
                else if (m.detecting) Hint("Detectando sujeto y profundidad…", Modifier.align(Alignment.TopCenter), true)
                else if (m.picking) Hint(
                    if (m.tool == Tool.Blur) "Toca lo que quieres enfocar" else "Toca un color de la foto", Modifier.align(Alignment.TopCenter),
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Ink.panel)
                .imePadding().navigationBarsPadding(),
        ) {
            Box(Modifier.fillMaxWidth().height(when (m.tool) { Tool.Presets -> 212.dp; Tool.Ai -> 268.dp; else -> 248.dp })) {
                if (m.ready) ToolPanel(m, ratio, { ratio = it }, onSettings)
            }
            ToolBar(m)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Working(m.busy, m.progress)
        Notice(m.message) { m.message = null }
    }
    if (exporting) ExportSheet(m) { exporting = false }
    if (naming) NameDialog("Guardar como preset", "Nombre", "Guardar", { naming = false }) { m.savePreset(it); naming = false }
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
                android.util.Log.e("Contraluz", e)
                view?.post { m.message = "Este teléfono no pudo dibujar la foto: ${e.take(120)}" }
            }).also {
                view = it
                m.attach(it)
            }
        },
        modifier = Modifier.fillMaxSize().onSizeChanged { m.canvas = Size(it.width.toFloat(), it.height.toFloat()) }
            .semantics { contentDescription = "Foto en edición" },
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
    IconAction(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", onClick = onClose)
    Box(Modifier.weight(1f))
    IconAction(Icons.AutoMirrored.Rounded.Undo, "Deshacer", enabled = m.canUndo) { m.undo() }
    IconAction(Icons.AutoMirrored.Rounded.Redo, "Rehacer", enabled = m.canRedo) { m.redo() }
    Box(
        Modifier.size(46.dp).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                m.compare(true)
                waitForUpOrCancellation()
                m.compare(false)
            }
        },
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Rounded.Compare, "Mantén presionado para ver la original", Modifier.size(22.dp), tint = Ink.text) }
    Box {
        var open by remember { mutableStateOf(false) }
        IconAction(Icons.Rounded.MoreVert, "Más opciones") { open = true }
        DropdownMenu(open, { open = false }, containerColor = Ink.raised) {
            @Composable
            fun item(t: String, enabled: Boolean = true, f: () -> Unit) = DropdownMenuItem(
                { Text(t, style = MaterialTheme.typography.bodyMedium) }, { open = false; f() }, enabled = enabled,
            )
            item("Copiar ajustes", !m.edit.look().isIdentity) { m.copyLook() }
            item("Pegar ajustes", m.canPaste) { m.pasteLook() }
            item("Guardar como preset", !m.edit.look().isIdentity, onSavePreset)
            item("Restablecer todo", !m.edit.isIdentity) { m.reset() }
        }
    }
    PrimaryButton("Exportar", Modifier.padding(start = 4.dp, end = 8.dp), enabled = m.ready, onClick = onExport)
}

@Composable
private fun ToolBar(m: EditorModel) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
) {
    ToolButton(Icons.Rounded.AutoFixHigh, "Auto", enabled = m.ready) { m.auto() }
    for (t in Tool.entries) ToolButton(t.icon, t.label, selected = m.tool == t, enabled = m.ready, marked = t.touched(m.edit)) { m.selectTool(t) }
}

private fun Tool.touched(e: Edit): Boolean {
    val p = app.celaje.model.Params
    fun any(l: List<app.celaje.model.Param>) = l.any { it.key in e.values }
    return when (this) {
        Tool.Presets -> e.preset != null
        Tool.Crop -> e.crop != app.celaje.model.Crop()
        Tool.Light -> any(p.light) || !e.curves.isIdentity
        Tool.Color -> any(p.color + p.mixHue + p.mixSat + p.mixLum + p.grading + p.mono)
        Tool.Effects -> any(p.effects + p.vignetteGroup + p.grainGroup)
        Tool.Blur -> any(p.blurGroup + p.relight)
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
