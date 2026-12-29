package app.celaje.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.celaje.R
import app.celaje.model.Mask
import app.celaje.str
import kotlinx.coroutines.delay

/**
 * Botón flotante de las máscaras. Desplegado muestra cada una en miniatura y el botón para crear otra.
 * Recogido no tapa la foto: queda la máscara abierta o, si no hay ninguna, un botón con cuántas son.
 */
@Composable
fun MaskRail(m: EditorModel, modifier: Modifier = Modifier) {
    val current = m.mask
    AnimatedContent(m.maskRail, modifier, contentAlignment = Alignment.CenterEnd, label = "máscaras") { open ->
        if (!open && current == null) Box(Modifier.size(60.dp), contentAlignment = Alignment.BottomStart) {
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(Ink.dusk).clickable { m.maskRail = true }
                    .semantics { contentDescription = str(R.string.masks_view_count, m.edit.masks.size) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Tonality, null, Modifier.size(26.dp), tint = Ink.back) }
            // El número queda fuera del recorte del botón.
            Text(
                "${m.edit.masks.size}", Modifier.align(Alignment.TopEnd).background(Ink.raised, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall, color = Ink.text,
            )
        } else Column(
            Modifier.width(64.dp).clip(RoundedCornerShape(20.dp)).background(Ink.panel.copy(alpha = 0.92f)).padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!open && current != null) MaskTile(m, current, true, str(R.string.masks_view_all, m.edit.masks.size)) { m.maskRail = true }
            else {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(Ink.dusk).clickable { m.selectMask(null); m.addingMask = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, str(R.string.mask_new), Modifier.size(26.dp), tint = Ink.back) }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    m.edit.masks.forEach { k ->
                        MaskTile(m, k, k.id == m.maskId, k.name) { if (k.id == m.maskId) m.maskRail = false else m.selectMask(k.id) }
                    }
                }
                IconAction(Icons.AutoMirrored.Rounded.KeyboardArrowRight, str(R.string.masks_collapse), tint = Ink.soft) { m.maskRail = false }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MaskTile(m: EditorModel, k: Mask, selected: Boolean, label: String, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier.width(52.dp).clip(RoundedCornerShape(12.dp)).combinedClickable(onLongClickLabel = str(R.string.options), onLongClick = { menu = true }, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MaskThumb(m, k, Modifier.size(52.dp), selected)
        Text(
            k.name.withoutMaskGroup(), style = MaterialTheme.typography.labelSmall, color = if (selected) Ink.accent else Ink.soft, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp),
        )
        MaskMenu(m, k, menu) { menu = false }
    }
}

/** Sin la palabra que comparten varios tipos, para que en poco espacio se lea la que los distingue. */
internal fun String.withoutMaskGroup() =
    GROUPED.matchEntire(this)?.let { m -> m.groupValues.drop(1).joinToString("").replaceFirstChar(Char::uppercase) } ?: this

/** Nombres de fábrica, con su número si hay varias. Se guardan en el idioma en que se creó la máscara: valen los dos. */
private val GROUPED = Regex("(?:Degradado |Rango de )(lineal|radial|luz|color)( \\d+)?|(Linear|Radial|Light|Color) (?:gradient|range)( \\d+)?")

/** Lo que abarca una máscara, en blanco y negro. */
@Composable
fun MaskThumb(m: EditorModel, k: Mask, modifier: Modifier = Modifier, selected: Boolean = false) {
    var thumb by remember(k.id) { mutableStateOf<Bitmap?>(null) }
    val shape = k.copy(name = "", visible = true, values = emptyMap())
    LaunchedEffect(shape, m.edit.crop, m.hasAi, m.edit.layers) {
        // Mientras se arrastra o se pinta llegan muchos cambios: se dibuja cuando se detiene.
        if (thumb != null) delay(250)
        m.maskThumb(k)?.let { thumb = it }
    }
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(Ink.back)
            .then(if (selected) Modifier.border(2.dp, Ink.accent, RoundedCornerShape(12.dp)) else Modifier.border(1.dp, Ink.line, RoundedCornerShape(12.dp))),
        contentAlignment = Alignment.Center,
    ) {
        val b = thumb
        if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize().alpha(if (k.visible) 1f else 0.35f), contentScale = ContentScale.Crop)
        else Icon(k.kind.icon, null, Modifier.size(20.dp), tint = Ink.soft)
        if (!k.visible) Icon(Icons.Rounded.VisibilityOff, str(R.string.hidden), Modifier.size(20.dp), tint = Ink.text)
    }
}

/** Lo que se puede hacer con una máscara completa. */
@Composable
fun MaskMenu(m: EditorModel, k: Mask, open: Boolean, onClose: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    DropdownMenu(open, onClose, containerColor = Ink.raised) {
        @Composable
        fun item(text: String, f: () -> Unit) = MenuItem(text) { onClose(); f() }
        item(str(R.string.rename)) { naming = true }
        item(str(R.string.duplicate)) { m.duplicateMask(k) }
        item(if (k.visible) str(R.string.hide) else str(R.string.show)) { m.changeMask(k.id) { it.copy(visible = !it.visible) } }
        item(str(R.string.mask_delete)) { m.deleteMask(k.id) }
    }
    if (naming) NameDialog(str(R.string.rename), str(R.string.mask_name), str(R.string.save), { naming = false }, k.name) { n ->
        m.changeMask(k.id) { it.copy(name = n.trim()) }
        naming = false
    }
}
