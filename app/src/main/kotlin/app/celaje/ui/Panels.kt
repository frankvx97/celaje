package app.celaje.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.Param
import app.celaje.model.Params
import app.celaje.model.Preset
import app.celaje.model.Presets
import kotlin.math.max

@Composable
fun ToolPanel(m: EditorModel, ratio: Float?, onRatio: (Float?) -> Unit, onSettings: () -> Unit) = when (m.tool) {
    Tool.Presets -> PresetPanel(m)
    Tool.Crop -> CropPanel(m, ratio, onRatio)
    Tool.Light -> LightPanel(m)
    Tool.Color -> ColorPanel(m)
    Tool.Effects -> Scroll {
        Sliders(m, Params.effects)
        Section("Viñeta")
        Sliders(m, if (m.edit[Params.vignette] != 0f) Params.vignetteGroup else listOf(Params.vignette))
        Section("Grano")
        Sliders(m, if (m.edit[Params.grain] != 0f) Params.grainGroup else listOf(Params.grain))
    }
    Tool.Blur -> BlurPanel(m)
    Tool.Masks -> MaskPanel(m)
    Tool.Heal -> HealPanel(m)
    Tool.Detail -> Scroll { Sliders(m, Params.detail) }
    Tool.Optics -> Scroll { Sliders(m, Params.optics) }
    Tool.Ai -> AiPanel(m, onSettings)
}

@Composable
private fun Scroll(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) { content() }

@Composable
private fun Sliders(m: EditorModel, list: List<Param>) = list.forEach { Slide(m, it) }

@Composable
private fun Slide(m: EditorModel, p: Param, label: String = p.label, brush: Brush? = null, text: String? = null) = ParamSlider(
    p, m.edit[p], { m.begin() }, { m.change(m.edit.set(p, it)) }, { m.commit() }, label = label, trackBrush = brush, text = text,
)

/** Control que no es parte de los ajustes de la foto (tamaño del pincel, por ejemplo). */
@Composable
private fun Knob(label: String, value: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
    val p = remember(label) { Param("knob.$label", label, min, max, default = value) }
    ParamSlider(p, value, {}, onChange, {}, neutral = p.default)
}

