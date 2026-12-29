package app.celaje.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.celaje.R
import app.celaje.str
import kotlinx.coroutines.delay

/** Qué clase de noticia es un aviso. Lo que exige leer más dura más. */
enum class Tone(@param:StringRes private val title: Int, val back: Color, val tint: Color, val icon: ImageVector, val millis: Long) {
    Success(R.string.tone_success, Color(0xFF17402B), Color(0xFF6FDB9C), Icons.Rounded.CheckCircle, 3500),
    Info(R.string.tone_info, Color(0xFF1B3554), Color(0xFF86BDFF), Icons.Rounded.Info, 4500),
    Warning(R.string.tone_warning, Color(0xFF4A3610), Color(0xFFFFCB5C), Icons.Rounded.Warning, 6000),
    Error(R.string.tone_error, Color(0xFF511F22), Color(0xFFFF9A94), Icons.Rounded.Error, 8000);

    val label get() = str(title)
}

/** Aviso breve. No es una data class a propósito: repetir el mismo texto vuelve a mostrarlo. */
class Toast(val tone: Tone, val text: String)

fun success(text: String) = Toast(Tone.Success, text)
fun info(text: String) = Toast(Tone.Info, text)
fun warning(text: String) = Toast(Tone.Warning, text)
fun failure(text: String) = Toast(Tone.Error, text)

/** Muestra el aviso y lo retira solo; la X lo cierra antes. */
@Composable
fun ToastHost(toast: Toast?, modifier: Modifier = Modifier, onGone: () -> Unit) {
    var last by remember { mutableStateOf<Toast?>(null) }
    val signal = toastSignal()
    LaunchedEffect(toast) {
        if (toast == null) return@LaunchedEffect
        last = toast
        signal(toast.tone)
        delay(toast.tone.millis)
        onGone()
    }
    AnimatedVisibility(
        toast != null, modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        enter = fadeIn() + slideInVertically { if (TOAST_FROM_TOP) -it / 2 else it / 2 }, exit = fadeOut() + slideOutVertically { if (TOAST_FROM_TOP) -it / 2 else it / 2 },
    ) { (toast ?: last)?.let { ToastCard(it, onGone) } }
}

@Composable
private fun ToastCard(t: Toast, onClose: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.widthIn(max = 480.dp).height(IntrinsicSize.Min).clip(shape).background(t.tone.back).border(1.dp, t.tone.tint.copy(alpha = 0.35f), shape)
            .semantics { liveRegion = if (t.tone == Tone.Error) LiveRegionMode.Assertive else LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(t.tone.icon, t.tone.label, Modifier.padding(start = 14.dp).size(22.dp), tint = t.tone.tint)
        Text(
            t.text, Modifier.weight(1f, fill = false).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 14.dp),
            style = MaterialTheme.typography.bodyMedium, color = Ink.text,
        )
        Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 10.dp).background(t.tone.tint.copy(alpha = 0.35f)))
        Box(Modifier.size(48.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Close, str(R.string.notice_close), Modifier.size(18.dp), tint = Ink.text)
        }
    }
}
