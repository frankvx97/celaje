package app.celaje.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.MaskOp
import app.celaje.model.Param
import app.celaje.model.Params
import kotlin.math.max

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
fun MaskPanel(m: EditorModel, onSettings: () -> Unit) {
    val mask = m.mask
    val op = m.combining
    when {
        mask == null -> MaskList(m, onSettings)
        op != null -> CombinePanel(m, mask, op, onSettings)
        else -> MaskEditor(m, mask)
    }
}

/** Las máscaras de la foto y las formas de crear otra. */
@Composable
private fun MaskList(m: EditorModel, onSettings: () -> Unit) = Scroll {
    Composer(m, "Escribe qué seleccionar: «la blusa»", onSettings) { m.describeMask(it) }
    if (m.edit.masks.isNotEmpty()) {
        Section("Tus máscaras")
        m.edit.masks.forEach { k -> MaskRow(m, k) }
        Section("Agregar otra")
    }
    for (row in MaskKind.entries.filter { it != MaskKind.Prompt }.chunked(4)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            row.forEach { k ->
                ToolButton(k.icon, k.label.removePrefix("Degradado ").removePrefix("Rango de ").replaceFirstChar(Char::uppercase), Modifier.weight(1f)) { m.addMask(k) }
            }
        }
    }
}

/** Campo para seleccionar con palabras. */
@Composable
private fun Composer(m: EditorModel, hint: String, onSettings: () -> Unit, onSend: (String) -> Unit) {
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
        BasicTextField(
            text, { text = it }, Modifier.weight(1f).semantics { contentDescription = "Qué seleccionar" }, enabled = !m.tracing,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink.text), cursorBrush = SolidColor(Ink.accent), maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send() }),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = Ink.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        val ready = text.isNotBlank() || m.tracing
        Box(
            Modifier.padding(start = 8.dp).size(38.dp).clip(CircleShape)
                .then(if (ready) Modifier.background(Ink.dusk) else Modifier.background(Ink.line))
                .clickable(enabled = ready) { if (m.tracing) m.stopTracing() else send() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (m.tracing) Icons.Rounded.Close else Icons.Rounded.ArrowUpward, if (m.tracing) "Cancelar" else "Seleccionar",
                Modifier.size(20.dp), tint = if (ready) Ink.back else Ink.faint,
            )
        }
    }
    val caption = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
    if (m.hasKey) Text("Envía una copia reducida de la foto a OpenRouter.", caption, style = MaterialTheme.typography.bodySmall, color = Ink.faint)
    else Text("Necesita tu clave de OpenRouter. Toca aquí para agregarla.", Modifier.clickable(onClick = onSettings).then(caption), style = MaterialTheme.typography.bodySmall, color = Ink.accent)
}

/** Elegir con qué se combina la máscara abierta. */
@Composable
private fun CombinePanel(m: EditorModel, mask: Mask, op: MaskOp, onSettings: () -> Unit) = Scroll {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        OpIcon(op, Modifier.size(34.dp, 22.dp))
        Text(
            when (op) {
                MaskOp.Subtract -> "¿Qué le quitas a «${mask.name}»?"
                MaskOp.Add -> "¿Qué le sumas a «${mask.name}»?"
                MaskOp.Intersect -> "¿Con qué debe coincidir «${mask.name}»?"
            },
            Modifier.padding(start = 12.dp).weight(1f), style = MaterialTheme.typography.titleSmall, color = Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        IconAction(Icons.Rounded.Close, "Cancelar", tint = Ink.soft) { m.stopTracing(); m.combining = null }
    }
    val others = m.edit.masks.filter { it.id != mask.id }
    if (others.isNotEmpty()) {
        Section("Tus máscaras")
        ChipRow { others.forEach { k -> Chip(k.name, false, icon = k.kind.icon) { m.combine(op, k) } } }
        Section("O algo nuevo")
    }
    ChipRow { listOf(MaskKind.Subject, MaskKind.Background, MaskKind.Sky).filter { it != mask.kind }.forEach { k -> Chip(k.label, false, icon = k.icon) { m.combine(op, k) } } }
    Composer(
        m,
        when (op) {
            MaskOp.Subtract -> "Escribe qué quitarle: «el árbol»"
            MaskOp.Add -> "Escribe qué sumarle: «el árbol»"
            MaskOp.Intersect -> "Escribe la zona: «el árbol»"
        },
        onSettings,
    ) { m.describeMask(it, op) }
}

