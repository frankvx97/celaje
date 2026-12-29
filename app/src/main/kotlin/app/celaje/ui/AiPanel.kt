package app.celaje.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.celaje.ContraluzApp
import app.celaje.R
import app.celaje.ai.Extra
import app.celaje.ai.ModelCatalog
import app.celaje.ai.ModelInfo
import app.celaje.ai.Recommended
import app.celaje.model.Layer
import app.celaje.model.Param
import app.celaje.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val WISHES get() = listOf(str(R.string.wish_warm), str(R.string.wish_cinematic), str(R.string.wish_vivid), str(R.string.wish_dark), str(R.string.wish_old_film), str(R.string.wish_clean))
private val IDEAS get() = listOf(str(R.string.idea_people), str(R.string.idea_sunset), str(R.string.idea_reflections), str(R.string.idea_studio))

private val ZoneBase.icon: ImageVector
    get() = when (this) {
        ZoneBase.Subject -> Icons.Rounded.Person
        ZoneBase.Background -> Icons.Rounded.Landscape
        ZoneBase.Sky -> Icons.Rounded.Cloud
        ZoneBase.All -> Icons.Rounded.Photo
    }

private enum class Tab { Change, Style, Layers }

/** Todo lo de IA, en su propio panel: al escribir solo quedan la foto y el pedido. */
@Composable
fun AiPanel(m: EditorModel, writing: Boolean, onSettings: () -> Unit) {
    val s = m.studio
    var tab by rememberSaveable { mutableStateOf(Tab.Change) }
    LaunchedEffect(Unit) { s.enter() }
    val layers = m.edit.layers.size
    if (tab == Tab.Layers && layers == 0) tab = Tab.Change
    when {
        !m.hasKey -> Column {
            SheetHeader(str(R.string.ai_title), str(R.string.ai_close), { m.leaveTool() })
            Text(
                str(R.string.ai_connect),
                style = MaterialTheme.typography.bodyMedium, color = Ink.soft, modifier = Modifier.padding(horizontal = 20.dp),
            )
            val app = LocalContext.current.applicationContext as ContraluzApp
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuietButton(str(R.string.guide_key_short), Modifier.weight(1f)) { app.guide = GuidePage.Key }
                PrimaryButton(str(R.string.ai_add_key), Modifier.weight(1f), onClick = onSettings)
            }
        }
        s.retouching != null -> RetouchPanel(m)
        s.candidates.isNotEmpty() || s.working -> ResultsPanel(m)
        s.pen != null && s.marking -> PaintPanel(m)
        else -> Column {
            if (!writing) Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.Rounded.Close, str(R.string.ai_close), tint = Ink.soft) { m.leaveTool() }
                ChipRow {
                    Chip(str(R.string.ai_tab_change), tab == Tab.Change) { tab = Tab.Change }
                    Chip(str(R.string.ai_tab_style), tab == Tab.Style) { tab = Tab.Style }
                    if (layers > 0) Chip(str(R.string.ai_tab_layers, layers), tab == Tab.Layers) { tab = Tab.Layers }
                }
            } else Spacer(Modifier.height(12.dp))
            when (tab) {
                Tab.Change -> ChangePanel(m, writing)
                Tab.Style -> StylePanel(m, writing)
                Tab.Layers -> Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
                    m.edit.layers.asReversed().forEach { LayerRow(m, it) }
                }
            }
        }
    }
}

/** Caja del pedido: las imágenes adjuntas, el texto y, abajo, sus acciones. Al escribir, las imágenes se encogen para cederle alto a la foto. */
@Composable
private fun Composer(m: EditorModel, hint: String, writing: Boolean, actions: @Composable RowScope.() -> Unit) {
    val s = m.studio
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).background(Ink.raised, RoundedCornerShape(22.dp)).padding(6.dp)) {
        if (writing && s.attachments.isNotEmpty()) Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            s.attachments.forEach { AttachmentImage(it, Modifier.size(32.dp)) }
        } else if (s.attachments.isNotEmpty() || s.attaching) LazyRow(contentPadding = PaddingValues(start = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(s.attachments, key = { it.id }) { AttachmentTile(it, { s.drawing = it }) { s.detach(it) } }
            if (s.attaching) item {
                Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(22.dp), color = Ink.accent, strokeWidth = 2.5.dp) }
            }
        }
        PromptField(s.wish, hint, str(R.string.ai_your_request), Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp), maxLines = if (writing) 4 else 5) { s.wish = it }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AttachButton(s)
            actions()
        }
    }
}

