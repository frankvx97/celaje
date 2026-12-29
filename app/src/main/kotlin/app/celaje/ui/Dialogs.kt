package app.celaje.ui

import android.content.Intent
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.celaje.BuildConfig
import app.celaje.ContraluzApp
import app.celaje.R
import app.celaje.Texts
import app.celaje.ai.ModelInfo
import app.celaje.ai.OpenRouter
import app.celaje.data.ExportFormat
import app.celaje.data.ExportOptions
import app.celaje.data.Photos
import app.celaje.model.Param
import app.celaje.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val SIZES get() = listOf(str(R.string.original) to null, "4096 px" to 4096, "2048 px" to 2048, "1080 px" to 1080)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(m: EditorModel, onClose: () -> Unit) {
    val context = LocalContext.current
    var format by rememberSaveable { mutableStateOf(ExportFormat.Jpeg) }
    var size by rememberSaveable { mutableStateOf<Int?>(null) }
    var quality by rememberSaveable { mutableStateOf(95f) }
    var location by rememberSaveable { mutableStateOf(false) }
    fun run(share: Boolean) {
        onClose()
        m.export(ExportOptions(format, quality.roundToInt(), size, location)) { u ->
            if (share) context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    str(R.string.share_photo),
                ),
            ) else m.message = success(str(R.string.saved_in, Photos.ALBUM))
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.panel) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(str(R.string.export), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
            Section(str(R.string.export_format))
            ChipRow { ExportFormat.entries.forEach { f -> Chip(f.label, f == format) { format = f } } }
            Section(str(R.string.export_size))
            ChipRow { SIZES.forEach { (n, s) -> Chip(n, s == size) { size = s } } }
            if (format == ExportFormat.Jpeg) {
                val p = remember { Param("export.quality", R.string.export_quality, 60f, 100f, default = 95f) }
                ParamSlider(p, quality, {}, { quality = it }, {}, Modifier.padding(top = 8.dp))
            }
            Row(
                Modifier.fillMaxWidth().clickable { location = !location }.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(str(R.string.export_location), style = MaterialTheme.typography.bodyMedium)
                    Text(str(R.string.export_location_note), style = MaterialTheme.typography.bodySmall, color = Ink.soft)
                }
                Switch(location, { location = it })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuietButton(str(R.string.share), Modifier.weight(1f), icon = Icons.Rounded.IosShare) { run(true) }
                PrimaryButton(str(R.string.save), Modifier.weight(1f)) { run(false) }
            }
        }
    }
}

@Composable
fun NameDialog(title: String, label: String, action: String, onClose: () -> Unit, initial: String = "", onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onClose, containerColor = Ink.raised,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { OutlinedTextField(text, { text = it.take(30) }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton({ onDone(text) }, enabled = text.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(onClose) { Text(str(R.string.cancel), color = Ink.soft) } },
    )
}

@Composable
fun ConfirmDialog(title: String, body: String, action: String, onClose: () -> Unit, onDone: () -> Unit) = AlertDialog(
    onClose, containerColor = Ink.raised,
    title = { Text(title, style = MaterialTheme.typography.titleMedium) },
    text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = Ink.soft) },
    confirmButton = { TextButton(onDone) { Text(action) } },
    dismissButton = { TextButton(onClose) { Text(str(R.string.cancel), color = Ink.soft) } },
)

