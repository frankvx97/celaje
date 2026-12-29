package app.celaje.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.celaje.R
import app.celaje.model.Lens
import app.celaje.model.Params
import app.celaje.str
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Desenfoque según la distancia: cantidad, forma del lente y qué queda nítido. */
@Composable
internal fun BlurPanel(m: EditorModel) {
    val distances = m.distances
    if (distances == null) return Measuring(m)
    Scroll {
        Slide(m, Params.lensBlur, str(R.string.blur_amount))
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val chosen = m.edit[Params.lens].toInt()
            for (l in Lens.entries) LensButton(l, l.ordinal == chosen, Modifier.weight(1f)) { m.apply(m.edit.set(Params.lens, l.ordinal.toFloat())) }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(str(R.string.focus_range), style = MaterialTheme.typography.bodyMedium, color = Ink.text, modifier = Modifier.weight(1f))
            Chip(if (m.hasSubject) str(R.string.subject) else str(R.string.automatic), m.edit[Params.focus] < 0f && !m.picking, icon = Icons.Rounded.Person) { m.autoFocus() }
            Chip(str(R.string.focus_spot), m.picking, icon = Icons.Rounded.CenterFocusStrong) { m.picking = !m.picking }
        }
        ZoneSelector(distances, m.focusZone, { m.begin() }, { m.change(m.withFocus(it)) }, { m.commit() })
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(str(R.string.near), style = MaterialTheme.typography.labelSmall, color = Ink.soft, modifier = Modifier.weight(1f))
            Text(str(R.string.far), style = MaterialTheme.typography.labelSmall, color = Ink.soft)
        }
    }
}

