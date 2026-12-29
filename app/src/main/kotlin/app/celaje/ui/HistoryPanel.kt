package app.celaje.ui

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.celaje.model.Step

/**
 * Los cambios de la foto en orden y los puntos que se guardaron con nombre. Tocar uno muestra la foto
 * como estaba entonces; nada se pierde hasta que se hace un cambio nuevo.
 */
@Composable
fun HistoryPanel(m: EditorModel) = Column {
    var saved by rememberSaveable { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val t = m.timeline
    SheetHeader("Historial", "Cerrar historial", { m.openHistory(false) }) {
        QuietButton("Guardar punto", icon = Icons.Rounded.BookmarkAdd) { naming = true }
    }
    ChipRow {
        Chip("Cambios", !saved) { saved = false }
        Chip(if (t.points.isEmpty()) "Puntos guardados" else "Puntos guardados · ${t.points.size}", saved) { saved = true }
    }
    if (saved) Points(m, t.points) else Steps(m)
    if (naming) NameDialog("Guardar punto de restauración", "Nombre", "Guardar", { naming = false }, "Versión ${t.points.size + 1}") {
        m.savePoint(it)
        saved = true
        naming = false
    }
}

@Composable
private fun Steps(m: EditorModel) {
    val t = m.timeline
    val list = rememberLazyListState(t.now)
    LaunchedEffect(t.now) { list.animateScrollToItem((t.now - 1).coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxWidth().height(STRIP), list, STRIP_PADDING, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(t.steps, key = { _, s -> s.id }) { i, s ->
            StepCard(m, s, i == t.now, Modifier.alpha(if (i > t.now) 0.5f else 1f), "Paso ${i + 1}: ${s.label}") { m.goTo(i) }
        }
    }
}

@Composable
private fun Points(m: EditorModel, points: List<Step>) {
    if (points.isEmpty()) return Box(Modifier.fillMaxWidth().height(STRIP).padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
        Text(
            "Guarda un punto cuando te guste cómo va la foto. Podrás volver a él siempre, aunque sigas editando.",
            style = MaterialTheme.typography.bodyMedium, color = Ink.soft, textAlign = TextAlign.Center,
        )
    }
    var menu by remember { mutableStateOf<Step?>(null) }
    var naming by remember { mutableStateOf<Step?>(null) }
    var deleting by remember { mutableStateOf<Step?>(null) }
    LazyRow(Modifier.fillMaxWidth().height(STRIP), contentPadding = STRIP_PADDING, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(points, key = { it.id }) { p ->
            Box {
                StepCard(m, p, p.edit == m.edit, Modifier, "Punto ${p.label}", { menu = p }) { m.restore(p) }
                DropdownMenu(menu == p, { menu = null }, containerColor = Ink.raised) {
                    DropdownMenuItem({ Text("Cambiar nombre", style = MaterialTheme.typography.bodyMedium) }, { menu = null; naming = p })
                    DropdownMenuItem({ Text("Eliminar punto", style = MaterialTheme.typography.bodyMedium) }, { menu = null; deleting = p })
                }
            }
        }
    }
    naming?.let { p -> NameDialog("Cambiar nombre", "Nombre", "Guardar", { naming = null }, p.label) { m.renamePoint(p, it); naming = null } }
    deleting?.let { p ->
        ConfirmDialog("¿Eliminar «${p.label}»?", "La foto se queda como está; solo se borra este punto.", "Eliminar", { deleting = null }) { m.deletePoint(p); deleting = null }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StepCard(m: EditorModel, s: Step, current: Boolean, modifier: Modifier, description: String, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    LaunchedEffect(s.id) { m.loadStepThumb(s) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.width(88.dp).clip(shape)
            .combinedClickable(onLongClickLabel = if (onLong == null) null else "Opciones", onLongClick = onLong, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description; selected = current },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(88.dp).clip(shape).background(Ink.raised).then(if (current) Modifier.border(2.dp, Ink.accent, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            val b = m.stepThumbs[s.id]
            if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Rounded.Image, null, tint = Ink.faint)
        }
        Text(
            s.label, Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium, color = if (current) Ink.accent else Ink.text,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Text(time(s.at), style = MaterialTheme.typography.labelSmall, color = Ink.faint, maxLines = 1)
    }
}

/** La hora si fue hoy; si no, el día. */
@Composable
private fun time(at: Long): String {
    val c = LocalContext.current
    return remember(at) { DateUtils.formatDateTime(c, at, if (DateUtils.isToday(at)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL) }
}

private val STRIP = 156.dp
private val STRIP_PADDING = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