@Composable
fun SettingsScreen(askKey: Boolean = false, onAsked: () -> Unit = {}, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as ContraluzApp
    val settings = app.settings
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(settings.apiKey) }
    var key by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(settings.textModel) }
    var choosing by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val field = remember { FocusRequester() }
    // Se llegó con «Agregar mi clave»: el campo queda a la vista y listo para pegarla.
    LaunchedEffect(askKey) {
        if (!askKey) return@LaunchedEffect
        scroll.animateScrollTo(0)
        if (saved == null) field.requestFocus()
        onAsked()
    }

    Column(Modifier.fillMaxSize().background(Ink.back).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.AutoMirrored.Rounded.ArrowBack, str(R.string.back), onClick = onBack)
            Text(str(R.string.settings), style = MaterialTheme.typography.titleLarge, color = Ink.text, modifier = Modifier.padding(start = 6.dp))
        }
        Column(Modifier.verticalScroll(scroll).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(str(R.string.settings_ai), style = MaterialTheme.typography.titleMedium, color = Ink.text)
            Text(
                str(R.string.settings_ai_note),
                style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
            )
            if (saved != null) Row(
                Modifier.fillMaxWidth().background(Ink.panel, RoundedCornerShape(16.dp)).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Check, null, tint = Ink.accent)
                Text(str(R.string.key_saved, saved!!.takeLast(4)), Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Ink.text)
                TextButton({ settings.apiKey = null; saved = null; status = null }) { Text(str(R.string.remove)) }
            } else {
                OutlinedTextField(
                    key, { key = it; status = null }, Modifier.fillMaxWidth().focusRequester(field), label = { Text(str(R.string.key_label)) }, placeholder = { Text("sk-or-…") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(if (checking) str(R.string.key_checking) else str(R.string.save), enabled = key.isNotBlank() && !checking) {
                        checking = true
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { OpenRouter(key.trim()).checkKey() } }
                                .onSuccess { settings.apiKey = key; saved = settings.apiKey; key = ""; status = null }
                                .onFailure { status = it.message }
                            checking = false
                        }
                    }
                    QuietButton(str(R.string.guide_key_how)) { app.guide = GuidePage.Key }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ink.accent) }
            Text(str(R.string.key_encrypted), style = MaterialTheme.typography.bodySmall, color = Ink.faint)
            ModelRow(str(R.string.text_model), text, saved != null) { choosing = true }
            Text(
                str(R.string.text_model_note),
                style = MaterialTheme.typography.bodySmall, color = Ink.faint,
            )
            Spacer(Modifier.height(10.dp))
            LanguageSection()
            Spacer(Modifier.height(10.dp))
            UpdateSection()
            Spacer(Modifier.height(10.dp))
            DiagnosticsSection()
            Spacer(Modifier.height(10.dp))
            Text(str(R.string.about), style = MaterialTheme.typography.titleMedium, color = Ink.text)
            Text(
                str(R.string.about_text, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
            )
            QuietButton(str(R.string.guide_view)) { app.guide = GuidePage.Free }
        }
    }
    if (choosing) ModelSheet(saved.orEmpty(), text, { choosing = false }) {
        settings.textModel = it
        text = it
        choosing = false
    }
}

/** Idioma de la app: el del teléfono o uno fijo. */
@Composable
private fun LanguageSection() {
    val activity = LocalActivity.current
    val chosen = Texts.language
    fun pick(v: String?) {
        Texts.language = v
        // Desde Android 13 el sistema vuelve a abrir la pantalla por su cuenta.
        if (Build.VERSION.SDK_INT < 33) activity?.recreate()
    }
    Text(str(R.string.language), style = MaterialTheme.typography.titleMedium, color = Ink.text)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip(str(R.string.language_phone), chosen == null) { pick(null) }
        Texts.LANGUAGES.forEach { (code, name) -> Chip(name, chosen == code) { pick(code) } }
    }
}

@Composable
private fun ModelRow(label: String, value: String, enabled: Boolean, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.panel).clickable(enabled = enabled, onClick = onClick).padding(16.dp),
) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = Ink.soft)
    Text(value.removePrefix("~"), style = MaterialTheme.typography.titleSmall, color = if (enabled) Ink.text else Ink.faint)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(key: String, current: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    var list by remember { mutableStateOf<List<ModelInfo>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { OpenRouter(key).visionModels() } }
            .onSuccess { list = it }.onFailure { error = it.message }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.panel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).imePadding()) {
            Text(str(R.string.text_models), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), label = { Text(str(R.string.search)) }, singleLine = true)
            val l = list
            when {
                error != null -> Text(error!!, color = Ink.accent, modifier = Modifier.padding(vertical = 24.dp))
                l == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Ink.accent) }
                else -> LazyColumn(Modifier.height(420.dp)) {
                    items(l.filter { query.isBlank() || it.name.contains(query, true) || it.id.contains(query, true) }, key = { it.id }) {
                        Row(Modifier.fillMaxWidth().clickable { onPick(it.id) }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(it.name, style = MaterialTheme.typography.bodyMedium, color = if (it.id == current) Ink.accent else Ink.text)
                                Text(it.id, style = MaterialTheme.typography.bodySmall, color = Ink.faint)
                            }
                            if (it.id == current) Icon(Icons.Rounded.Check, null, tint = Ink.accent)
                        }
                    }
                }
            }
        }
    }
}
