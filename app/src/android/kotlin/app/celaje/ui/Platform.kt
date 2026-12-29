package app.celaje.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import app.celaje.R
import app.celaje.render.PhotoView
import app.celaje.str

// Lo que cada sistema hace a su manera: hojas, diálogos, menús, campos, avisos y permisos. iOS tiene su propia
// versión de este archivo, con las mismas funciones, en ios/src/iosMain/kotlin/app/celaje/ui/Platform.kt.

/** Hoja que sube desde abajo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(true), containerColor = Ink.panel) { content() }

/** Pantalla que cubre todo, por encima de la que está abierta. */
@Composable
fun FullScreen(onClose: () -> Unit, content: @Composable () -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { content() }

@Composable
fun NameDialog(title: String, label: String, action: String, onClose: () -> Unit, initial: String = "", onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onClose, containerColor = Ink.raised,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { OutlinedTextField(text, { text = it.take(NAME_LIMIT) }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton({ onDone(text) }, enabled = text.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(onClose) { Text(str(R.string.cancel), color = Ink.soft) } },
    )
}

/** Pide confirmar. [destructive] es para lo que borra algo. */
@Composable
fun ConfirmDialog(title: String, body: String, action: String, onClose: () -> Unit, destructive: Boolean = false, onDone: () -> Unit) = AlertDialog(
    onClose, containerColor = Ink.raised,
    title = { Text(title, style = MaterialTheme.typography.titleMedium) },
    text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = Ink.soft) },
    confirmButton = { TextButton(onDone) { Text(action) } },
    dismissButton = { TextButton(onClose) { Text(str(R.string.cancel), color = Ink.soft) } },
)

/** Menú junto a lo que lo abrió: va dentro de la misma caja. */
@Composable
fun Menu(open: Boolean, onClose: () -> Unit, options: List<MenuOption>) = DropdownMenu(open, onClose, containerColor = Ink.raised) {
    options.forEach { o ->
        DropdownMenuItem(
            {
                if (o.note == null) Text(o.text, style = MaterialTheme.typography.bodyMedium)
                else Column {
                    Text(o.text, style = MaterialTheme.typography.bodyMedium, color = Ink.text)
                    Text(o.note, style = MaterialTheme.typography.bodySmall, color = Ink.soft)
                }
            },
            { onClose(); o.onClick() }, enabled = o.enabled,
            leadingIcon = o.icon?.let { { Icon(it, null, tint = Ink.accent) } },
            contentPadding = PaddingValues(horizontal = if (o.note == null) 12.dp else 16.dp, vertical = if (o.note == null) 0.dp else 8.dp),
        )
    }
}

/** Campo de texto de una línea. */
@Composable
fun Field(value: String, label: String, modifier: Modifier = Modifier, placeholder: String? = null, secret: Boolean = false, onChange: (String) -> Unit) =
    OutlinedTextField(
        value, onChange, modifier, label = { Text(label) }, placeholder = placeholder?.let { { Text(it) } }, singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = keyboard(secret = secret),
    )

/** Teclado para un campo; con [secret], el de contraseñas. */
fun keyboard(action: ImeAction = ImeAction.Default, secret: Boolean = false) =
    KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Unspecified, imeAction = action)

/** Interruptor de encendido y apagado. */
@Composable
fun Toggle(on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) = Switch(on, onChange, modifier)

/** Dónde aparece el aviso breve: abajo, [above] por encima del borde. */
fun BoxScope.toastPlace(above: Dp): Modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = above)

/** El aviso entra desde el borde en el que aparece. */
const val TOAST_FROM_TOP = false

/** Señal que acompaña al aviso; en Android basta con verlo. */
@Composable
fun toastSignal(): (Tone) -> Unit = {}

/** Elegir una foto con el selector del sistema, que no necesita permiso. */
@Composable
fun rememberPhotoPicker(onPick: (Uri) -> Unit): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) onPick(it) }
    return { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

/** Elegir hasta [max] fotos. [max] no puede cambiar mientras esté en pantalla. */
@Composable
fun rememberPhotosPicker(max: Int, onPick: (List<Uri>) -> Unit): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(max)) { if (it.isNotEmpty()) onPick(it) }
    return { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

private val GALLERY = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        Manifest.permission.ACCESS_MEDIA_LOCATION,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.ACCESS_MEDIA_LOCATION)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
}

/** Hay permiso para ver al menos parte de la galería. */
fun galleryAllowed(context: Context) = GALLERY.any {
    it != Manifest.permission.ACCESS_MEDIA_LOCATION && ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
}

/** Pide permiso para ver la galería; [onAnswer] corre con cualquier respuesta. */
@Composable
fun rememberGalleryAsk(onAnswer: () -> Unit): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onAnswer() }
    return { ask.launch(GALLERY) }
}

/** Pide permiso para avisar. Null si este teléfono no lo pregunta. */
@Composable
fun rememberNoticeAsk(onAnswer: () -> Unit): (() -> Unit)? {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAnswer() }
    return if (Build.VERSION.SDK_INT >= 33) ({ ask.launch(Manifest.permission.POST_NOTIFICATIONS) }) else null
}

fun sharePhoto(context: Context, photo: Uri, mime: String) = context.startActivity(
    Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, photo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        str(R.string.share_photo),
    ),
)

fun shareText(context: Context, subject: String, text: String) = context.startActivity(
    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, subject), null),
)

/** Lo que falta por hacer después de cambiar el idioma. Desde Android 13 el sistema vuelve a abrir la pantalla por su cuenta. */
@Composable
fun rememberLanguageRefresh(): () -> Unit {
    val activity: Activity? = LocalActivity.current
    return { if (Build.VERSION.SDK_INT < 33) activity?.recreate() }
}

/** La hora si fue hoy; si no, el día. */
fun moment(context: Context, at: Long): String =
    DateUtils.formatDateTime(context, at, if (DateUtils.isToday(at)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL)

/** Hay un lápiz que mide cuánto se presiona. */
fun hasPressurePen() = InputDevice.getDeviceIds().any { id ->
    // Muchas pantallas declaran el dedo y el lápiz como una sola fuente combinada.
    InputDevice.getDevice(id)?.motionRanges?.any { it.axis == MotionEvent.AXIS_PRESSURE && it.isFromSource(InputDevice.SOURCE_STYLUS) } == true
}

/** El lienzo de Compose como el que usan los dibujos sobre imágenes. */
fun Canvas.system(): android.graphics.Canvas = nativeCanvas

/** Pone en pantalla la vista donde se dibuja la foto. */
@Composable
fun PhotoSurface(modifier: Modifier, create: (Context) -> PhotoView, update: (PhotoView) -> Unit) = AndroidView(create, modifier, update = update)
