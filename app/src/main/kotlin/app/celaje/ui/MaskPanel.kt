package app.celaje.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.celaje.R
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.MaskOp
import app.celaje.model.Param
import app.celaje.model.Params
import app.celaje.str
import kotlin.math.max
import kotlin.math.round

val MaskKind.icon: ImageVector
    get() = when (this) {
        MaskKind.Subject -> Icons.Rounded.Person
        MaskKind.Background -> Icons.Rounded.Landscape
        MaskKind.Sky -> Icons.Rounded.Cloud
        MaskKind.Brush -> Icons.Rounded.Brush
        MaskKind.Linear -> Icons.Rounded.Gradient
        MaskKind.Radial -> Icons.Rounded.RadioButtonUnchecked
        MaskKind.Luminance -> Icons.Rounded.Contrast
        MaskKind.Color -> Icons.Rounded.Colorize
        MaskKind.Prompt -> Icons.Rounded.AutoAwesome
    }

@Composable
fun MaskPanel(m: EditorModel, writing: Boolean, onSettings: () -> Unit) {
    val mask = m.mask
    val op = m.combining
    when {
        mask == null && (m.addingMask || m.edit.masks.isEmpty()) -> NewMask(m, writing, onSettings)
        mask == null -> MaskHome(m)
        op != null -> CombinePanel(m, mask, op, writing, onSettings)
        else -> MaskDetail(m, mask)
    }
}

/** Con máscaras ya creadas, la foto ocupa casi todo: se eligen en la tira flotante. */
@Composable
private fun MaskHome(m: EditorModel) = SheetHeader(
    str(R.string.masks), str(R.string.masks_close), { m.leaveTool() }, subtitle = str(R.string.masks_hint),
)

@Composable
private fun NewMask(m: EditorModel, writing: Boolean, onSettings: () -> Unit) = Column {
    SheetHeader(str(R.string.mask_new), str(R.string.cancel), { m.stopTracing(); if (m.edit.masks.isEmpty()) m.leaveTool() else m.addingMask = false })
    Composer(m, str(R.string.mask_prompt_hint), writing, onSettings) { m.describeMask(it) }
    if (!writing) for (row in MaskKind.entries.filter { it != MaskKind.Prompt }.chunked(4)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            row.forEach { k ->
                ToolButton(k.icon, k.label.withoutMaskGroup(), Modifier.weight(1f)) { m.addMask(k) }
            }
        }
    }
}

