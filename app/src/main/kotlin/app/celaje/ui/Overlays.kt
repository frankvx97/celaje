package app.celaje.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.celaje.model.Crop
import app.celaje.model.Heal
import app.celaje.model.MaskKind
import app.celaje.model.Pt
import app.celaje.render.Geometry
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** Mensaje breve que se retira solo. */
@Composable
fun BoxScope.Notice(text: String?, onGone: () -> Unit) {
    var last by remember { mutableStateOf("") }
    LaunchedEffect(text) {
        if (text != null) {
            last = text
            delay(3800)
            onGone()
        }
    }
    AnimatedVisibility(
        text != null, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 104.dp),
        enter = fadeIn(), exit = fadeOut(),
    ) {
        Text(
            text ?: last, style = MaterialTheme.typography.bodyMedium, color = Ink.back, textAlign = TextAlign.Center,
            modifier = Modifier.background(Ink.text, RoundedCornerShape(14.dp)).clickable { onGone() }.padding(horizontal = 18.dp, vertical = 12.dp),
        )
    }
}

/** Velo que bloquea la pantalla mientras hay un trabajo en curso. */
@Composable
fun BoxScope.Working(label: String?, progress: Float) {
    if (label == null) return
    Box(
        Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.62f))
            .clickable(remember { MutableInteractionSource() }, null) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            if (progress >= 0f) LinearProgressIndicator({ progress }, Modifier.width(190.dp), color = Ink.accent, trackColor = Ink.line)
            else CircularProgressIndicator(Modifier.size(38.dp), color = Ink.accent, trackColor = Ink.line, strokeCap = StrokeCap.Round)
            Text(label, style = MaterialTheme.typography.titleSmall, color = Ink.text)
        }
    }
}

/**
 * Gestos sobre la foto. Un dedo hace lo que pida la herramienta activa; dos dedos siempre
 * acercan y mueven.
 */