// --- Presets ---

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PresetPanel(m: EditorModel) {
    LaunchedEffect(m.ready, m.edit.crop, m.edit.baseFile, m.userPresets) { m.presetPreviews() }
    val groups = (m.userPresets + Presets.builtIn).map { it.group }.distinct()
    var group by rememberSaveable { mutableStateOf(Presets.builtIn.first().group) }
    if (group !in groups) group = groups.first()
    var deleting by remember { mutableStateOf<Preset?>(null) }
    Column(Modifier.fillMaxSize()) {
        ChipRow { groups.forEach { g -> Chip(g, g == group) { group = g } } }
        val list = (m.userPresets + Presets.builtIn).filter { it.group == group }
        val state = rememberLazyListState()
        LaunchedEffect(group) { state.scrollToItem(0) }
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PresetCard("Original", m.presetThumbs[EditorModel.ORIGINAL], m.edit.preset == null, { m.usePreset(null) }, {}) }
            items(list, key = { it.id }) { p ->
                PresetCard(p.name, m.presetThumbs[p.id], m.edit.preset == p.id, { m.usePreset(p) }) {
                    if (p.group == EditorModel.MINE) deleting = p
                }
            }
        }
        m.findPreset(m.edit.preset)?.let { p ->
            val knob = remember { Param("amount", "Intensidad", 0f, 150f, default = 100f) }
            ParamSlider(knob, m.edit.presetAmount * 100f, { m.begin() }, { m.change(p.applyTo(m.edit, it / 100f)) }, { m.commit() }, Modifier.padding(top = 4.dp))
        }
    }
    deleting?.let { p -> ConfirmDialog("¿Eliminar «${p.name}»?", "Las fotos que ya lo usan conservan sus ajustes.", "Eliminar", { deleting = null }) { m.deletePreset(p); deleting = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PresetCard(name: String, thumb: android.graphics.Bitmap?, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit) = Column(
    Modifier.width(78.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(onClick = onClick, onLongClick = onLong),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(
        Modifier.size(78.dp).clip(RoundedCornerShape(12.dp)).background(Ink.raised)
            .then(if (selected) Modifier.border(2.dp, Ink.accent, RoundedCornerShape(12.dp)) else Modifier),
    ) { thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
    Text(
        name, style = MaterialTheme.typography.labelSmall, color = if (selected) Ink.accent else Ink.soft, maxLines = 1,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, bottom = 3.dp),
    )
}

// --- Encuadre ---

private val RATIOS = listOf<Pair<String, Float?>>(
    "Libre" to null, "Original" to 0f, "1:1" to 1f, "4:5" to 4f / 5, "5:4" to 5f / 4, "3:4" to 3f / 4, "4:3" to 4f / 3,
    "2:3" to 2f / 3, "3:2" to 3f / 2, "9:16" to 9f / 16, "16:9" to 16f / 9,
)

@Composable
private fun CropPanel(m: EditorModel, ratio: Float?, onRatio: (Float?) -> Unit) = Scroll {
    var chosen by rememberSaveable { mutableIntStateOf(0) }
    ChipRow {
        RATIOS.forEachIndexed { i, (name, r) ->
            Chip(name, chosen == i) {
                chosen = i
                val real = if (r == 0f) {
                    val (w, h) = app.celaje.render.Geometry.frame(m.srcSize.first, m.srcSize.second, m.edit.crop)
                    w / h
                } else r
                onRatio(real)
                if (real != null) m.ratio(real)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        QuietButton("Girar", Modifier.weight(1f), icon = Icons.AutoMirrored.Rounded.RotateRight) { chosen = 0; onRatio(null); m.rotate() }
        QuietButton("Voltear", Modifier.weight(1f), icon = Icons.Rounded.Flip) { m.flip() }
    }
    Spacer(Modifier.height(8.dp))
    val c = m.edit.crop
    val straighten = remember { Param("angle", "Enderezar", -45f, 45f, decimals = 1) }
    val vertical = remember { Param("pv", "Perspectiva vertical") }
    val horizontal = remember { Param("ph", "Perspectiva horizontal") }
    ParamSlider(straighten, c.angle, { m.begin() }, { v -> m.warp { it.copy(angle = v) } }, { m.commit() }, text = "%.1f°".format(c.angle))
    ParamSlider(vertical, c.perspV, { m.begin() }, { v -> m.warp { it.copy(perspV = v) } }, { m.commit() })
    ParamSlider(horizontal, c.perspH, { m.begin() }, { v -> m.warp { it.copy(perspH = v) } }, { m.commit() })
}

// --- Luz ---

@Composable
private fun LightPanel(m: EditorModel) {
    var curves by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ChipRow {
            Chip("Ajustes", !curves) { curves = false }
            Chip("Curvas", curves) { curves = true }
        }
        if (curves) CurvePanel(m) else Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) { Sliders(m, Params.light) }
    }
}

// --- Color ---

@Composable
private fun ColorPanel(m: EditorModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var band by rememberSaveable { mutableIntStateOf(0) }
    var zone by rememberSaveable { mutableIntStateOf(0) }
    val mono = m.edit[Params.mono] > 0.5f
    Column(Modifier.fillMaxSize()) {
        ChipRow {
            Chip("Básico", tab == 0) { tab = 0 }
            Chip("Mezclador", tab == 1) { tab = 1 }
            Chip("Gradación", tab == 2) { tab = 2 }
            Chip("B/N", mono, icon = Icons.Rounded.Contrast) { m.apply(m.edit.set(Params.mono, if (mono) 0f else 1f)) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            when (tab) {
                0 -> Sliders(m, if (mono) listOf(Params.temp, Params.tint) else Params.color)
                1 -> {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Params.bands.forEachIndexed { i, b ->
                            val used = listOf(Params.mixHue[i], Params.mixSat[i], Params.mixLum[i]).any { it.key in m.edit.values }
                            Dot(Color(b.color), b.label, i == band, used) { band = i }
                        }
                    }
                    val c = Color(Params.bands[band].color)
                    val before = Color(Params.bands[(band + 7) % 8].color)
                    val after = Color(Params.bands[(band + 1) % 8].color)
                    if (!mono) {
                        Slide(m, Params.mixHue[band], brush = Brush.horizontalGradient(listOf(before, c, after)))
                        Slide(m, Params.mixSat[band], brush = Brush.horizontalGradient(listOf(Color(0xFF77767E), c)))
                    }
                    Slide(m, Params.mixLum[band], brush = Brush.horizontalGradient(listOf(Color(0xFF1C1C20), c, Color.White)))
                }
                else -> {
                    ChipRow { Params.zones.forEachIndexed { i, z -> Chip(z.label, i == zone) { zone = i } } }
                    val z = Params.zones[zone]
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        ColorWheel(
                            m.edit[z.hue], m.edit[z.sat] / 100f, Modifier.size(132.dp), { m.begin() },
                            { h, s -> m.change(m.edit.set(z.hue, h).set(z.sat, s * 100f)) }, { m.commit() },
                        )
                        Column(Modifier.weight(1f)) {
                            Slide(m, z.sat)
                            Slide(m, z.lum)
                        }
                    }
                    Slide(m, Params.gradeBlend)
                    Slide(m, Params.gradeBalance)
                }
            }
        }
    }
}

@Composable
private fun Dot(color: Color, label: String, selected: Boolean, used: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClick)
        .then(if (selected) Modifier.border(2.dp, Ink.text, CircleShape) else Modifier)
        .semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
) {
    Box(Modifier.size(26.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
        if (used) Box(Modifier.size(6.dp).background(Color.White, CircleShape))
    }
}

// --- Fondo ---

@Composable
private fun BlurPanel(m: EditorModel) = Scroll {
    val e = m.edit
    val protect = e[Params.protectSubject] > 0.5f
    ChipRow {
        Chip("Elegir enfoque", m.picking, icon = Icons.Rounded.CenterFocusStrong) { m.picking = !m.picking }
        Chip("Proteger sujeto", protect, icon = Icons.Rounded.Person) { m.apply(e.set(Params.protectSubject, if (protect) 0f else 1f)) }
    }
    Slide(m, Params.lensBlur, "Desenfoque del fondo")
    if (e[Params.lensBlur] > 0f) {
        val f = e[Params.focus].let { if (it < 0f) m.autoFocus() else it }
        ParamSlider(
            Params.focus, f, { m.begin() }, { m.change(m.edit.set(Params.focus, it)) }, { m.commit() }, neutral = m.autoFocus(),
            text = if (e[Params.focus] < 0f) "Auto" else null,
        )
        Slide(m, Params.focusRange)
    }
    Section("Iluminar por profundidad")
    Sliders(m, Params.relight)
}

// --- Máscaras ---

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
    }

@Composable
private fun MaskPanel(m: EditorModel) {
    val mask = m.mask
    if (mask == null) Scroll {
        if (m.edit.masks.isNotEmpty()) {
            Section("Tus máscaras")
            m.edit.masks.forEach { k -> MaskRow(m, k) }
            Section("Agregar otra")
        } else Section("Edita solo una parte de la foto")
        for (row in MaskKind.entries.chunked(4)) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            row.forEach { k -> ToolButton(k.icon, k.label.removePrefix("Degradado ").removePrefix("Rango de ").replaceFirstChar(Char::uppercase), Modifier.weight(1f)) { m.addMask(k) } }
        }
    } else Column(Modifier.fillMaxSize()) {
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
                Knob("Tamaño", m.brushSize * 400f, 2f, 100f) { m.brushSize = it / 400f }
                Knob("Dureza", m.brushHard * 100f, 0f, 100f) { m.brushHard = it / 100f }
                return@Column
            }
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
    Text(k.name, Modifier.padding(start = 12.dp).weight(1f), style = MaterialTheme.typography.bodyMedium, color = if (k.visible) Ink.text else Ink.faint)
    IconAction(if (k.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, "Activar o desactivar", tint = Ink.soft) {
        m.apply(m.edit.copy(masks = m.edit.masks.map { if (it.id == k.id) it.copy(visible = !it.visible) else it }))
    }
    IconAction(Icons.Rounded.Delete, "Eliminar máscara", tint = Ink.soft) { m.deleteMask(k.id) }
}

// --- Correcciones ---

@Composable
private fun HealPanel(m: EditorModel) = Scroll {
    val sel = m.healIndex?.let { m.edit.heals.getOrNull(it) }
    val clone = sel?.clone ?: m.healClone
    fun mode(c: Boolean) {
        m.healClone = c
        if (sel != null) { m.begin(); m.updateHeal { it.copy(clone = c) }; m.commit() }
    }
    ChipRow {
        Chip("Corregir", !clone) { mode(false) }
        Chip("Clonar", clone) { mode(true) }
        if (sel != null) Chip("Eliminar", false, icon = Icons.Rounded.Delete) { m.deleteHeal() }
    }
    val size = remember { Param("heal.size", "Tamaño", 2f, 100f, default = 10f) }
    ParamSlider(
        size, (sel?.radius ?: m.healSize) * 400f, { if (sel != null) m.begin() },
        { v -> if (sel != null) m.updateHeal { it.copy(radius = v / 400f) } else m.healSize = v / 400f }, { m.commit() },
    )
    Text(
        if (sel == null) "Toca una mancha, un cable o cualquier detalle que quieras quitar. Acércate con dos dedos para mayor precisión."
        else "Arrastra el círculo punteado para elegir de dónde se copia.",
        style = MaterialTheme.typography.bodySmall, color = Ink.soft, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

// --- IA ---

private val WISHES = listOf("Cálida y suave", "Cinematográfica", "Colores vivos y naturales", "Oscura y dramática", "Aire de película antigua", "Limpia, para redes")
private val EDITS = listOf(
    "Quitar personas del fondo" to "Remove the people in the background and fill in naturally",
    "Cielo al atardecer" to "Replace the sky with a beautiful natural sunset sky and match the light on the scene",
    "Fondo de estudio" to "Replace the background with a clean soft gray studio backdrop, keeping the subject untouched",
    "Mejorar iluminación" to "Improve the lighting so the main subject is softly and evenly lit",
    "Quitar reflejos" to "Remove glare and unwanted reflections",
)

@Composable
private fun AiPanel(m: EditorModel, onSettings: () -> Unit) = Scroll {
    if (!m.hasKey) {
        Section("Edita describiendo lo que quieres")
        Text(
            "Conecta tu cuenta de OpenRouter para pedir estilos y cambios con tus palabras. Pagas solo lo que uses, directo a OpenRouter.",
            style = MaterialTheme.typography.bodyMedium, color = Ink.soft, modifier = Modifier.padding(horizontal = 20.dp),
        )
        PrimaryButton("Agregar mi clave", Modifier.padding(20.dp), onClick = onSettings)
        return@Scroll
    }
    var generate by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    ChipRow {
        Chip("Ajustar estilo", !generate) { generate = false; m.brushing = false; m.aiStrokes = emptyList() }
        Chip("Cambiar la foto", generate) { generate = true }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicTextField(
            text, { text = it }, Modifier.weight(1f).background(Ink.raised, RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 13.dp),
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink.text), cursorBrush = SolidColor(Ink.accent), maxLines = 3,
            decorationBox = { inner ->
                if (text.isEmpty()) Text(
                    if (generate) "Quita el poste de la derecha…" else "Cálida, con sombras suaves…",
                    style = MaterialTheme.typography.bodyMedium, color = Ink.faint, maxLines = 1,
                )
                inner()
            },
        )
        PrimaryButton("Crear", enabled = !generate || text.isNotBlank() || m.aiStrokes.isNotEmpty(), icon = Icons.Rounded.AutoAwesome) {
            m.brushing = false
            if (generate) m.aiEdit(text) else m.aiSuggest(text)
        }
    }
    if (generate) ChipRow {
        Chip("Marcar zona", m.brushing, icon = Icons.Rounded.Brush) { m.brushing = !m.brushing }
        if (m.aiStrokes.isNotEmpty()) Chip("Limpiar", false, icon = Icons.Rounded.Block) { m.aiStrokes = emptyList() }
        EDITS.forEach { (name, prompt) -> Chip(name, false) { text = name; m.brushing = false; m.aiEdit(prompt) } }
    } else ChipRow { WISHES.forEach { w -> Chip(w, false) { text = w; m.aiSuggest(w) } } }
    if (m.brushing) Knob("Tamaño del pincel", m.brushSize * 400f, 2f, 100f) { m.brushSize = it / 400f }
    Text(
        if (generate) "Se envía una copia reducida de la foto al modelo que elegiste. El resultado se guarda como una versión que puedes deshacer."
        else "Solo mueve los controles de Luz, Color y Efectos: la foto conserva toda su calidad.",
        style = MaterialTheme.typography.bodySmall, color = Ink.faint, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}