@Composable
private fun MaskEditor(m: EditorModel, mask: Mask) = Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            ChipRow {
                Chip("Listo", false) { m.selectMask(null) }
                if (m.brushing) {
                    Chip("Pintar", !m.erasing, icon = Icons.Rounded.Brush) { m.erasing = false }
                    Chip("Borrar", m.erasing) { m.erasing = true }
                    Chip("Ajustes", false) { m.brushing = false }
                } else {
                    Chip("Pincel", false, icon = Icons.Rounded.Brush) { m.brushing = true }
                    if (mask.kind == MaskKind.Color) Chip("Elegir color", m.picking, icon = Icons.Rounded.Colorize) { m.picking = !m.picking }
                    Chip("Invertir", mask.invert, icon = Icons.Rounded.InvertColors) { m.begin(); m.updateMask { it.copy(invert = !it.invert) }; m.commit() }
                }
            }
        }
        IconAction(if (m.overlay) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, "Mostrar la máscara", tint = if (m.overlay) Ink.accent else Ink.soft) { m.overlay = !m.overlay }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
        if (m.brushing) {
            BrushControls(m)
            return@Column
        }
        Combine(m, mask)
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
        Section("Ajustes de esta zona")
        for (p in Params.local) ParamSlider(
            p, mask.values[p.key] ?: 0f, { m.begin() },
            { v -> m.updateMask { it.copy(values = if (v == 0f) it.values - p.key else it.values + (p.key to v)) } }, { m.commit() },
            neutral = 0f,
        )
    }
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
                    .semantics(mergeDescendants = true) { contentDescription = "Dejar de ${p.op.label.lowercase()} ${p.shape.name}" }
                    .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("${p.op.word} ${p.shape.name}", style = MaterialTheme.typography.labelLarge, color = Ink.text, maxLines = 1)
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

private val FEATHER = Param("mask.feather", "Difuminado", 1f, 100f, default = 50f)
private val LUM_MIN = Param("mask.lum.min", "Desde", 0f, 100f, default = 60f)
private val LUM_MAX = Param("mask.lum.max", "Hasta", 0f, 100f, default = 100f)
private val LUM_SOFT = Param("mask.lum.soft", "Suavidad", 0f, 100f, default = 30f)
private val TOLERANCE = Param("mask.tolerance", "Tolerancia", 0f, 100f, default = 40f)

@Composable
private fun MaskRow(m: EditorModel, k: Mask) = Row(
    Modifier.fillMaxWidth().clickable { m.selectMask(k.id) }.padding(start = 20.dp, end = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(k.kind.icon, null, Modifier.size(20.dp), tint = if (k.visible) Ink.accent else Ink.faint)
    Column(Modifier.padding(start = 12.dp).weight(1f)) {
        Text(k.name, style = MaterialTheme.typography.bodyMedium, color = if (k.visible) Ink.text else Ink.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (k.parts.isNotEmpty()) Text(
            k.parts.joinToString(", ") { "${it.op.word} ${it.shape.name}" }, style = MaterialTheme.typography.labelSmall, color = Ink.faint,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
    IconAction(if (k.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, "Activar o desactivar", tint = Ink.soft) {
        m.apply(m.edit.copy(masks = m.edit.masks.map { if (it.id == k.id) it.copy(visible = !it.visible) else it }))
    }
    IconAction(Icons.Rounded.Delete, "Eliminar máscara", tint = Ink.soft) { m.deleteMask(k.id) }
}