@Composable
private fun AttachmentImage(a: Attachment, modifier: Modifier) = Image(
    remember(a.image) { a.image.asImageBitmap() }, a.label, modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, Ink.line, RoundedCornerShape(10.dp)),
    contentScale = ContentScale.Crop,
)

/** Tocar la imagen permite dibujar encima; la X, en la esquina de afuera, la quita. */
@Composable
private fun AttachmentTile(a: Attachment, onDraw: () -> Unit, onRemove: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(92.dp)) {
        Box(
            Modifier.align(Alignment.BottomStart).size(76.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onDraw)
                .clearAndSetSemantics { contentDescription = str(R.string.attachment_draw, a.label); onClick { onDraw(); true } },
        ) { AttachmentImage(a, Modifier.fillMaxSize()) }
        Box(Modifier.align(Alignment.TopEnd).size(44.dp).clickable(onClick = onRemove), contentAlignment = Alignment.Center) {
            Box(Modifier.size(24.dp).background(Ink.back, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, str(R.string.attachment_remove, a.label.lowercase()), Modifier.size(15.dp), tint = Ink.text)
            }
        }
    }
    Text(a.label, Modifier.padding(top = 3.dp, end = 16.dp), style = MaterialTheme.typography.labelSmall, color = Ink.soft)
}

@Composable
private fun AttachButton(s: AiStudio) = Box {
    val focus = LocalFocusManager.current
    var open by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(AiStudio.MAX_IMAGES)) { if (it.isNotEmpty()) s.addPhotos(it) }
    IconAction(Icons.Rounded.Add, str(R.string.attach), enabled = s.roomForImages > 0 && !s.attaching) { focus.clearFocus(); open = true }
    DropdownMenu(open, { open = false }, containerColor = Ink.raised) {
        @Composable
        fun item(icon: ImageVector, title: String, note: String, f: () -> Unit) = DropdownMenuItem(
            {
                Column {
                    Text(title, style = MaterialTheme.typography.bodyMedium, color = Ink.text)
                    Text(note, style = MaterialTheme.typography.bodySmall, color = Ink.soft)
                }
            },
            { open = false; f() }, leadingIcon = { Icon(icon, null, tint = Ink.accent) }, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        )
        item(Icons.Rounded.PhotoLibrary, str(R.string.attach_reference), str(R.string.attach_reference_note)) {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        item(Icons.Rounded.Draw, str(R.string.attach_draw), str(R.string.attach_draw_note)) { s.startSketch() }
        if (s.attachments.none { it.role == Extra.Role.Original }) item(Icons.Rounded.Photo, str(R.string.attach_original), str(R.string.attach_original_note)) { s.addOriginal() }
    }
}

@Composable
private fun ChangePanel(m: EditorModel, writing: Boolean) {
    val s = m.studio
    val focus = LocalFocusManager.current
    var choosing by remember { mutableStateOf(false) }
    Composer(m, if (s.automatic) str(R.string.ai_hint_auto) else str(R.string.ai_hint_zone), writing) {
        Row(
            Modifier.weight(1f).clip(CircleShape).clickable { focus.clearFocus(); choosing = true }
                .semantics { contentDescription = str(R.string.models_choose) }.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                s.models.first().name.let { if (s.models.size > 1) str(R.string.models_and_more, it, s.models.size - 1) else it }, Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.labelLarge, color = Ink.soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(20.dp), tint = Ink.soft)
        }
        PrimaryButton(str(R.string.ai_create), enabled = s.canCreate, icon = Icons.Rounded.AutoAwesome) { focus.clearFocus(); s.create() }
    }
    if (choosing) ModelPicker(s.models, { choosing = false }) { s.choose(it); choosing = false }
    if (writing) return Spacer(Modifier.height(12.dp))
    ChipRow {
        Chip(str(R.string.zone_automatic), s.automatic, icon = Icons.Rounded.AutoAwesome) { s.automaticZone() }
        Chip(str(R.string.brush_paint), false, icon = Icons.Rounded.Brush) { s.pickPen(Pen.Paint) }
        Chip(str(R.string.brush_lasso), false, icon = Icons.Rounded.Gesture) { s.pickPen(Pen.Lasso) }
        ZoneBase.entries.forEach { b -> Chip(b.label, s.base == b, icon = b.icon) { s.pickBase(b) } }
    }
    if (s.wish.isEmpty() && s.automatic && s.attachments.isEmpty()) ChipRow(Modifier.padding(bottom = 4.dp)) { IDEAS.forEach { t -> Chip(t, false) { s.wish = t } } }
    else Text(
        when {
            s.base == ZoneBase.All -> str(R.string.ai_note_all)
            s.attachments.isNotEmpty() -> str(R.string.ai_note_attached)
            else -> str(R.string.ai_note_zone)
        },
        style = MaterialTheme.typography.bodySmall, color = Ink.soft, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
    )
}

