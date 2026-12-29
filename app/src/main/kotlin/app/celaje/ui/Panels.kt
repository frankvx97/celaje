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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.automirrored.rounded.RotateRight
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.celaje.R
import app.celaje.model.Param
import app.celaje.model.Params
import app.celaje.model.Preset
import app.celaje.model.Presets
import app.celaje.str

@Composable
fun ToolPanel(m: EditorModel, ratio: Float?, onRatio: (Float?) -> Unit) = when (m.tool) {
    Tool.Presets -> PresetPanel(m)
    Tool.Crop -> CropPanel(m, ratio, onRatio)
    Tool.Light -> LightPanel(m)
    Tool.Color -> ColorPanel(m)
    Tool.Effects -> Scroll {
        Sliders(m, Params.effects)
        Section(str(R.string.vignette))
        Sliders(m, if (m.edit[Params.vignette] != 0f) Params.vignetteGroup else listOf(Params.vignette))
        Section(str(R.string.grain))
        Sliders(m, if (m.edit[Params.grain] != 0f) Params.grainGroup else listOf(Params.grain))
    }
    Tool.Blur -> BlurPanel(m)
    Tool.Heal -> HealPanel(m)
    Tool.Detail -> Scroll { Sliders(m, Params.detail) }
    Tool.Optics -> Scroll { Sliders(m, Params.optics) }
    // Ocupan el panel completo: los dibuja el editor.
    Tool.Masks, Tool.Ai -> Unit
}

@Composable
internal fun Scroll(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) { content() }

@Composable
private fun Sliders(m: EditorModel, list: List<Param>) = list.forEach { Slide(m, it) }

@Composable
private fun Slide(m: EditorModel, p: Param, label: String = p.label, brush: Brush? = null, text: String? = null) = ParamSlider(
    p, m.edit[p], { m.begin() }, { m.change(m.edit.set(p, it)) }, { m.commit() }, label = label, trackBrush = brush, text = text,
)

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
        ChipRow { groups.forEach { g -> Chip(Presets.groupTitle(g), g == group) { group = g } } }
        val list = (m.userPresets + Presets.builtIn).filter { it.group == group }
        val state = rememberLazyListState()
        LaunchedEffect(group) { state.scrollToItem(0) }
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item { PresetCard(str(R.string.original), m.presetThumbs[EditorModel.ORIGINAL], m.edit.preset == null, { m.usePreset(null) }, {}) }
            items(list, key = { it.id }) { p ->
                PresetCard(p.title, m.presetThumbs[p.id], m.edit.preset == p.id, { m.usePreset(p) }) {
                    if (p.group == EditorModel.MINE) deleting = p
                }
            }
        }
        m.findPreset(m.edit.preset)?.let { p ->
            val knob = remember { Param("amount", R.string.preset_amount, 0f, 150f, default = 100f) }
            ParamSlider(knob, m.edit.presetAmount * 100f, { m.begin() }, { m.change(p.applyTo(m.edit, it / 100f)) }, { m.commit() }, Modifier.padding(top = 4.dp))
        }
    }
    deleting?.let { p -> ConfirmDialog(str(R.string.delete_question, p.name), str(R.string.preset_delete_note), str(R.string.delete), { deleting = null }) { m.deletePreset(p); deleting = null } }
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

private val RATIOS get() = listOf<Pair<String, Float?>>(
    str(R.string.ratio_free) to null, str(R.string.original) to 0f, "1:1" to 1f, "4:5" to 4f / 5, "5:4" to 5f / 4, "3:4" to 3f / 4, "4:3" to 4f / 3,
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
        QuietButton(str(R.string.rotate), Modifier.weight(1f), icon = Icons.AutoMirrored.Rounded.RotateRight) { chosen = 0; onRatio(null); m.rotate() }
        QuietButton(str(R.string.flip), Modifier.weight(1f), icon = Icons.Rounded.Flip) { m.flip() }
    }
    Spacer(Modifier.height(8.dp))
    val c = m.edit.crop
    val straighten = remember { Param("angle", R.string.straighten, -45f, 45f, decimals = 1) }
    val vertical = remember { Param("pv", R.string.perspective_v) }
    val horizontal = remember { Param("ph", R.string.perspective_h) }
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
            Chip(str(R.string.light_basic), !curves) { curves = false }
            Chip(str(R.string.curves), curves) { curves = true }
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
            Chip(str(R.string.color_basic), tab == 0) { tab = 0 }
            Chip(str(R.string.color_mixer), tab == 1) { tab = 1 }
            Chip(str(R.string.color_grading), tab == 2) { tab = 2 }
            Chip(str(R.string.bw_short), mono, icon = Icons.Rounded.Contrast) { m.apply(m.edit.set(Params.mono, if (mono) 0f else 1f)) }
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
        Chip(str(R.string.focus_pick), m.picking, icon = Icons.Rounded.CenterFocusStrong) { m.picking = !m.picking }
        Chip(str(R.string.protect_subject), protect, icon = Icons.Rounded.Person) { m.apply(e.set(Params.protectSubject, if (protect) 0f else 1f)) }
    }
    Slide(m, Params.lensBlur, str(R.string.blur_background))
    if (e[Params.lensBlur] > 0f) {
        val f = e[Params.focus].let { if (it < 0f) m.autoFocus() else it }
        ParamSlider(
            Params.focus, f, { m.begin() }, { m.change(m.edit.set(Params.focus, it)) }, { m.commit() }, neutral = m.autoFocus(),
            text = if (e[Params.focus] < 0f) str(R.string.automatic) else null,
        )
        Slide(m, Params.focusRange)
    }
    Section(str(R.string.relight_depth))
    Sliders(m, Params.relight)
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
        Chip(str(R.string.heal), !clone) { mode(false) }
        Chip(str(R.string.clone), clone) { mode(true) }
        if (sel != null) Chip(str(R.string.delete), false, icon = Icons.Rounded.Delete) { m.deleteHeal() }
    }
    val size = remember { Param("heal.size", R.string.size, 2f, 100f, default = 10f) }
    ParamSlider(
        size, (sel?.radius ?: m.healSize) * 400f, { if (sel != null) m.begin() },
        { v -> if (sel != null) m.updateHeal { it.copy(radius = v / 400f) } else m.healSize = v / 400f }, { m.commit() },
    )
    Text(
        if (sel == null) str(R.string.heal_hint)
        else str(R.string.heal_source_hint),
        style = MaterialTheme.typography.bodySmall, color = Ink.soft, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
    )
}
