package app.celaje.ui

import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.celaje.model.Param
import app.celaje.model.Track
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

/**
 * Control de ajuste. Arrastrar en cualquier punto mueve el valor desde donde está (no salta),
 * y un doble toque lo restablece.
 */
@Composable
fun ParamSlider(
    p: Param, value: Float, onStart: () -> Unit, onChange: (Float) -> Unit, onEnd: () -> Unit,
    modifier: Modifier = Modifier, label: String = p.label, trackBrush: Brush? = null, text: String? = null,
    neutral: Float = p.default,
) {
    val haptic = LocalHapticFeedback.current
    val current by rememberUpdatedState(value)
    val start by rememberUpdatedState(onStart)
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onEnd)
    val changed = abs(value - neutral) > 1e-4f
    val step = 10f.pow(-p.decimals)

    Column(
        modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = label
                stateDescription = text ?: p.format(value)
                progressBarRangeInfo = ProgressBarRangeInfo(value, p.min..p.max)
                setProgress { start(); change(it.coerceIn(p.min, p.max)); end(); true }
            }
            .pointerInput(p.key) {
                detectTapGestures(onDoubleTap = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    start(); change(neutral); end()
                })
            }
            .pointerInput(p.key) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
                    start()
                    var raw = current
                    var last = raw
                    val width = size.width - 40.dp.toPx()
                    horizontalDrag(drag.id) {
                        val dx = it.position.x - it.previousPosition.x
                        it.consume()
                        raw = (raw + dx / width * (p.max - p.min)).coerceIn(p.min, p.max)
                        var v = (round(raw / step) * step).coerceIn(p.min, p.max)
                        // Pequeño imán en el valor neutro.
                        if (abs(raw - neutral) < (p.max - p.min) * 0.008f) v = neutral
                        if (v != last) {
                            if (v == neutral) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            last = v
                            change(v)
                        }
                    }
                    end()
                }
            }
            .padding(horizontal = 20.dp, vertical = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = if (changed) Ink.text else Ink.soft)
            Spacer(Modifier.weight(1f))
            Text(text ?: p.format(value), style = MaterialTheme.typography.labelMedium, color = if (changed) Ink.accent else Ink.faint)
        }
        val brush = trackBrush ?: when (p.track) {
            Track.Temperature -> Brush.horizontalGradient(listOf(Color(0xFF3D6FD9), Color(0xFF6E6E76), Color(0xFFE8A93C)))
            Track.Tint -> Brush.horizontalGradient(listOf(Color(0xFF4CAF5A), Color(0xFF6E6E76), Color(0xFFCB55B8)))
            Track.Saturation -> Brush.horizontalGradient(listOf(Color(0xFF6E6E76), Color(0xFF8E7F86), Color(0xFFE86A5C)))
            else -> null
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(22.dp)
                .drawBehind {
                    val y = size.height / 2
                    val th = 3.dp.toPx()
                    fun x(v: Float) = ((v - p.min) / (p.max - p.min)).coerceIn(0f, 1f) * size.width
                    val top = Offset(0f, y - th / 2)
                    val r = CornerRadius(th / 2)
                    if (brush != null) drawRoundRect(brush, top, Size(size.width, th), r)
                    else {
                        drawRoundRect(Ink.line, top, Size(size.width, th), r)
                        val a = x(if (p.min < 0) 0f else p.min)
                        val b = x(value)
                        drawRoundRect(Ink.accent, Offset(minOf(a, b), y - th / 2), Size(abs(b - a), th), r)
                    }
                    if (p.min < 0) drawCircle(Ink.faint, 2.5.dp.toPx(), Offset(x(0f), y))
                    drawCircle(Ink.panel, 9.dp.toPx(), Offset(x(value), y))
                    drawCircle(Ink.text, 7.dp.toPx(), Offset(x(value), y))
                },
        )
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = Ink.text, modifier = Modifier.weight(1f))
    trailing()
}