/** Marcar la zona a mano. El pedido se guarda mientras tanto para dejarle el lugar a la foto. */
@Composable
private fun PaintPanel(m: EditorModel) = Column {
    val s = m.studio
    SheetHeader(str(R.string.zone_mark), null, {}, subtitle = if (s.exact) str(R.string.zone_mark_exact) else str(R.string.zone_mark_rough)) {
        if (s.strokes.isNotEmpty()) IconAction(Icons.AutoMirrored.Rounded.Undo, str(R.string.stroke_undo), tint = Ink.soft) { s.undoStroke() }
        IconAction(Icons.Rounded.Check, str(R.string.done), tint = Ink.accent) { s.closePen() }
    }
    ChipRow {
        Chip(str(R.string.brush_paint), s.pen == Pen.Paint, icon = Icons.Rounded.Brush) { if (s.pen != Pen.Paint) s.pickPen(Pen.Paint) }
        Chip(str(R.string.brush_lasso), s.pen == Pen.Lasso, icon = Icons.Rounded.Gesture) { if (s.pen != Pen.Lasso) s.pickPen(Pen.Lasso) }
        Chip(str(R.string.brush_erase), s.erasing) { s.erasing = !s.erasing }
        Chip(str(R.string.zone_exact), s.exact) { s.exact = !s.exact }
        if (s.pen == Pen.Paint) PressureChip(m)
    }
    if (s.pen == Pen.Paint) BrushControls(m, opacity = false)
    Spacer(Modifier.height(8.dp))
}

private val OPACITY = Param("layer.opacity", R.string.layer_opacity, 0f, 100f, default = 100f)

@Composable
private fun LayerRow(m: EditorModel, l: Layer) {
    var open by rememberSaveable(l.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(20.dp), tint = if (l.visible) Ink.accent else Ink.faint)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(l.name, style = MaterialTheme.typography.bodyMedium, color = if (l.visible) Ink.text else Ink.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(l.model, style = MaterialTheme.typography.labelSmall, color = Ink.faint)
        }
        IconAction(Icons.Rounded.Tune, str(R.string.layer_adjust), tint = if (open) Ink.accent else Ink.soft) { open = !open }
        IconAction(if (l.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, str(R.string.layer_toggle), tint = Ink.soft) {
            m.begin(); m.updateLayer(l.id) { it.copy(visible = !it.visible) }; m.commit()
        }
        IconAction(Icons.Rounded.Delete, str(R.string.layer_delete), tint = Ink.soft) { m.deleteLayer(l.id) }
    }
    if (open) {
        ParamSlider(OPACITY, l.opacity * 100f, { m.begin() }, { v -> m.updateLayer(l.id) { it.copy(opacity = v / 100f) } }, { m.commit() })
        QuietButton(str(R.string.mask_refine), Modifier.padding(start = 16.dp, bottom = 8.dp), icon = Icons.Rounded.Brush) { m.studio.retouch(l.id) }
    }
}

@Composable
private fun RetouchPanel(m: EditorModel) = Column {
    val s = m.studio
    SheetHeader(str(R.string.mask_refine), null, {}, subtitle = str(R.string.mask_refine_note)) {
        IconAction(Icons.Rounded.Check, str(R.string.done), tint = Ink.accent) { s.retouch(null) }
    }
    ChipRow {
        Chip(str(R.string.retouch_show), !s.erasing) { s.erasing = false }
        Chip(str(R.string.retouch_hide), s.erasing) { s.erasing = true }
        Chip(str(R.string.mask_view), s.showMask, icon = Icons.Rounded.Visibility) { s.showMask = !s.showMask }
        PressureChip(m)
    }
    BrushControls(m)
    val layer = m.edit.layers.find { it.id == s.retouching }
    LaunchedEffect(layer, s.showMask) { s.refreshMask() }
    ChipRow {
        Text(str(R.string.mask_start_from), style = MaterialTheme.typography.labelMedium, color = Ink.soft)
        MaskStart.entries.forEach { f -> Chip(f.label, layer != null && s.startOf(layer) == f) { layer?.let { s.startMask(it.id, f) } } }
    }
}

