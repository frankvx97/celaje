package app.celaje.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.celaje.BuildConfig
import app.celaje.CelajeApp
import app.celaje.ai.ModelInfo
import app.celaje.ai.OpenRouter
import app.celaje.data.ExportFormat
import app.celaje.data.ExportOptions
import app.celaje.data.Photos
import app.celaje.model.Param
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val SIZES = listOf("Original" to null, "4096 px" to 4096, "2048 px" to 2048, "1080 px" to 1080)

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
                    "Compartir foto",
                ),
            ) else m.message = "Guardada en Imágenes/${Photos.ALBUM}"
        }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.panel) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Exportar", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
            Section("Formato")
            ChipRow { ExportFormat.entries.forEach { f -> Chip(f.label, f == format) { format = f } } }
            Section("Tamaño del lado largo")
            ChipRow { SIZES.forEach { (n, s) -> Chip(n, s == size) { size = s } } }
            if (format == ExportFormat.Jpeg) {
                val p = remember { Param("export.quality", "Calidad", 60f, 100f, default = 95f) }
                ParamSlider(p, quality, {}, { quality = it }, {}, Modifier.padding(top = 8.dp))
            }
            Row(
                Modifier.fillMaxWidth().clickable { location = !location }.padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Incluir la ubicación", style = MaterialTheme.typography.bodyMedium)
                    Text("Guarda dónde se tomó la foto, si se conoce", style = MaterialTheme.typography.bodySmall, color = Ink.soft)
                }
                Switch(location, { location = it })
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                QuietButton("Compartir", Modifier.weight(1f), icon = Icons.Rounded.IosShare) { run(true) }
                PrimaryButton("Guardar", Modifier.weight(1f)) { run(false) }
            }
        }
    }
}

@Composable
fun NameDialog(title: String, label: String, action: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onClose, containerColor = Ink.raised,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { OutlinedTextField(text, { text = it.take(30) }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton({ onDone(text) }, enabled = text.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(onClose) { Text("Cancelar", color = Ink.soft) } },
    )
}

@Composable
fun ConfirmDialog(title: String, body: String, action: String, onClose: () -> Unit, onDone: () -> Unit) = AlertDialog(
    onClose, containerColor = Ink.raised,
    title = { Text(title, style = MaterialTheme.typography.titleMedium) },
    text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = Ink.soft) },
    confirmButton = { TextButton(onDone) { Text(action) } },
    dismissButton = { TextButton(onClose) { Text("Cancelar", color = Ink.soft) } },
)

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val settings = (LocalContext.current.applicationContext as CelajeApp).settings
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(settings.apiKey) }
    var key by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf(settings.imageModel) }
    var text by remember { mutableStateOf(settings.textModel) }
    var choosing by remember { mutableStateOf<Boolean?>(null) } // verdadero: imagen; falso: texto

    Column(Modifier.fillMaxSize().background(Ink.back).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", onClick = onBack)
            Text("Ajustes", style = MaterialTheme.typography.titleLarge, color = Ink.text, modifier = Modifier.padding(start = 6.dp))
        }
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("IA con OpenRouter", style = MaterialTheme.typography.titleMedium, color = Ink.text)
            Text(
                "Es opcional. Detectar el sujeto, el cielo y desenfocar el fondo funciona sin conexión y sin clave. " +
                    "Con OpenRouter también puedes pedir estilos y cambios con palabras.",
                style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
            )
            if (saved != null) Row(
                Modifier.fillMaxWidth().background(Ink.panel, RoundedCornerShape(16.dp)).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Check, null, tint = Ink.accent)
                Text("Clave guardada (termina en ${saved!!.takeLast(4)})", Modifier.weight(1f).padding(start = 10.dp), style = MaterialTheme.typography.bodyMedium, color = Ink.text)
                TextButton({ settings.apiKey = null; saved = null; status = null }) { Text("Quitar") }
            } else {
                OutlinedTextField(
                    key, { key = it; status = null }, Modifier.fillMaxWidth(), label = { Text("Clave de API") }, placeholder = { Text("sk-or-…") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(if (checking) "Comprobando…" else "Guardar", enabled = key.isNotBlank() && !checking) {
                        checking = true
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { OpenRouter(key.trim()).checkKey() } }
                                .onSuccess { settings.apiKey = key; saved = settings.apiKey; key = ""; status = null }
                                .onFailure { status = it.message }
                            checking = false
                        }
                    }
                    QuietButton("Crear una clave") { links.openUri("https://openrouter.ai/settings/keys") }
                }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ink.accent) }
            Text("La clave se guarda cifrada en este teléfono.", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
            ModelRow("Modelo para cambiar la foto", image, saved != null) { choosing = true }
            ModelRow("Modelo para ajustar el estilo", text, saved != null) { choosing = false }
            Spacer(Modifier.height(10.dp))
            DiagnosticsSection()
            Spacer(Modifier.height(10.dp))
            Text("Acerca de", style = MaterialTheme.typography.titleMedium, color = Ink.text)
            Text(
                "Celaje ${BuildConfig.VERSION_NAME}. Software libre con licencia MIT.\n\nUsa IS-Net para detectar sujetos y MiDaS para estimar " +
                    "profundidad, ONNX Runtime para ejecutarlos y la tipografía Manrope.",
                style = MaterialTheme.typography.bodyMedium, color = Ink.soft,
            )
        }
    }
    choosing?.let { forImage ->
        ModelSheet(saved.orEmpty(), forImage, if (forImage) image else text, { choosing = null }) {
            if (forImage) { settings.imageModel = it; image = it } else { settings.textModel = it; text = it }
            choosing = null
        }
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
private fun ModelSheet(key: String, forImage: Boolean, current: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    var list by remember { mutableStateOf<List<ModelInfo>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.IO) { OpenRouter(key).run { if (forImage) imageModels() else visionModels() } } }
            .onSuccess { list = it }.onFailure { error = it.message }
    }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.panel) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).imePadding()) {
            Text(if (forImage) "Modelos que editan fotos" else "Modelos que ven fotos", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp), label = { Text("Buscar") }, singleLine = true)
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