/** Cabecera de los paneles que ocupan el lugar de la barra de herramientas. */
@Composable
fun SheetHeader(title: String, close: String?, onClose: () -> Unit, subtitle: String? = null, trailing: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().padding(start = if (close == null) 20.dp else 6.dp, end = 8.dp, top = 4.dp, bottom = 2.dp).heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (close != null) IconAction(Icons.Rounded.Close, close, tint = Ink.soft, onClick = onClose)
    Column(Modifier.weight(1f).padding(horizontal = if (close == null) 0.dp else 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Ink.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Ink.soft)
    }
    trailing()
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    modifier
        .clip(CircleShape)
        .background(if (selected) Ink.text else Ink.raised)
        .clickable(onClick = onClick)
        .semantics { this.selected = selected }
        .padding(horizontal = 14.dp, vertical = 9.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    val c = if (selected) Ink.back else Ink.text
    if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = c)
    Text(text, style = MaterialTheme.typography.labelMedium, color = c, maxLines = 1)
}

@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Row(
    modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
) { content() }

/** Botón con icono y texto debajo, para las barras de herramientas. */
@Composable
fun ToolButton(
    icon: ImageVector, label: String, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true,
    marked: Boolean = false, onClick: () -> Unit,
) = Column(
    modifier
        .width(72.dp)
        .clip(RoundedCornerShape(14.dp))
        .clickable(enabled = enabled, onClick = onClick)
        .semantics { this.selected = selected }
        .padding(vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val c = when {
        !enabled -> Ink.line
        selected -> Ink.accent
        else -> Ink.soft
    }
    Box {
        Icon(icon, null, Modifier.size(23.dp), tint = c)
        if (marked) Box(Modifier.align(Alignment.TopEnd).size(6.dp).background(Ink.accent, CircleShape))
    }
    Spacer(Modifier.height(4.dp))
    Text(label, style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
}

@Composable
fun IconAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Ink.text, onClick: () -> Unit) =
    Box(
        modifier.size(46.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(22.dp), tint = if (enabled) tint else Ink.line) }

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    modifier
        .clip(CircleShape)
        .then(if (enabled) Modifier.background(Ink.dusk) else Modifier.background(Ink.raised))
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 22.dp, vertical = 13.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
) {
    val c = if (enabled) Color(0xFF24100B) else Ink.faint
    if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = c)
    Text(text, style = MaterialTheme.typography.labelLarge, color = c, maxLines = 1)
}

@Composable
fun QuietButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    modifier
        .clip(CircleShape)
        .border(1.dp, Ink.line, CircleShape)
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 18.dp, vertical = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    verticalAlignment = Alignment.CenterVertically,
) {
    val c = if (enabled) Ink.text else Ink.faint
    if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = c)
    Text(text, style = MaterialTheme.typography.labelLarge, color = c, maxLines = 1)
}

/** Campo para escribir un pedido, sin marco propio. */
@Composable
fun PromptField(
    text: String, hint: String, label: String, modifier: Modifier = Modifier, maxLines: Int = 5, enabled: Boolean = true,
    onSend: (() -> Unit)? = null, onChange: (String) -> Unit,
) = BasicTextField(
    text, onChange, modifier.semantics { contentDescription = label }, enabled,
    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink.text), cursorBrush = SolidColor(Ink.accent), maxLines = maxLines,
    keyboardOptions = keyboard(if (onSend == null) ImeAction.Default else ImeAction.Send),
    keyboardActions = KeyboardActions(onSend = { onSend?.invoke() }),
    decorationBox = { inner ->
        Box {
            if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = Ink.soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
            inner()
        }
    },
)

/** Opción de un [Menu]. Las que tienen [note] explican en una segunda línea qué hacen. */
class MenuOption(
    val text: String, val enabled: Boolean = true, val note: String? = null, val icon: ImageVector? = null, val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/** Letras que admite un nombre puesto por la persona. */
const val NAME_LIMIT = 30

/** Teclado para un campo; con [secret], el de contraseñas. */
fun keyboard(action: ImeAction = ImeAction.Default, secret: Boolean = false) =
    KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Unspecified, imeAction = action)
