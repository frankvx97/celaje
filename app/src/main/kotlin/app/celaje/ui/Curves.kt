package app.celaje.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.celaje.R
import app.celaje.model.CurveMath
import app.celaje.model.Curves
import app.celaje.model.Pt
import app.celaje.str
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val CHANNELS get() = listOf(str(R.string.light) to Ink.text, str(R.string.red) to Color(0xFFE5574F), str(R.string.green) to Color(0xFF55B96B), str(R.string.blue) to Color(0xFF5A8BF2))

@Composable
fun CurvePanel(m: EditorModel) {
    var ch by rememberSaveable { mutableIntStateOf(0) }
    Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        CurveEditor(m, ch, CHANNELS[ch].second, Modifier.weight(1f).fillMaxHeight())
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            CHANNELS.forEachIndexed { i, (name, _) -> Chip(name + if (m.edit.curves.channel(i) != Curves.LINEAR) " •" else "", i == ch) { ch = i } }
        }
    }
}

/** Tocar agrega un punto, arrastrar lo mueve y sacarlo del recuadro lo elimina. */
@Composable
private fun CurveEditor(m: EditorModel, ch: Int, color: Color, modifier: Modifier) {
    val pts = m.edit.curves.channel(ch)
    val now by rememberUpdatedState(pts)
    Canvas(
        modifier.semantics { contentDescription = str(R.string.curve_tone) }.pointerInput(ch) {
            awaitEachGesture {
                val pad = 10.dp.toPx()
                val w = size.width - 2 * pad
                val h = size.height - 2 * pad
                fun at(o: Offset) = Pt(((o.x - pad) / w).coerceIn(0f, 1f), (1 - (o.y - pad) / h).coerceIn(0f, 1f))
                fun screen(p: Pt) = Offset(pad + p.x * w, pad + (1 - p.y) * h)
                val down = awaitFirstDown()
                down.consume()
                m.begin()
                var list = now
                var i = list.indices.minBy { (screen(list[it]) - down.position).getDistance() }
                if ((screen(list[i]) - down.position).getDistance() > 30.dp.toPx()) {
                    if (list.size >= 10) return@awaitEachGesture m.commit()
                    val p = at(down.position)
                    list = (list + p).sortedBy { it.x }
                    i = list.indexOf(p)
                    m.change(m.edit.copy(curves = m.edit.curves.with(ch, list)))
                }
                val others = list.filterIndexed { k, _ -> k != i }
                val inner = i != 0 && i != list.lastIndex
                val lo = if (i == 0) 0f else list[i - 1].x + 0.02f
                val hi = if (i == list.lastIndex) 1f else list[i + 1].x - 0.02f
                val ends = list.size
                drag(down.id) { c ->
                    c.consume()
                    val out = c.position.y < -36.dp.toPx() || c.position.y > size.height + 36.dp.toPx()
                    val p = at(c.position)
                    val next = if (out && inner && ends > 2) others
                    else (others + Pt(p.x.coerceIn(minOf(lo, hi), maxOf(lo, hi)), p.y)).sortedBy { it.x }
                    m.change(m.edit.copy(curves = m.edit.curves.with(ch, next)))
                }
                m.commit()
            }
        },
    ) {
        val pad = 10.dp.toPx()
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        drawRoundRect(Ink.back, cornerRadius = CornerRadius(12.dp.toPx()))
        for (i in 0..4) {
            val k = i / 4f
            drawLine(Ink.line, Offset(pad + w * k, pad), Offset(pad + w * k, pad + h), 0.7.dp.toPx())
            drawLine(Ink.line, Offset(pad, pad + h * k), Offset(pad + w, pad + h * k), 0.7.dp.toPx())
        }
        drawLine(Ink.line, Offset(pad, pad + h), Offset(pad + w, pad), 1.dp.toPx())
        val v = CurveMath.sample(pts, 96)
        val path = Path()
        v.forEachIndexed { i, y ->
            val o = Offset(pad + w * i / 95f, pad + h * (1 - y))
            if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
        }
        drawPath(path, color, style = Stroke(2.2.dp.toPx()))
        for (p in pts) {
            val o = Offset(pad + p.x * w, pad + (1 - p.y) * h)
            drawCircle(Ink.back, 8.dp.toPx(), o)
            drawCircle(color, 5.5.dp.toPx(), o)
        }
    }
}

/** Rueda de tono y saturación para la gradación de color. */
@Composable
fun ColorWheel(
    hue: Float, sat: Float, modifier: Modifier, onStart: () -> Unit, onChange: (Float, Float) -> Unit, onEnd: () -> Unit,
) = Canvas(
    modifier.semantics { contentDescription = str(R.string.color_wheel) }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            val r = min(size.width, size.height) / 2f - 8.dp.toPx()
            fun send(o: Offset) {
                val d = o - Offset(size.width / 2f, size.height / 2f)
                val s = (d.getDistance() / r).coerceIn(0f, 1f)
                val a = (Math.toDegrees(atan2(d.y, d.x).toDouble()).toFloat() + 360f) % 360f
                onChange(Math.round(a).toFloat(), if (s < 0.05f) 0f else Math.round(s * 100) / 100f)
            }
            onStart()
            send(down.position)
            drag(down.id) {
                it.consume()
                send(it.position)
            }
            onEnd()
        }
    },
) {
    val r = min(size.width, size.height) / 2 - 8.dp.toPx()
    val hues = (0..12).map { Color.hsv((it * 30f) % 360f, 0.72f, 0.92f) }
    drawCircle(Brush.sweepGradient(hues), r)
    drawCircle(Brush.radialGradient(listOf(Color(0xFF8A8990), Color(0x008A8990)), radius = r), r)
    val a = Math.toRadians(hue.toDouble())
    val o = center + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * sat)
    drawCircle(Color.Black.copy(alpha = 0.4f), 10.dp.toPx(), o)
    drawCircle(Color.White, 8.5.dp.toPx(), o)
    drawCircle(if (sat > 0f) Color.hsv(hue % 360f, 0.72f * sat, 0.92f) else Color(0xFF8A8990), 6.dp.toPx(), o)
}
