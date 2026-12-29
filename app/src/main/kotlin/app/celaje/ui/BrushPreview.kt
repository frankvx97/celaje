package app.celaje.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.celaje.R
import app.celaje.model.Param
import app.celaje.render.Filters
import app.celaje.str
import kotlinx.coroutines.delay

/**
 * Muestra el pincel a su tamaño real: el relleno se desvanece igual que el trazo y el círculo punteado
 * marca hasta dónde pinta con toda su fuerza. [radius] va en píxeles; [softness] y [opacity], de 0 a 1.
 */
@Composable
fun BrushPreview(radius: Float, softness: Float, visible: Boolean, modifier: Modifier = Modifier, color: Color = Ink.accent, opacity: Float = 1f) {
    val show by animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 80 else 350), label = "pincel")
    if (show == 0f) return
    Canvas(modifier.semantics { contentDescription = str(R.string.brush_preview) }) { brush(center, radius, softness, color, show, fill = opacity) }
}

/** Contorno del pincel, con un relleno de opacidad [fill] si hace falta. */
fun DrawScope.brush(at: Offset, radius: Float, softness: Float, color: Color, alpha: Float = 1f, fill: Float = 0f) {
    if (radius < 0.5f) return
    val inner = 1f - softness.coerceIn(0.02f, 1f)
    if (fill > 0f) {
        val stops = Array(STOPS + 1) {
            val t = it / STOPS.toFloat()
            t to color.copy(alpha = 0.62f * fill * alpha * (1f - Filters.smoothstep(inner, 1f, t)))
        }
        drawCircle(Brush.radialGradient(*stops, center = at, radius = radius), radius, at)
    }
    fun ring(r: Float, width: Float, dash: PathEffect?) {
        drawCircle(Color.Black.copy(alpha = 0.45f * alpha), r, at, style = Stroke((width + 1.5f).dp.toPx(), pathEffect = dash))
        drawCircle(Color.White.copy(alpha = alpha), r, at, style = Stroke(width.dp.toPx(), pathEffect = dash))
    }
    ring(radius, 1.5f, null)
    if (radius * inner > 5.dp.toPx() && softness > 0.06f) ring(radius * inner, 1f, PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
}

private const val STOPS = 16

private val SIZE = Param("brush.size", R.string.brush_size, 2f, 100f, default = 20f)
private val SOFT = Param("brush.soft", R.string.feather, 0f, 100f, default = 70f)
private val OPACITY = Param("brush.opacity", R.string.brush_opacity, 5f, 100f, default = 100f)

/** El trazo se hace más grueso al presionar más. Solo aparece si la pantalla tiene un lápiz que lo mide. */
@Composable
fun PressureChip(m: EditorModel) {
    if (m.hasPressurePen) Chip(str(R.string.brush_pressure), m.pressing, icon = Icons.Rounded.Edit) { m.setPressure(!m.pressing) }
}

/**
 * Tamaño, difuminado y opacidad del pincel. Mientras se ajustan, el pincel se ve sobre la foto. Al marcar una
 * zona para la IA no hay opacidad: la zona solo indica dónde.
 */
@Composable
fun BrushControls(m: EditorModel, opacity: Boolean = true) {
    LaunchedEffect(Unit) {
        // Al empezar a pintar se muestra un momento, para saber con qué se va a pintar.
        m.brushShown = true
        delay(1100)
        m.brushShown = false
    }
    DisposableEffect(Unit) { onDispose { m.brushShown = false } }
    val show = remember(m) { { m.brushShown = true } }
    val hide = remember(m) { { m.brushShown = false } }
    ParamSlider(SIZE, m.brushSize * 400f, show, { m.brushSize = it / 400f }, hide)
    // Lado a lado, para que todo el pincel quepa en el panel sin desplazarlo.
    Row {
        ParamSlider(SOFT, (1f - m.brushHard) * 100f, show, { m.brushHard = 1f - it / 100f }, hide, Modifier.weight(1f))
        if (opacity) ParamSlider(OPACITY, m.brushOpacity * 100f, show, { m.brushOpacity = it / 100f }, hide, Modifier.weight(1f))
    }
}