/** Campo para seleccionar con palabras. */
@Composable
private fun Composer(m: EditorModel, hint: String, writing: Boolean, onSettings: () -> Unit, onSend: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    fun send() {
        if (text.isBlank() || m.tracing) return
        focus.clearFocus()
        onSend(text)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(Ink.raised, RoundedCornerShape(24.dp)).padding(start = 16.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PromptField(text, hint, str(R.string.mask_prompt), Modifier.weight(1f), 4, !m.tracing, ::send) { text = it }
        val ready = text.isNotBlank() || m.tracing
        Box(
            Modifier.padding(start = 8.dp).size(44.dp).clip(CircleShape)
                .then(if (ready) Modifier.background(Ink.dusk) else Modifier.background(Ink.line))
                .clickable(enabled = ready) { if (m.tracing) m.stopTracing() else send() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (m.tracing) Icons.Rounded.Close else Icons.Rounded.ArrowUpward, if (m.tracing) str(R.string.cancel) else str(R.string.mask_select),
                Modifier.size(20.dp), tint = if (ready) Ink.back else Ink.faint,
            )
        }
    }
    val caption = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
    if (writing && m.hasKey) Spacer(Modifier.height(8.dp))
    else if (m.hasKey) Text(str(R.string.mask_prompt_note), caption, style = MaterialTheme.typography.bodySmall, color = Ink.soft)
    else Text(str(R.string.mask_prompt_key), Modifier.clickable(onClick = onSettings).then(caption), style = MaterialTheme.typography.bodySmall, color = Ink.accent)
}

/** Elegir con qué se combina la máscara abierta. */
@Composable
private fun CombinePanel(m: EditorModel, mask: Mask, op: MaskOp, writing: Boolean, onSettings: () -> Unit) = Column {
    SheetHeader(
        when (op) {
            MaskOp.Subtract -> str(R.string.combine_subtract, mask.name)
            MaskOp.Add -> str(R.string.combine_add, mask.name)
            MaskOp.Intersect -> str(R.string.combine_intersect, mask.name)
        },
        str(R.string.cancel), { m.stopTracing(); m.combining = null },
    )
    val others = m.edit.masks.filter { it.id != mask.id }
    if (!writing) {
        if (others.isNotEmpty()) ChipRow { others.forEach { k -> Chip(k.name, false, icon = k.kind.icon) { m.combine(op, k) } } }
        ChipRow { listOf(MaskKind.Subject, MaskKind.Background, MaskKind.Sky).filter { it != mask.kind }.forEach { k -> Chip(k.label, false, icon = k.icon) { m.combine(op, k) } } }
    }
    Composer(
        m,
        when (op) {
            MaskOp.Subtract -> str(R.string.combine_subtract_hint)
            MaskOp.Add -> str(R.string.combine_add_hint)
            MaskOp.Intersect -> str(R.string.combine_intersect_hint)
        },
        writing, onSettings,
    ) { m.describeMask(it, op) }
}

/** Una máscara abierta: sus ajustes repartidos en los mismos módulos que la foto completa. */
@Composable
private fun MaskDetail(m: EditorModel, mask: Mask) = Column {
    var menu by remember { mutableStateOf(false) }
    SheetHeader(mask.name, null, {}) {
        Box {
            IconAction(Icons.Rounded.MoreHoriz, str(R.string.mask_options), tint = Ink.soft) { menu = true }
            MaskMenu(m, mask, menu) { menu = false }
        }
        IconAction(Icons.Rounded.Check, str(R.string.done), tint = Ink.accent) { m.selectMask(null) }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(m.maskModule) { scroll.scrollTo(0) }
    Column(Modifier.fillMaxWidth().height(164.dp).verticalScroll(scroll).padding(bottom = 8.dp)) {
        when (m.maskModule) {
            MaskModule.Shape -> ShapeModule(m, mask)
            MaskModule.Color -> ColorModule(m, mask)
            else -> m.maskModule.params.forEach { LocalSlider(m, mask, it) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
        MaskModule.entries.forEach { t ->
            ToolButton(t.icon, t.label, Modifier.weight(1f), selected = m.maskModule == t, marked = t.touched(mask)) { m.openModule(t) }
        }
    }
}

private val MaskModule.icon: ImageVector
    get() = when (this) {
        MaskModule.Shape -> Icons.Rounded.Tonality
        MaskModule.Light -> Tool.Light.icon
        MaskModule.Color -> Tool.Color.icon
        MaskModule.Effects -> Tool.Effects.icon
        MaskModule.Detail -> Tool.Detail.icon
        MaskModule.Optics -> Tool.Optics.icon
    }

private fun MaskModule.touched(k: Mask) = if (this == MaskModule.Shape) k.parts.isNotEmpty() || k.grow != 0f || k.smooth != 0f else params.any { it.key in k.values }

private fun Mask.with(p: Param, v: Float) = copy(values = if (v == 0f) values - p.key else values + (p.key to v))

@Composable
private fun LocalSlider(m: EditorModel, mask: Mask, p: Param, modifier: Modifier = Modifier) = ParamSlider(
    p, mask.values[p.key] ?: 0f, { m.begin() }, { v -> m.updateMask { it.with(p, v) } }, { m.commit() }, modifier, neutral = 0f,
    trackBrush = if (p == Params.localHue) HUES else null,
)

private val HUES = Brush.horizontalGradient((-6..6).map { Color.hsv((it * 30f + 360f) % 360f, 0.55f, 0.85f) })

@Composable
private fun ColorModule(m: EditorModel, mask: Mask) {
    Params.localColor.forEach { LocalSlider(m, mask, it) }
    Section(str(R.string.mask_tint))
    Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        ColorWheel(
            mask.values[Params.localTintHue.key] ?: 0f, (mask.values[Params.localTint.key] ?: 0f) / 100f, Modifier.size(120.dp), { m.begin() },
            { h, s -> m.updateMask { it.with(Params.localTintHue, h).with(Params.localTint, s * 100f) } }, { m.commit() },
        )
        LocalSlider(m, mask, Params.localTint, Modifier.weight(1f))
    }
}

/** Qué abarca la máscara: pincel, combinaciones y los límites propios de su tipo. */
@Composable
private fun ShapeModule(m: EditorModel, mask: Mask) {
    ChipRow {
        Chip(str(R.string.brush), m.brushing, icon = Icons.Rounded.Brush) { m.brushing = !m.brushing; m.picking = false }
        if (m.brushing) {
            Chip(str(R.string.brush_paint), !m.erasing) { m.erasing = false }
            Chip(str(R.string.brush_erase), m.erasing) { m.erasing = true }
            PressureChip(m)
        }
        if (mask.kind == MaskKind.Color) Chip(str(R.string.color_pick), m.picking, icon = Icons.Rounded.Colorize) { m.picking = !m.picking; m.brushing = false }
    }
    if (m.brushing) return BrushControls(m)
    Combine(m, mask)
    if (mask.refinable) Refine(m, mask)
    fun shape(p: Param, get: (Mask) -> Float, set: (Mask, Float) -> Mask): @Composable () -> Unit = {
        ParamSlider(p, get(mask), { m.begin() }, { v -> m.updateMask { set(it, v) } }, { m.commit() })
    }
    fun List<Float>.with(i: Int, v: Float) = toMutableList().apply { this[i] = v }
    when (mask.kind) {
        MaskKind.Radial -> shape(FEATHER, { it.b[1] * 100f }, { k, v -> k.copy(b = k.b.with(1, v / 100f)) })()
        MaskKind.Luminance -> {
            shape(LUM_MIN, { it.a[0] * 100f }, { k, v -> k.copy(a = k.a.with(0, minOf(v / 100f, k.a[1] - 0.02f))) })()
            shape(LUM_MAX, { it.a[1] * 100f }, { k, v -> k.copy(a = k.a.with(1, max(v / 100f, k.a[0] + 0.02f))) })()
            shape(LUM_SOFT, { it.a[2] * 200f }, { k, v -> k.copy(a = k.a.with(2, v / 200f)) })()
        }
        MaskKind.Color -> if (mask.a[3] > 0f) shape(TOLERANCE, { it.a[3] * 250f }, { k, v -> k.copy(a = k.a.with(3, max(v, 2f) / 250f)) })()
        else -> Unit
    }
}

/** Ajusta el borde de lo que se detectó. Mientras se mueve, la máscara se ve en rojo. */
@Composable
private fun Refine(m: EditorModel, mask: Mask) {
    val side = m.fullSide.toFloat()
    // En píxeles de la foto, hasta el 1,5 % de su lado largo.
    val reach = remember(side) { Param("mask.grow", R.string.mask_grow, -round(side * 0.015f), round(side * 0.015f)) }
    val start = { m.begin(); m.refining = true }
    val end = { m.commit(); m.refining = false }
    // Con la máscara invertida, expandir lo que se ve es contraer lo detectado.
    val way = if (mask.flipped) -side else side
    val px = mask.grow * way
    ParamSlider(reach, px, start, { v -> m.refineMask { it.copy(grow = if (v == 0f) 0f else v / way) } }, end, text = "${reach.format(px)} px")
    ParamSlider(SMOOTH, mask.smooth * 100f, start, { v -> m.refineMask { it.copy(smooth = v / 100f) } }, end)
}

/** Botones para combinar la máscara con otra y lista de lo que ya se combinó. */
@Composable
private fun Combine(m: EditorModel, mask: Mask) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MaskOp.entries.forEach { op ->
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Ink.raised).clickable { m.combining = op }.padding(vertical = 11.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
            ) {
                OpIcon(op, Modifier.size(26.dp, 17.dp))
                Text(op.label, style = MaterialTheme.typography.labelLarge, color = Ink.text, maxLines = 1)
            }
        }
    }
    if (mask.parts.isNotEmpty()) ChipRow {
        mask.parts.forEachIndexed { i, p ->
            Row(
                Modifier.clip(CircleShape).border(1.dp, Ink.line, CircleShape).clickable { m.removePart(i) }
                    .semantics(mergeDescendants = true) { contentDescription = str(R.string.part_remove, str(R.string.part, p.op.word, p.shape.name)) }
                    .padding(start = 5.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MaskThumb(m, p.shape, Modifier.size(28.dp))
                Text(str(R.string.part, p.op.word, p.shape.name), style = MaterialTheme.typography.labelLarge, color = Ink.text, maxLines = 1)
                Icon(Icons.Rounded.Close, null, Modifier.size(16.dp), tint = Ink.soft)
            }
        }
    }
}

/** Dos círculos con el resultado de la operación relleno. */
@Composable
private fun OpIcon(op: MaskOp, modifier: Modifier) = Canvas(modifier) {
    val r = size.height / 2 - 1.dp.toPx()
    val y = size.height / 2
    fun circle(x: Float) = Path().apply { addOval(Rect(Offset(x, y), r)) }
    val a = circle(r + 1.dp.toPx())
    val b = circle(size.width - r - 1.dp.toPx())
    val fill = Path().apply {
        op(a, b, when (op) { MaskOp.Subtract -> PathOperation.Difference; MaskOp.Add -> PathOperation.Union; MaskOp.Intersect -> PathOperation.Intersect })
    }
    drawPath(fill, Ink.accent)
    for (p in listOf(a, b)) drawPath(p, Ink.soft, style = Stroke(1.2.dp.toPx()))
}

private val SMOOTH = Param("mask.smooth", R.string.mask_smooth, 0f, 100f)
private val FEATHER = Param("mask.feather", R.string.feather, 1f, 100f, default = 50f)
private val LUM_MIN = Param("mask.lum.min", R.string.range_from, 0f, 100f, default = 60f)
private val LUM_MAX = Param("mask.lum.max", R.string.range_to, 0f, 100f, default = 100f)
private val LUM_SOFT = Param("mask.lum.soft", R.string.range_soft, 0f, 100f, default = 30f)
private val TOLERANCE = Param("mask.tolerance", R.string.tolerance, 0f, 100f, default = 40f)