// --- Resultados ---

private fun cost(v: Double) = if (v < 0.001) str(R.string.cost_tiny) else "US$" + (if (v < 0.1) "%.3f" else "%.2f").format(java.util.Locale.US, v)

@Composable
private fun ResultsPanel(m: EditorModel) {
    val s = m.studio
    var grid by remember { mutableStateOf(false) }
    Column(Modifier.padding(bottom = 8.dp)) {
        val total = s.candidates.mapNotNull { it.cost }.sum()
        Section(
            when {
                s.candidates.isEmpty() -> str(R.string.results_preparing)
                s.candidates.size > 1 -> str(R.string.results_choose)
                else -> str(R.string.results_one)
            },
        ) {
            if (s.candidates.count { it.preview != null } > 1) QuietButton(str(R.string.results_compare), icon = Icons.Rounded.GridView) { grid = true }
        }
        if (s.candidates.isEmpty()) Box(Modifier.fillMaxWidth().height(132.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(30.dp), color = Ink.accent, trackColor = Ink.line)
        } else LazyRow(Modifier.height(132.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(s.candidates) { c -> CandidateCard(c, c === s.selected) { if (c.error != null) m.message = failure("${c.model.name}: ${c.error}") else s.select(c) } }
        }
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (total > 0) str(R.string.results_cost, cost(total)) else str(R.string.results_wait),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Ink.soft,
            )
            if (s.selected != null) QuietButton(str(R.string.results_refine), icon = Icons.Rounded.Brush) { s.refine() }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QuietButton(if (s.working) str(R.string.cancel) else str(R.string.discard), Modifier.weight(1f)) { s.discard() }
            PrimaryButton(str(R.string.results_use), Modifier.weight(1f), enabled = s.selected != null, icon = Icons.Rounded.Check) { s.accept() }
        }
    }
    if (grid) CompareGrid(s) { grid = false }
}

@Composable
private fun CandidateCard(c: Candidate, selected: Boolean, onClick: () -> Unit) = Column(
    Modifier.width(96.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = !c.pending, onClick = onClick),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Tile(c, selected, Modifier.size(96.dp), ContentScale.Crop)
    Text(
        c.model.name, style = MaterialTheme.typography.labelSmall, color = if (selected) Ink.accent else Ink.soft, maxLines = 1,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp),
    )
}

@Composable
private fun Tile(c: Candidate, selected: Boolean, modifier: Modifier, scale: ContentScale) = Box(
    modifier.clip(RoundedCornerShape(12.dp)).background(Ink.raised)
        .then(if (selected) Modifier.border(2.dp, Ink.accent, RoundedCornerShape(12.dp)) else Modifier)
        .semantics { contentDescription = str(R.string.results_of, c.model.name) },
    contentAlignment = Alignment.Center,
) {
    val p = c.preview
    when {
        c.error != null -> Icon(Icons.Rounded.ErrorOutline, str(R.string.failed), tint = Ink.soft)
        p != null -> Image(p.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = scale)
        else -> CircularProgressIndicator(Modifier.size(24.dp), color = Ink.accent, trackColor = Ink.line, strokeWidth = 2.5.dp)
    }
}

