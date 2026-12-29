package app.celaje.ui

import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.celaje.R
import app.celaje.ai.Mark
import app.celaje.ai.Sketch
import app.celaje.model.Pt
import app.celaje.str
import kotlin.math.min
import kotlin.math.roundToInt

private val Mark.Tool.icon: ImageVector
    get() = when (this) {
        Mark.Tool.Pen -> Icons.Rounded.Edit
        Mark.Tool.Arrow -> Icons.Rounded.ArrowOutward
        Mark.Tool.Circle -> Icons.Rounded.RadioButtonUnchecked
        Mark.Tool.Highlight -> Icons.Rounded.Highlight
    }

private val NAMES get() = listOf(str(R.string.red), str(R.string.yellow), str(R.string.green), str(R.string.blue), str(R.string.white), str(R.string.black))

/** Dibujar sobre una imagen a pantalla completa para explicarle a la IA qué se quiere. */
@Composable
fun SketchEditor(a: Attachment, onClose: () -> Unit, onDone: (List<Mark>) -> Unit) = key(a.id) {
    var marks by remember { mutableStateOf(a.marks) }
    var undone by remember { mutableStateOf<List<Mark>>(emptyList()) }
    var live by remember { mutableStateOf<Mark?>(null) }
    var tool by remember { mutableStateOf(Mark.Tool.Pen) }
    var color by remember { mutableIntStateOf(Sketch.COLORS.first()) }
    var leaving by remember { mutableStateOf(false) }
    fun close() { if (marks == a.marks) onClose() else leaving = true }
    BackHandler { close() }

    // Los toques no deben llegar al editor, que sigue debajo.
    Column(Modifier.fillMaxSize().background(Ink.back).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.Rounded.Close, str(R.string.sketch_cancel)) { close() }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center) {
                IconAction(Icons.AutoMirrored.Rounded.Undo, str(R.string.stroke_undo), enabled = marks.isNotEmpty()) { undone = undone + marks.last(); marks = marks.dropLast(1) }
                IconAction(Icons.AutoMirrored.Rounded.Redo, str(R.string.stroke_redo), enabled = undone.isNotEmpty()) { marks = marks + undone.last(); undone = undone.dropLast(1) }
            }
            PrimaryButton(str(R.string.done), icon = Icons.Rounded.Check) { onDone(marks) }
        }
        SketchCanvas(a, marks + listOfNotNull(live), Modifier.weight(1f).fillMaxWidth()) { p, touch ->
            when (touch) {
                Touch.Down -> live = Mark(tool, color, listOf(p))
                Touch.Move -> live = live?.to(p)
                Touch.Up -> { live?.takeIf { it.valid }?.let { marks = marks + it; undone = emptyList() }; live = null }
                Touch.Cancel -> live = null
            }
        }
        // Se borra sin soltar su lugar: el lienzo no puede cambiar de tamaño a mitad de un trazo.
        Text(
            str(R.string.sketch_hint),
            Modifier.fillMaxWidth().padding(top = 10.dp).alpha(if (marks.isEmpty() && live == null) 1f else 0f),
            style = MaterialTheme.typography.bodySmall, color = Ink.soft, textAlign = TextAlign.Center,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            Sketch.COLORS.forEachIndexed { i, c ->
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { color = c }.semantics { contentDescription = NAMES[i]; selected = color == c },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(if (color == c) 32.dp else 24.dp).border(2.dp, if (color == c) Ink.text else Ink.line, CircleShape)
                            .padding(if (color == c) 5.dp else 0.dp).background(Color(c), CircleShape),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Ink.panel).padding(8.dp)) {
            Mark.Tool.entries.forEach { t -> ToolButton(t.icon, t.label, Modifier.weight(1f), selected = tool == t) { tool = t } }
        }
    }
    if (leaving) ConfirmDialog(str(R.string.sketch_discard), str(R.string.sketch_discard_note), str(R.string.discard), { leaving = false }) { leaving = false; onClose() }
}

private enum class Touch { Down, Move, Up, Cancel }

@Composable
private fun SketchCanvas(a: Attachment, marks: List<Mark>, modifier: Modifier, onMark: (Pt, Touch) -> Unit) {
    val image = remember(a.base) { a.base.asImageBitmap() }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    fun area(size: Size): Rect {
        val k = min(size.width / image.width, size.height / image.height) * zoom
        val w = image.width * k
        val h = image.height * k
        return Rect(Offset((size.width - w) / 2 + pan.x, (size.height - h) / 2 + pan.y), Size(w, h))
    }

    Canvas(
        modifier.clipToBounds().semantics { contentDescription = str(R.string.sketch_canvas) }.pointerInput(a.id) {
            fun full() = Size(size.width.toFloat(), size.height.toFloat())
            fun at(o: Offset) = area(full()).let { r -> Pt(((o.x - r.left) / r.width).coerceIn(0f, 1f), ((o.y - r.top) / r.height).coerceIn(0f, 1f)) }
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var moving = false
                onMark(at(down.position), Touch.Down)
                while (true) {
                    val ev = awaitPointerEvent()
                    if (ev.changes.count { it.pressed } >= 2 && !moving) {
                        moving = true
                        onMark(Pt(0f, 0f), Touch.Cancel)
                    }
                    if (moving) {
                        val c = ev.calculateCentroid()
                        val full = full()
                        if (c != Offset.Unspecified) {
                            val next = (zoom * ev.calculateZoom()).coerceIn(1f, 8f)
                            val from = c - Offset(full.width / 2, full.height / 2)
                            // Lo que está bajo los dedos se queda bajo los dedos.
                            pan = from - (from - pan) * (next / zoom) + ev.calculatePan()
                            zoom = next
                            val r = area(full)
                            val mx = ((r.width - full.width) / 2).coerceAtLeast(0f)
                            val my = ((r.height - full.height) / 2).coerceAtLeast(0f)
                            pan = Offset(pan.x.coerceIn(-mx, mx), pan.y.coerceIn(-my, my))
                        }
                    } else ev.changes.firstOrNull { it.id == down.id }?.let { if (it.pressed && it.positionChanged()) onMark(at(it.position), Touch.Move) }
                    ev.changes.forEach { it.consume() }
                    if (ev.changes.none { it.pressed }) {
                        if (!moving) onMark(Pt(0f, 0f), Touch.Up)
                        break
                    }
                }
            }
        },
    ) {
        val r = area(size)
        drawImage(image, dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()), dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()))
        drawIntoCanvas { Sketch.draw(it.nativeCanvas, marks, RectF(r.left, r.top, r.right, r.bottom)) }
    }
}