@Composable
fun PhotoGestures(m: EditorModel, modifier: Modifier = Modifier) {
    val picking = m.picking
    var cursor by remember { mutableStateOf<Offset?>(null) }
    val doTap by rememberUpdatedState { at: Offset ->
        when {
            picking && m.tool == Tool.Masks -> m.pickColor(at)
            picking && m.tool == Tool.Blur -> m.focusAt(at)
            m.tool == Tool.Heal -> m.healTap(at)
        }
    }
    Box(
        modifier.pointerInput(picking, m.tool) {
            var lastTap = 0L
            var lastAt = Offset.Zero
            awaitEachGesture {
                val down = awaitFirstDown()
                val pen = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                val painting = m.paints(pen, down.type == PointerType.Eraser || currentEvent.buttons.isSecondaryPressed)
                var mode = 0 // 0 sin decidir, 1 un dedo, 2 dos dedos, 3 comparando
                var grab: Grab? = null
                var moved = Offset.Zero
                val longPress = down.uptimeMillis + 380
                while (true) {
                    val wait = longPress - down.uptimeMillis
                    val ev = if (mode == 0 && !painting) withTimeoutOrNull(wait) { awaitPointerEvent() } else awaitPointerEvent()
                    if (ev == null) {
                        // Mantener presionado muestra la foto original.
                        mode = 3
                        m.compare(true)
                        continue
                    }
                    val pressed = ev.changes.count { it.pressed }
                    if (pressed >= 2 && mode != 3) {
                        if (mode == 1 && painting) m.strokeCancel()
                        if (mode == 1 && grab != null) m.commit()
                        cursor = null
                        mode = 2
                    }
                    if (mode == 2) {
                        val c = ev.calculateCentroid()
                        if (c != Offset.Unspecified) m.transform(c, ev.calculatePan(), ev.calculateZoom())
                        ev.changes.forEach { if (it.positionChanged()) it.consume() }
                    } else if (mode != 3) {
                        val c = ev.changes.first()
                        val d = c.position - c.previousPosition
                        moved += d
                        if (mode == 0 && moved.getDistance() > viewConfiguration.touchSlop * (if (painting) 0.4f else 1f)) {
                            mode = 1
                            if (painting) m.strokeStart(down.position)
                            else {
                                grab = Grab.find(m, down.position, 34.dp.toPx())
                                if (grab != null) m.begin()
                            }
                        }
                        if (mode == 1 && c.pressed) {
                            val g = grab
                            when {
                                painting -> {
                                    cursor = c.position
                                    m.strokeMove(c.position)
                                }
                                g != null -> g.drag(m, c.position, d)
                                else -> m.transform(Offset(size.width / 2f, size.height / 2f), d, 1f)
                            }
                            c.consume()
                        }
                    }
                    if (pressed == 0) {
                        if (mode == 0) {
                            val at = ev.changes.first().position
                            val now = ev.changes.first().uptimeMillis
                            if (painting) {
                                m.strokeStart(at)
                                m.strokeEnd()
                            } else if (now - lastTap < 280 && (at - lastAt).getDistance() < 60.dp.toPx() && !picking && m.tool != Tool.Heal) {
                                m.toggleZoom(at)
                                lastTap = 0
                            } else {
                                doTap(at)
                                lastTap = now
                                lastAt = at
                            }
                        } else if (mode == 1) {
                            if (painting) m.strokeEnd() else if (grab != null) m.commit()
                        } else if (mode == 3) m.compare(false)
                        cursor = null
                        break
                    }
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            if (m.canvas == Size.Zero || !m.ready || m.comparing) return@Canvas
            if (m.tool == Tool.Masks && !m.brushing) maskGuides(m)
            if (m.tool == Tool.Heal) healGuides(m)
            if (m.tool == Tool.Ai) zoneOverlay(m)
            cursor?.takeUnless { m.tool == Tool.Ai && m.studio.lasso }?.let {
                val r = m.screenRadius(m.brushRadius())
                drawCircle(Color.Black.copy(alpha = 0.5f), r, it, style = Stroke(3.dp.toPx()))
                drawCircle(Color.White, r, it, style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}

/** Zona elegida para la IA y el trazo que se está dibujando. */
private fun DrawScope.zoneOverlay(m: EditorModel) {
    val s = m.studio
    s.overlay?.let { b ->
        val corners = listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f)).map(m::toScreen)
        val w = b.width.toFloat()
        val h = b.height.toFloat()
        val matrix = android.graphics.Matrix().apply {
            setPolyToPoly(floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, corners.flatMap { listOf(it.x, it.y) }.toFloatArray(), 0, 4)
        }
        val r = m.imageRect()
        clipRect(r.left, r.top, r.right, r.bottom) { drawContext.canvas.nativeCanvas.drawBitmap(b, matrix, ZONE_PAINT) }
    }
    val live = s.live ?: return
    val p = Path()
    live.pts.forEachIndexed { i, q -> m.toScreen(q).let { if (i == 0) p.moveTo(it.x, it.y) else p.lineTo(it.x, it.y) } }
    val c = if (live.erase) Color.White else Ink.accent
    if (live.fill) {
        drawPath(p, c.copy(alpha = 0.25f))
        guide(p)
    } else if (live.pts.size == 1) drawCircle(c.copy(alpha = 0.45f), m.screenRadius(live.radius), m.toScreen(live.pts[0]))
    else drawPath(p, c.copy(alpha = 0.45f), style = Stroke(m.screenRadius(live.radius) * 2, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private val ZONE_PAINT = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
    colorFilter = android.graphics.PorterDuffColorFilter(0x73FF8A65, android.graphics.PorterDuff.Mode.SRC_IN)
}

/** Algo que se puede arrastrar sobre la foto: un punto de una máscara o un parche. */
private class Grab(val drag: (EditorModel, Offset, Offset) -> Unit) {
    companion object {
        fun find(m: EditorModel, at: Offset, reach: Float): Grab? {
            if (m.tool == Tool.Heal) {
                val h = m.healIndex?.let { m.edit.heals.getOrNull(it) } ?: return null
                val s = m.toScreen(Pt(h.sx, h.sy))
                val d = m.toScreen(Pt(h.x, h.y))
                val r = max(m.screenRadius(h.radius), reach)
                fun shift(f: (Heal, Pt) -> Heal) = Grab { mm, _, delta ->
                    val a = mm.toSource(Offset.Zero)
                    val b = mm.toSource(delta)
                    mm.updateHeal { f(it, Pt(b.x - a.x, b.y - a.y)) }
                }
                return when {
                    (s - at).getDistance() < r -> shift { q, v -> q.copy(sx = q.sx + v.x, sy = q.sy + v.y) }
                    (d - at).getDistance() < r -> shift { q, v -> q.copy(x = q.x + v.x, y = q.y + v.y) }
                    else -> null
                }
            }
            val k = m.mask ?: return null
            if (m.tool != Tool.Masks) return null
            if (k.kind == MaskKind.Linear) {
                val p = m.toScreen(Pt(k.a[0], k.a[1]))
                val q = m.toScreen(Pt(k.a[2], k.a[3]))
                val c = (p + q) / 2f
                fun point(i: Int) = Grab { mm, pos, _ ->
                    val s = mm.toSource(pos)
                    mm.updateMask { it.copy(a = it.a.toMutableList().apply { this[i] = s.x; this[i + 1] = s.y }) }
                }
                return when {
                    (p - at).getDistance() < reach -> point(0)
                    (q - at).getDistance() < reach -> point(2)
                    (c - at).getDistance() < reach -> Grab { mm, _, delta ->
                        val a = mm.toSource(p)
                        val b = mm.toSource(p + delta)
                        mm.updateMask {
                            it.copy(a = listOf(it.a[0] + b.x - a.x, it.a[1] + b.y - a.y, it.a[2] + b.x - a.x, it.a[3] + b.y - a.y))
                        }
                    }
                    else -> null
                }
            }
            if (k.kind == MaskKind.Radial) {
                val asp = m.srcSize.first.toFloat() / m.srcSize.second
                val c = m.toScreen(Pt(k.a[0], k.a[1]))
                val (hx, hy) = radialHandles(m, k.a, k.b)
                fun radius(axis: Int) = Grab { mm, pos, _ ->
                    val s = mm.toSource(pos)
                    mm.updateMask {
                        val dx = (s.x - it.a[0]) * asp
                        val dy = s.y - it.a[1]
                        val r = hypot(dx, dy).coerceIn(0.02f, 2f)
                        val turn = atan2(dy, dx) - if (axis == 1) (PI / 2).toFloat() else 0f
                        it.copy(a = it.a.toMutableList().apply { this[2 + axis] = r }, b = it.b.toMutableList().apply { this[0] = turn })
                    }
                }
                return when {
                    (hx - at).getDistance() < reach -> radius(0)
                    (hy - at).getDistance() < reach -> radius(1)
                    (c - at).getDistance() < reach * 1.4f -> Grab { mm, _, delta ->
                        val a = mm.toSource(Offset.Zero)
                        val b = mm.toSource(delta)
                        mm.updateMask { it.copy(a = it.a.toMutableList().apply { this[0] += b.x - a.x; this[1] += b.y - a.y }) }
                    }
                    else -> null
                }
            }
            return null
        }
    }
}

private fun radialPoint(m: EditorModel, a: List<Float>, b: List<Float>, t: Float, k: Float = 1f): Offset {
    val asp = m.srcSize.first.toFloat() / m.srcSize.second
    val x = cos(t) * a[2] * k
    val y = sin(t) * a[3] * k
    val c = cos(b[0])
    val s = sin(b[0])
    return m.toScreen(Pt(a[0] + (x * c - y * s) / asp, a[1] + x * s + y * c))
}

private fun radialHandles(m: EditorModel, a: List<Float>, b: List<Float>) =
    radialPoint(m, a, b, 0f) to radialPoint(m, a, b, (PI / 2).toFloat())

private fun DrawScope.handle(at: Offset, big: Boolean = false) {
    val r = (if (big) 9 else 7).dp.toPx()
    drawCircle(Color.Black.copy(alpha = 0.35f), r + 1.5.dp.toPx(), at)
    drawCircle(if (big) Ink.accent else Color.White, r, at)
}

private fun DrawScope.guide(path: Path, dashed: Boolean = false) {
    val fx = if (dashed) PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())) else null
    drawPath(path, Color.Black.copy(alpha = 0.35f), style = Stroke(3.dp.toPx(), pathEffect = fx))
    drawPath(path, Color.White, style = Stroke(1.3.dp.toPx(), pathEffect = fx))
}

private fun DrawScope.maskGuides(m: EditorModel) {
    val k = m.mask ?: return
    if (k.kind == MaskKind.Linear) {
        val p = m.toScreen(Pt(k.a[0], k.a[1]))
        val q = m.toScreen(Pt(k.a[2], k.a[3]))
        val d = q - p
        val len = max(d.getDistance(), 1f)
        val n = Offset(-d.y / len, d.x / len) * (size.width + size.height)
        for ((o, dash) in listOf(p to false, (p + q) / 2f to true, q to false)) {
            guide(Path().apply { moveTo(o.x - n.x, o.y - n.y); lineTo(o.x + n.x, o.y + n.y) }, dash)
        }
        handle(p)
        handle(q)
        handle((p + q) / 2f, true)
    }
    if (k.kind == MaskKind.Radial) {
        for ((scale, dash) in listOf(1f to false, 1f - k.b[1] to true)) {
            val path = Path()
            for (i in 0..72) {
                val o = radialPoint(m, k.a, k.b, (i / 72f * 2 * PI).toFloat(), scale)
                if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
            }
            guide(path, dash)
        }
        val (a, b) = radialHandles(m, k.a, k.b)
        handle(a)
        handle(b)
        handle(m.toScreen(Pt(k.a[0], k.a[1])), true)
    }
}

private fun DrawScope.healGuides(m: EditorModel) {
    m.edit.heals.forEachIndexed { i, h ->
        val d = m.toScreen(Pt(h.x, h.y))
        val r = m.screenRadius(h.radius)
        fun ring(o: Offset, dash: Boolean) = guide(
            Path().apply { addOval(Rect(o - Offset(r, r), Size(2 * r, 2 * r))) }, dash,
        )
        if (i == m.healIndex) {
            val s = m.toScreen(Pt(h.sx, h.sy))
            ring(d, false)
            ring(s, true)
            val v = s - d
            val l = v.getDistance()
            if (l > 2 * r) guide(Path().apply { val u = v / l * r; moveTo(d.x + u.x, d.y + u.y); lineTo(s.x - u.x, s.y - u.y) })
        } else handle(d)
    }
}

/** Marco de recorte con esquinas, lados y cuadrícula de tercios. */
@Composable
fun CropOverlay(m: EditorModel, ratio: Float?, modifier: Modifier = Modifier) {
    val lock by rememberUpdatedState(ratio)
    var dragging by remember { mutableStateOf(false) }
    Canvas(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val img = m.imageRect()
                val c0 = m.edit.crop
                fun sx(v: Float) = img.left + v * img.width
                fun sy(v: Float) = img.top + v * img.height
                val reach = 32.dp.toPx()
                val p = down.position
                val inY = p.y > sy(c0.t) - reach && p.y < sy(c0.b) + reach
                val inX = p.x > sx(c0.l) - reach && p.x < sx(c0.r) + reach
                val left = inY && abs(p.x - sx(c0.l)) < reach
                val right = !left && inY && abs(p.x - sx(c0.r)) < reach
                val top = inX && abs(p.y - sy(c0.t)) < reach
                val bottom = !top && inX && abs(p.y - sy(c0.b)) < reach
                val move = !left && !right && !top && !bottom
                m.begin()
                m.forgetCropAnchor()
                dragging = true
                while (true) {
                    val ev = awaitPointerEvent()
                    val c = ev.changes.first()
                    val d = c.position - down.position
                    val dx = d.x / img.width
                    val dy = d.y / img.height
                    c.consume()
                    val next = if (move) {
                        c0.copy(l = c0.l + dx, r = c0.r + dx, t = c0.t + dy, b = c0.b + dy)
                    } else resize(c0, dx, dy, left, right, top, bottom, lock?.let { it * img.height / img.width })
                    // Si no cabe completo, se acerca lo más posible al borde.
                    if (next != null) fitBetween(m, m.edit.crop, next)?.let(m::setCrop)
                    if (!ev.changes.any { it.pressed }) break
                }
                dragging = false
                m.commit()
            }
        },
    ) {
        val img = m.imageRect()
        if (img == Rect.Zero || m.comparing) return@Canvas
        val c = m.edit.crop
        val r = Rect(img.left + c.l * img.width, img.top + c.t * img.height, img.left + c.r * img.width, img.top + c.b * img.height)
        val veil = Ink.back.copy(alpha = if (dragging) 0.5f else 0.72f)
        drawRect(veil, Offset.Zero, Size(size.width, r.top))
        drawRect(veil, Offset(0f, r.bottom), Size(size.width, size.height - r.bottom))
        drawRect(veil, Offset(0f, r.top), Size(r.left, r.height))
        drawRect(veil, Offset(r.right, r.top), Size(size.width - r.right, r.height))
        val thin = Color.White.copy(alpha = if (dragging) 0.6f else 0.28f)
        for (i in 1..2) {
            val x = r.left + r.width * i / 3
            val y = r.top + r.height * i / 3
            drawLine(thin, Offset(x, r.top), Offset(x, r.bottom), 1.dp.toPx())
            drawLine(thin, Offset(r.left, y), Offset(r.right, y), 1.dp.toPx())
        }
        drawRect(Color.White.copy(alpha = 0.85f), r.topLeft, r.size, style = Stroke(1.2.dp.toPx()))
        val k = 22.dp.toPx()
        val w = 3.5.dp.toPx()
        for ((o, ax, ay) in listOf(
            Triple(r.topLeft, 1f, 1f), Triple(r.topRight, -1f, 1f), Triple(r.bottomLeft, 1f, -1f), Triple(r.bottomRight, -1f, -1f),
        )) {
            drawLine(Color.White, o, o + Offset(k * ax, 0f), w, StrokeCap.Round)
            drawLine(Color.White, o, o + Offset(0f, k * ay), w, StrokeCap.Round)
        }
    }
}

/** Cambia el tamaño del encuadre; [k] es ancho/alto en unidades normalizadas si hay proporción fija. */
private fun resize(c: Crop, dx: Float, dy: Float, left: Boolean, right: Boolean, top: Boolean, bottom: Boolean, k: Float?): Crop? {
    val small = 0.06f
    var l = c.l
    var r = c.r
    var t = c.t
    var b = c.b
    if (left) l = minOf(c.l + dx, r - small)
    if (right) r = maxOf(c.r + dx, l + small)
    if (top) t = minOf(c.t + dy, b - small)
    if (bottom) b = maxOf(c.b + dy, t + small)
    if (k != null) {
        val side = left || right
        val upright = top || bottom
        if (side && (!upright || abs(dx) >= abs(dy))) {
            val h = (r - l) / k
            if (top) t = b - h else if (bottom) b = t + h else {
                val m = (c.t + c.b) / 2
                t = m - h / 2
                b = m + h / 2
            }
        } else {
            val w = (b - t) * k
            if (left) l = r - w else if (right) r = l + w else {
                val m = (c.l + c.r) / 2
                l = m - w / 2
                r = m + w / 2
            }
        }
    }
    return c.copy(l = l, t = t, r = r, b = b).takeIf { it.w >= small / 2 && it.h >= small / 2 }
}

private fun fitBetween(m: EditorModel, from: Crop, to: Crop): Crop? {
    val (w, h) = m.srcSize
    if (Geometry.fits(w, h, to)) return to
    if (!Geometry.fits(w, h, from)) return null
    fun mix(s: Float) = to.copy(
        l = from.l + (to.l - from.l) * s, t = from.t + (to.t - from.t) * s,
        r = from.r + (to.r - from.r) * s, b = from.b + (to.b - from.b) * s,
    )
    var lo = 0f
    var hi = 1f
    repeat(12) {
        val mid = (lo + hi) / 2
        if (Geometry.fits(w, h, mix(mid))) lo = mid else hi = mid
    }
    return if (lo > 0.001f) mix(lo) else null
}