/** Todos los resultados a la vez, en grande. Tocar uno lo elige. */
@Composable
private fun CompareGrid(s: AiStudio, onClose: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    Column(Modifier.fillMaxSize().background(Ink.back).statusBarsPadding().navigationBarsPadding().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(str(R.string.results_compare_title), Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium, color = Ink.text)
            IconAction(Icons.Rounded.Close, str(R.string.results_compare_close), onClick = onClose)
        }
        s.candidates.chunked(2).forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth()) {
                row.forEach { c ->
                    Column(
                        Modifier.weight(1f).padding(5.dp).clickable(enabled = c.layer != null) { s.select(c); onClose() },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Tile(c, c === s.selected, Modifier.weight(1f).fillMaxWidth(), ContentScale.Fit)
                        Text(c.model.name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = Ink.text, maxLines = 1)
                        Text(
                            c.error ?: c.cost?.let(::cost) ?: "", style = MaterialTheme.typography.labelSmall, color = Ink.faint, maxLines = 3,
                            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

// --- Modelos ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPicker(current: List<Recommended>, onClose: () -> Unit, onDone: (List<Recommended>) -> Unit) {
    val app = LocalContext.current.applicationContext as ContraluzApp
    var picked by remember { mutableStateOf(current) }
    var several by remember { mutableStateOf(current.size > 1) }
    var query by remember { mutableStateOf("") }
    var all by remember { mutableStateOf<List<ModelInfo>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val key = app.settings.apiKey ?: return@LaunchedEffect
        runCatching { withContext(Dispatchers.IO) { app.models.load(app.openRouter(key)) } }.onSuccess { all = it }.onFailure { error = it.message }
    }
    fun toggle(r: Recommended) {
        val on = picked.any { it.id == r.id }
        picked = when {
            !several -> listOf(r)
            on -> picked.filter { it.id != r.id }
            picked.size < ModelCatalog.MAX -> picked + r
            else -> picked
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.panel) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Text(str(R.string.models), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), label = { Text(str(R.string.models_search)) }, singleLine = true,
            )
            LazyColumn(Modifier.height(380.dp)) {
                val known = app.models.recommended.map { it.id }.toSet()
                val listed = if (query.isBlank()) app.models.recommended + picked.filter { it.id !in known }
                else all.filter { it.name.contains(query, true) || it.id.contains(query, true) }.map(app.models::wrap)
                if (query.isBlank()) item { Section(str(R.string.models_recommended)) }
                items(listed, key = { it.id }) { r -> ModelRow(r, picked.any { it.id == r.id }, several) { toggle(r) } }
                if (query.isNotBlank() && listed.isEmpty()) item {
                    Text(error ?: str(R.string.models_none), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium, color = Ink.soft)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    several,
                    { on ->
                        several = on
                        // Al comparar se parte de los mejores; se pueden quitar o cambiar.
                        picked = if (on) (picked + app.models.recommended.filter { it.featured }).distinctBy { it.id }.take(ModelCatalog.MAX) else picked.take(1)
                    },
                    Modifier.semantics { contentDescription = str(R.string.models_use_several) },
                )
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(str(R.string.models_compare_several), style = MaterialTheme.typography.titleSmall)
                    val top = picked.sumOf { it.price.lastOrNull() ?: 0.0 }
                    Text(
                        (if (several) str(R.string.models_count, picked.size, ModelCatalog.MAX) else str(R.string.models_single)).let { if (top > 0) str(R.string.models_up_to, it, cost(top)) else it },
                        style = MaterialTheme.typography.bodySmall, color = Ink.soft,
                    )
                }
                PrimaryButton(str(R.string.apply), enabled = picked.isNotEmpty()) { onDone(picked) }
            }
        }
    }
}

@Composable
private fun ModelRow(r: Recommended, on: Boolean, several: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(r.name, style = MaterialTheme.typography.titleSmall, color = Ink.text)
            Text(r.maker, style = MaterialTheme.typography.labelSmall, color = Ink.faint)
        }
        Text(r.note.ifEmpty { r.id }, style = MaterialTheme.typography.bodySmall, color = Ink.soft)
    }
    r.price.lastOrNull()?.let { Text("~" + cost(it), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelMedium, color = Ink.soft) }
    val shape = if (several) RoundedCornerShape(6.dp) else CircleShape
    Box(
        Modifier.size(22.dp).clip(shape).then(if (on) Modifier.background(Ink.accent) else Modifier.border(1.5.dp, Ink.line, shape)),
        contentAlignment = Alignment.Center,
    ) { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(15.dp), tint = Ink.back) }
}

// --- Estilo ---

@Composable
private fun StylePanel(m: EditorModel, writing: Boolean) {
    val s = m.studio
    val focus = LocalFocusManager.current
    Composer(m, str(R.string.style_hint), writing) {
        Spacer(Modifier.weight(1f))
        PrimaryButton(str(R.string.style_adjust), enabled = m.busy == null && !s.attaching, icon = Icons.Rounded.AutoAwesome) { focus.clearFocus(); m.aiSuggest(s.wish, s.extras()) }
    }
    if (writing) return Spacer(Modifier.height(12.dp))
    ChipRow { WISHES.forEach { w -> Chip(w, false) { s.wish = w } } }
    Text(
        if (s.attachments.isEmpty()) str(R.string.style_note)
        else str(R.string.style_note_attached),
        style = MaterialTheme.typography.bodySmall, color = Ink.soft, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
    )
}
