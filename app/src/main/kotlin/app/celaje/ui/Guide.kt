package app.celaje.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.celaje.R
import app.celaje.str
import kotlinx.coroutines.launch

/** Páginas de la guía, en orden: lo que funciona sin clave, lo que la necesita y cómo crearla. */
enum class GuidePage { Free, Online, Key }

const val OPENROUTER_KEYS = "https://openrouter.ai/settings/keys"

private class Point(val icon: ImageVector?, val title: Int, val note: Int)

private val FREE = listOf(
    Point(Icons.Rounded.WbSunny, R.string.guide_free_light, R.string.guide_free_light_note),
    Point(Icons.Rounded.Gesture, R.string.guide_free_masks, R.string.guide_free_masks_note),
    Point(Icons.Rounded.BlurOn, R.string.guide_free_blur, R.string.guide_free_blur_note),
    Point(Icons.Rounded.Crop, R.string.guide_free_fix, R.string.guide_free_fix_note),
    Point(Icons.Rounded.History, R.string.guide_free_history, R.string.guide_free_history_note),
)
private val ONLINE = listOf(
    Point(Icons.Rounded.AutoAwesome, R.string.guide_ai_change, R.string.guide_ai_change_note),
    Point(Icons.Rounded.Palette, R.string.guide_ai_style, R.string.guide_ai_style_note),
    Point(Icons.Rounded.Layers, R.string.guide_ai_select, R.string.guide_ai_select_note),
    Point(Icons.Rounded.GridView, R.string.guide_ai_compare, R.string.guide_ai_compare_note),
)
/** Sin icono: son pasos y van numerados. */
private val KEY = listOf(
    Point(null, R.string.guide_key_1, R.string.guide_key_1_note),
    Point(null, R.string.guide_key_2, R.string.guide_key_2_note),
    Point(null, R.string.guide_key_3, R.string.guide_key_3_note),
    Point(null, R.string.guide_key_4, R.string.guide_key_4_note),
)

/** Recorrido breve a pantalla completa. Se abre solo la primera vez; después, desde Ajustes o al pedir una clave. */
@Composable
fun Guide(from: GuidePage, hasKey: Boolean, onClose: () -> Unit, onAddKey: () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    GuideContent(from, hasKey, onClose, onAddKey)
}

@Composable
internal fun GuideContent(from: GuidePage, hasKey: Boolean, onClose: () -> Unit, onAddKey: () -> Unit) {
    val pages = GuidePage.entries
    val pager = rememberPagerState(from.ordinal) { pages.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages.lastIndex
    Column(Modifier.fillMaxSize().background(Ink.back).statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
            when (pages[i]) {
                GuidePage.Free -> Page(R.string.guide_free_tag, R.string.guide_free_title, FREE, R.string.guide_free_note)
                GuidePage.Online -> Page(R.string.guide_ai_tag, R.string.guide_ai_title, ONLINE, R.string.guide_ai_note)
                GuidePage.Key -> Page(R.string.guide_key_tag, R.string.guide_key_title, KEY, null) {
                    val links = LocalUriHandler.current
                    QuietButton(str(R.string.guide_key_open)) { runCatching { links.openUri(OPENROUTER_KEYS) } }
                }
            }
        }
        val where = str(R.string.guide_page, pager.currentPage + 1, pages.size)
        Row(Modifier.padding(vertical = 16.dp).clearAndSetSemantics { contentDescription = where }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pages.indices.forEach { Box(Modifier.size(8.dp).background(if (it == pager.currentPage) Ink.accent else Ink.line, CircleShape)) }
        }
        Row(Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!last || !hasKey) QuietButton(str(if (last) R.string.guide_not_now else R.string.guide_skip), Modifier.weight(1f), onClick = onClose)
            PrimaryButton(str(if (!last) R.string.guide_next else if (hasKey) R.string.done else R.string.ai_add_key), Modifier.weight(1f)) {
                if (last) { if (hasKey) onClose() else onAddKey() } else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
            }
        }
    }
}

@Composable
private fun Page(tag: Int, title: Int, points: List<Point>, note: Int?, more: @Composable () -> Unit = {}) = Box(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter,
) {
    Column(Modifier.widthIn(max = 480.dp).padding(start = 24.dp, end = 24.dp, top = 48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                str(tag), Modifier.clip(CircleShape).background(Ink.raised).padding(horizontal = 12.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium, color = Ink.accent,
            )
            Text(str(title), style = MaterialTheme.typography.headlineMedium, color = Ink.text)
        }
        points.forEachIndexed { i, p ->
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(44.dp).background(Ink.raised, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    if (p.icon != null) Icon(p.icon, null, Modifier.size(22.dp), tint = Ink.text)
                    else Text("${i + 1}", style = MaterialTheme.typography.titleMedium, color = Ink.text)
                }
                Column(Modifier.weight(1f)) {
                    Text(str(p.title), style = MaterialTheme.typography.titleMedium, color = Ink.text)
                    Text(str(p.note), style = MaterialTheme.typography.bodyMedium, color = Ink.soft)
                }
            }
        }
        if (note != null) Text(str(note), style = MaterialTheme.typography.bodyMedium, color = Ink.soft)
        more()
    }
}
