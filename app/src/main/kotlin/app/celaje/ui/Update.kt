package app.celaje.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.celaje.BuildConfig
import app.celaje.ContraluzApp
import app.celaje.R
import app.celaje.data.Updates
import app.celaje.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
private fun updates(): Updates = (LocalContext.current.applicationContext as ContraluzApp).updates

/** Aviso en la galería cuando hay una versión más reciente. */
@Composable
fun UpdateBanner() {
    val updates = updates()
    val r = updates.available ?: return
    if (updates.dismissed == r.version) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(Ink.raised)
            .clickable { updates.showing = true }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(22.dp), tint = Ink.accent)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(str(R.string.update_ready, r.version), style = MaterialTheme.typography.titleSmall, color = Ink.text)
            Text(
                r.notes.firstOrNull() ?: str(R.string.update_tap), style = MaterialTheme.typography.bodySmall, color = Ink.soft,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        IconAction(Icons.Rounded.Close, str(R.string.notice_close), tint = Ink.soft) { updates.dismiss() }
    }
}

/** Novedades de la versión y su descarga, que hace el navegador. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet() {
    val updates = updates()
    val links = LocalUriHandler.current
    val r = updates.available
    // Mientras tanto pudo salir otra versión: se comprueba al abrir el detalle, que se actualiza solo.
    LaunchedEffect(updates.showing) {
        if (updates.showing) withContext(Dispatchers.IO) { runCatching { updates.check(force = true) } }
    }
    if (!updates.showing || r == null) return
    var failed by remember { mutableStateOf(false) }
    fun open(url: String) { failed = runCatching { links.openUri(url) }.isFailure }
    ModalBottomSheet({ updates.showing = false }, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.panel) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text("Contraluz ${r.version}", style = MaterialTheme.typography.titleLarge, color = Ink.text)
                val size = if (r.bytes > 0) str(R.string.update_size, (r.bytes / 1e6).roundToInt()) else ""
                Text(str(R.string.update_current, BuildConfig.VERSION_NAME, size), style = MaterialTheme.typography.bodySmall, color = Ink.soft)
            }
            r.notes.forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium, color = Ink.text) }
            Text(
                str(R.string.update_note),
                style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
            )
            if (failed) Text(str(R.string.update_no_browser), style = MaterialTheme.typography.bodySmall, color = Ink.accent)
            NoticeSwitch()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuietButton(str(R.string.update_github), Modifier.weight(1f)) { open(r.page) }
                PrimaryButton(str(R.string.update_download), Modifier.weight(1f), icon = Icons.Rounded.Download) { open(Updates.DOWNLOAD) }
            }
        }
    }
}

/** Sección de Ajustes: versión instalada, búsqueda manual y avisos. */
@Composable
fun UpdateSection() {
    val updates = updates()
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val r = updates.available
    Text(str(R.string.updates), style = MaterialTheme.typography.titleMedium, color = Ink.text)
    Text(
        status ?: if (r != null) str(R.string.update_available, BuildConfig.VERSION_NAME, r.version) else str(R.string.version_installed, BuildConfig.VERSION_NAME),
        style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
    )
    if (r != null) PrimaryButton(str(R.string.update_view, r.version)) { updates.showing = true }
    QuietButton(if (checking) str(R.string.update_checking) else str(R.string.update_check), enabled = !checking) {
        checking = true
        scope.launch {
            status = withContext(Dispatchers.IO) { runCatching { updates.check(force = true) } }.fold(
                { if (updates.available == null) str(R.string.version_latest, BuildConfig.VERSION_NAME) else null },
                { str(R.string.update_failed) },
            )
            checking = false
        }
    }
    NoticeSwitch()
}

@Composable
private fun NoticeSwitch() {
    val updates = updates()
    var on by remember { mutableStateOf(updates.notices) }
    var problem by remember { mutableStateOf<String?>(null) }
    // El permiso puede cambiar desde los ajustes del teléfono.
    LifecycleResumeEffect(Unit) {
        on = updates.notices
        onPauseOrDispose { }
    }
    fun set(v: Boolean) {
        updates.notices = v
        on = updates.notices
        problem = when {
            !v || on -> null
            updates.allowed() -> str(R.string.notices_failed)
            else -> str(R.string.notices_permission)
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { set(true) }
    fun toggle(v: Boolean) = if (v && !updates.allowed() && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else set(v)
    Row(Modifier.fillMaxWidth().clickable { toggle(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(str(R.string.notices), style = MaterialTheme.typography.bodyMedium, color = Ink.text)
            Text(
                problem ?: str(R.string.notices_note),
                style = MaterialTheme.typography.bodySmall, color = if (problem != null) Ink.accent else Ink.soft,
            )
        }
        Switch(on, ::toggle)
    }
}