/** Lo primero es medir la distancia de cada cosa; sin eso no hay nada que ajustar. */
@Composable
private fun Measuring(m: EditorModel) = Column(
    Modifier.fillMaxSize().padding(horizontal = 32.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
) {
    if (m.detecting) CircularProgressIndicator(Modifier.size(30.dp), color = Ink.accent, trackColor = Ink.line, strokeCap = StrokeCap.Round)
    Text(
        if (m.detecting) str(R.string.measuring) else str(R.string.measuring_failed),
        style = MaterialTheme.typography.bodyMedium, color = Ink.soft, textAlign = TextAlign.Center,
    )
    if (!m.detecting) QuietButton(str(R.string.retry), icon = Icons.Rounded.Refresh) { m.detect() }
}

@Composable
private fun LensButton(l: Lens, selected: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier
        .clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.RadioButton, onClick = onClick)
        .semantics { this.selected = selected }
        .padding(vertical = 2.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val c = if (selected) Ink.accent else Ink.soft
    Canvas(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(12.dp)).background(Ink.raised)
            .then(if (selected) Modifier.border(1.5.dp, Ink.accent, RoundedCornerShape(12.dp)) else Modifier),
    ) {
        disc(l, Offset(size.width / 2 + 6.dp.toPx(), size.height / 2 - 2.dp.toPx()), 11.dp.toPx(), c)
        disc(l, Offset(size.width / 2 - 9.dp.toPx(), size.height / 2 + 6.dp.toPx()), 6.dp.toPx(), c)
    }
    Text(l.label, style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
}

/** Una luz desenfocada con la forma del lente. */
private fun DrawScope.disc(l: Lens, at: Offset, r: Float, c: Color) {
    val fill = c.copy(alpha = 0.5f)
    when (l) {
        Lens.Circle -> drawCircle(fill, r, at)
        Lens.Bubble -> {
            drawCircle(c.copy(alpha = 0.22f), r, at)
            drawCircle(c, r - 0.75.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
        }
        Lens.Blades -> drawPath(
            Path().apply {
                for (i in 0 until 5) {
                    val a = PI * (0.5 + 0.4 * i)
                    val p = Offset(at.x + r * 1.1f * cos(a).toFloat(), at.y + r * 1.1f * sin(a).toFloat())
                    if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
                }
                close()
            },
            fill,
        )
        Lens.Ring -> drawCircle(fill, r * 0.72f, at, style = Stroke(r * 0.56f))
        Lens.Oval -> drawOval(fill, Offset(at.x - r * 0.6f, at.y - r * 1.1f), Size(r * 1.2f, r * 2.2f))
    }
}

/**
 * Elige qué distancias quedan nítidas sobre un gráfico de cerca (izquierda) a lejos (derecha): cada barra dice
 * cuánta foto hay ahí. Los bordes se arrastran por separado y el centro mueve la zona entera.
 */
@Composable
internal fun ZoneSelector(
    distances: FloatArray, zone: ClosedFloatingPointRange<Float>,
    onStart: () -> Unit, onChange: (ClosedFloatingPointRange<Float>) -> Unit, onEnd: () -> Unit,
) {
    val current by rememberUpdatedState(zone)
    val start by rememberUpdatedState(onStart)
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onEnd)
    Canvas(
        Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = str(R.string.focus_range)
                stateDescription = str(R.string.focus_range_state, ((1f - zone.endInclusive) * 100).roundToInt(), ((1f - zone.start) * 100).roundToInt())
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
                    val inset = EDGE.toPx()
                    val width = size.width - 2 * inset
                    fun x(depth: Float) = inset + (1f - depth) * width
                    var lo = current.start
                    var hi = current.endInclusive
                    val left = abs(down.position.x - x(hi))
                    val right = abs(down.position.x - x(lo))
                    // Si la zona es angosta, su centro sigue siendo fácil de tomar.
                    val reach = min(26.dp.toPx(), (x(lo) - x(hi)) / 3).coerceAtLeast(12.dp.toPx())
                    val whole = down.position.x in x(hi)..x(lo) && min(left, right) > reach
                    val nearEdge = left < right
                    start()
                    horizontalDrag(drag.id) {
                        val d = -(it.position.x - it.previousPosition.x) / width
                        it.consume()
                        when {
                            whole -> { lo += d; hi += d }
                            nearEdge -> hi += d
                            else -> lo += d
                        }
                        val a = lo.coerceIn(0f, 1f)
                        val b = hi.coerceIn(0f, 1f)
                        change(
                            when {
                                whole -> (hi - lo).let { w -> lo.coerceIn(0f, max(1f - w, 0f)).let { s -> s..min(s + w, 1f) } }
                                nearEdge -> a..max(b, min(a + SLIM, 1f))
                                else -> min(a, max(b - SLIM, 0f))..b
                            },
                        )
                    }
                    end()
                }
            }
            .padding(horizontal = 20.dp)
            .height(46.dp),
    ) {
        val pad = 3.dp.toPx()
        val r = CornerRadius(9.dp.toPx())
        drawRoundRect(Ink.raised, Offset.Zero, size, r)
        val inset = EDGE.toPx() - 20.dp.toPx()
        val width = size.width - 2 * inset
        fun x(depth: Float) = inset + (1f - depth) * width
        val n = distances.size
        val step = width / n
        for (i in 0 until n) {
            // La barra i va de lejos a cerca; en pantalla lo cercano está a la izquierda.
            val depth = (i + 0.5f) / n
            val tall = distances[i] * (size.height - 4 * pad)
            if (tall < 0.5f) continue
            val sharp = depth in zone
            drawRoundRect(
                if (sharp) Ink.text else Ink.faint.copy(alpha = 0.7f), Offset(x(depth) - step / 2 + 0.5.dp.toPx(), size.height - 2 * pad - tall),
                Size(step - 1.dp.toPx(), tall), CornerRadius(1.dp.toPx()),
            )
        }
        val a = x(zone.endInclusive)
        val b = x(zone.start)
        val grip = 11.dp.toPx()
        drawRoundRect(Ink.accent.copy(alpha = 0.16f), Offset(a, 0f), Size(b - a, size.height), r)
        drawRoundRect(Ink.accent, Offset(a - grip / 2, 1.dp.toPx()), Size(b - a + grip, size.height - 2.dp.toPx()), r, Stroke(2.dp.toPx()))
        for (at in listOf(a, b)) {
            drawRoundRect(Ink.accent, Offset(at - grip / 2, 0f), Size(grip, size.height), CornerRadius(5.dp.toPx()))
            for (k in listOf(-1.5f, 1.5f)) drawLine(
                Ink.back, Offset(at + k.dp.toPx(), size.height * 0.34f), Offset(at + k.dp.toPx(), size.height * 0.66f), 1.dp.toPx(), StrokeCap.Round,
            )
        }
    }
}

/** Margen de cada lado del gráfico, con sitio para los bordes que se arrastran. */
private val EDGE = 28.dp

/** Ancho mínimo de la zona nítida. */
private const val SLIM = 0.03f
