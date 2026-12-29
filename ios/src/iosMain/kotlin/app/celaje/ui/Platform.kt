package app.celaje.ui

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.ComposeUIViewController
import app.celaje.R
import app.celaje.Texts
import app.celaje.data.Photos
import app.celaje.render.PhotoView
import app.celaje.str
import java.io.File
import kotlin.math.min
import kotlinx.cinterop.CValue
import kotlinx.cinterop.convert
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGPoint
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSAttributedString
import platform.Foundation.NSCalendar
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSItemProvider
import platform.Foundation.NSLocale
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Photos.PHAccessLevelReadWrite
import platform.Photos.PHAuthorizationStatusNotDetermined
import platform.Photos.PHPhotoLibrary
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerConfigurationSelectionOrdered
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.*
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.NSObject
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_group_create
import platform.darwin.dispatch_group_enter
import platform.darwin.dispatch_group_leave
import platform.darwin.dispatch_group_notify
import platform.darwin.dispatch_time

// Lo que cada sistema hace a su manera, aquí con los controles propios de iOS. Android tiene las mismas funciones en
// app/src/android/kotlin/app/celaje/ui/Platform.kt.

private fun Color.ui() = UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble())
private fun main(work: () -> Unit) = dispatch_async(dispatch_get_main_queue(), work)
private fun later(ms: Long, work: () -> Unit) = dispatch_after(dispatch_time(DISPATCH_TIME_NOW, ms * 1_000_000), dispatch_get_main_queue(), work)

/** Abre y cierra pantallas de iOS. El sistema ignora las que se piden durante la animación de otra, así que se espera. */
private object Stage {
    /** La pantalla que está encima de todas, o null si hay una a medio abrir o cerrar. */
    private fun top(): UIViewController? {
        val scenes = UIApplication.sharedApplication.connectedScenes.mapNotNull { it as? UIWindowScene }
        var c = scenes.firstNotNullOfOrNull { it.keyWindow?.rootViewController } ?: return null
        while (true) {
            if (c.isBeingPresented() || c.isBeingDismissed()) return null
            c = c.presentedViewController ?: return c
        }
    }

    fun open(vc: UIViewController, wanted: () -> Boolean = { true }, tries: Int = 100) {
        if (!wanted()) return
        val on = top()
        if (on != null) on.presentViewController(vc, true, null) else if (tries > 0) later(40) { open(vc, wanted, tries - 1) }
    }

    fun close(vc: UIViewController, tries: Int = 100) {
        if (vc.isBeingPresented()) return later(40) { if (tries > 0) close(vc, tries - 1) }
        if (vc.isBeingDismissed()) return
        vc.presentingViewController?.dismissViewControllerAnimated(true, null)
    }
}

/** Mantiene abierta la pantalla que arma [make] mientras esté en la composición. */
@Composable
private fun Presented(make: () -> UIViewController) = DisposableEffect(Unit) {
    var wanted = true
    val vc = make()
    Stage.open(vc, { wanted })
    onDispose {
        wanted = false
        Stage.close(vc)
    }
}

/** Avisa cuando la persona cierra una hoja deslizándola. */
private class Dismissed(private val gone: () -> Unit) : NSObject(), UISheetPresentationControllerDelegateProtocol {
    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) = gone()
}

@OptIn(ExperimentalComposeUiApi::class)
private fun screen(context: Context, content: @Composable () -> Unit) = ComposeUIViewController({
    opaque = false
    onFocusBehavior = OnFocusBehavior.DoNothing
}) {
    CompositionLocalProvider(LocalContext provides context) {
        ContraluzTheme { CompositionLocalProvider(LocalContentColor provides Ink.text, content = content) }
    }
}.apply { overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark }

/** Hoja que sube desde abajo, tan alta como su contenido. Se cierra deslizándola. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Sheet(onClose: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val close by rememberUpdatedState(onClose)
    val body by rememberUpdatedState(content)
    val delegate = remember { Dismissed { close() } }
    Presented {
        var tall = 320.0
        var most = 700.0
        lateinit var vc: UIViewController
        vc = screen(context) {
            Box(
                // El contenido se mide con todo el alto posible, no con el que la hoja tiene ahora: de ahí sale cuánto debe medir.
                // Con fondo propio: desde iOS 26 la hoja es de vidrio y lo que hay detrás no deja leer los controles tenues.
                Modifier.fillMaxWidth().background(Ink.panel).layout { m, c ->
                    val p = m.measure(c.copy(minHeight = 0, maxHeight = most.dp.roundToPx()))
                    val h = p.height.toDp().value.toDouble()
                    if (h != tall) {
                        tall = h
                        main { vc.sheetPresentationController?.let { s -> s.animateChanges { s.invalidateDetents() } } }
                    }
                    layout(p.width, c.maxHeight) { p.place(0, 0) }
                }.consumeWindowInsets(WindowInsets.systemBars),
            ) { Column(Modifier.padding(top = 24.dp)) { body() } }
        }
        vc.view.backgroundColor = Ink.panel.ui()
        vc.sheetPresentationController?.apply {
            detents = listOf(
                UISheetPresentationControllerDetent.customDetentWithIdentifier("contenido") { c ->
                    most = c?.maximumDetentValue ?: most
                    // Debajo, iOS agrega el espacio de la barra de inicio, que ya hace de margen.
                    min(if (vc.view.window?.safeAreaInsets?.useContents { bottom > 0 } == true) tall - 16 else tall, most)
                },
            )
            prefersGrabberVisible = true
            preferredCornerRadius = 22.0
            this.delegate = delegate
        }
        vc
    }
}

/** Pantalla que cubre todo, por encima de la que está abierta. */
@Composable
fun FullScreen(onClose: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val close by rememberUpdatedState(onClose)
    val body by rememberUpdatedState(content)
    Presented {
        screen(context) {
            androidx.activity.compose.BackHandler { close() }
            body()
        }.apply {
            view.backgroundColor = Ink.back.ui()
            modalPresentationStyle = UIModalPresentationOverFullScreen
            modalPresentationCapturesStatusBarAppearance = true
        }
    }
}

private fun alert(title: String, body: String?, style: UIAlertControllerStyle = UIAlertControllerStyleAlert) =
    UIAlertController.alertControllerWithTitle(title, body, style).apply {
        overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
        view.tintColor = Ink.accent.ui()
    }

@Composable
fun NameDialog(title: String, label: String, action: String, onClose: () -> Unit, initial: String = "", onDone: (String) -> Unit) {
    val close by rememberUpdatedState(onClose)
    val done by rememberUpdatedState(onDone)
    Presented {
        alert(title, null).apply {
            lateinit var field: UITextField
            val ok = UIAlertAction.actionWithTitle(action, UIAlertActionStyleDefault) { done(field.text.orEmpty()) }
            addTextFieldWithConfigurationHandler {
                field = it!!
                field.text = initial
                field.placeholder = label
                field.clearButtonMode = UITextFieldViewMode.UITextFieldViewModeWhileEditing
                field.autocapitalizationType = UITextAutocapitalizationType.UITextAutocapitalizationTypeSentences
                field.addAction(UIAction.actionWithHandler {
                    if (field.text.orEmpty().length > NAME_LIMIT) field.text = field.text.orEmpty().take(NAME_LIMIT)
                    ok.enabled = field.text.orEmpty().isNotBlank()
                }, UIControlEventEditingChanged)
            }
            ok.enabled = initial.isNotBlank()
            addAction(UIAlertAction.actionWithTitle(str(R.string.cancel), UIAlertActionStyleCancel) { close() })
            addAction(ok)
            preferredAction = ok
        }
    }
}

/** Pide confirmar. [destructive] es para lo que borra algo. */
@Composable
fun ConfirmDialog(title: String, body: String, action: String, onClose: () -> Unit, destructive: Boolean = false, onDone: () -> Unit) {
    val close by rememberUpdatedState(onClose)
    val done by rememberUpdatedState(onDone)
    Presented {
        alert(title, body).apply {
            addAction(UIAlertAction.actionWithTitle(str(R.string.cancel), UIAlertActionStyleCancel) { close() })
            addAction(UIAlertAction.actionWithTitle(action, if (destructive) UIAlertActionStyleDestructive else UIAlertActionStyleDefault) { done() })
        }
    }
}

/** Botón invisible del que sale el menú de iOS. No recibe toques: esos son para lo que está debajo. */
private class MenuAnchor : UIButton(CGRectZero.readValue()) {
    override fun pointInside(point: CValue<CGPoint>, withEvent: UIEvent?) = false
}

/** El símbolo de Apple que corresponde a cada icono de los menús. */
private fun symbol(i: ImageVector?) = when (i?.name?.substringAfterLast('.')) {
    "PhotoLibrary" -> "photo.on.rectangle"
    "Draw" -> "scribble"
    "Photo" -> "photo"
    else -> null
}?.let { UIImage.systemImageNamed(it) }

/** Menú junto a lo que lo abrió: va dentro de la misma caja. */
@Composable
fun Menu(open: Boolean, onClose: () -> Unit, options: List<MenuOption>) {
    val host = LocalUIViewController.current
    val density = LocalDensity.current.density
    val close by rememberUpdatedState(onClose)
    val all by rememberUpdatedState(options)
    val place = remember { arrayOf(Rect.Zero) }
    Spacer(Modifier.size(0.dp).onGloballyPositioned { c -> c.parentLayoutCoordinates?.let { place[0] = it.boundsInWindow() } })
    val button = remember { MenuAnchor() }
    DisposableEffect(Unit) { onDispose { button.removeFromSuperview() } }
    if (open) LaunchedEffect(Unit) {
        val r = place[0]
        button.setFrame(CGRectMake(r.left / density.toDouble(), r.top / density.toDouble(), r.width / density.toDouble(), r.height / density.toDouble()))
        if (button.respondsToSelector(NSSelectorFromString("performPrimaryAction"))) {
            button.overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
            button.setMenu(UIMenu.menuWithTitle("", all.map { o ->
                UIAction.actionWithTitle(o.text, symbol(o.icon), null) { o.onClick() }.apply {
                    o.note?.let { setSubtitle(it) }
                    if (!o.enabled) attributes = attributes or UIMenuElementAttributesDisabled
                    if (o.destructive) attributes = attributes or UIMenuElementAttributesDestructive
                }
            }))
            button.showsMenuAsPrimaryAction = true
            host.view.addSubview(button)
            button.performPrimaryAction()
        } else Stage.open(
            // Antes de iOS 17.4 un menú no se puede abrir desde el código.
            UIAlertController.alertControllerWithTitle(null, null, UIAlertControllerStyleActionSheet).apply {
                overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
                all.forEach { o ->
                    addAction(UIAlertAction.actionWithTitle(o.text, if (o.destructive) UIAlertActionStyleDestructive else UIAlertActionStyleDefault) { o.onClick() }.apply { enabled = o.enabled })
                }
                addAction(UIAlertAction.actionWithTitle(str(R.string.cancel), UIAlertActionStyleCancel, null))
            },
        )
        // iOS se encarga del resto: el menú sigue abierto hasta que se elige algo o se toca fuera.
        close()
    }
}

/** Campo de texto de una línea, con el teclado, la selección y el autocompletado de iOS. */
@Composable
fun Field(value: String, label: String, modifier: Modifier = Modifier, placeholder: String? = null, secret: Boolean = false, onChange: (String) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val focus = remember { FocusRequester() }
    val field = remember {
        UITextField(CGRectZero.readValue()).apply {
            overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
            backgroundColor = Ink.raised.ui()
            layer.cornerRadius = 11.0
            textColor = Ink.text.ui()
            tintColor = Ink.accent.ui()
            font = UIFont.systemFontOfSize(17.0)
            leftView = UIView(CGRectMake(0.0, 0.0, 12.0, 1.0))
            leftViewMode = UITextFieldViewMode.UITextFieldViewModeAlways
            clearButtonMode = UITextFieldViewMode.UITextFieldViewModeWhileEditing
            autocorrectionType = UITextAutocorrectionType.UITextAutocorrectionTypeNo
            autocapitalizationType = UITextAutocapitalizationType.UITextAutocapitalizationTypeNone
            returnKeyType = UIReturnKeyType.UIReturnKeyDone
            accessibilityLabel = label
            if (secret) {
                secureTextEntry = true
                textContentType = UITextContentTypePassword
            }
            addAction(UIAction.actionWithHandler { change(text.orEmpty()) }, UIControlEventEditingChanged)
            addAction(UIAction.actionWithHandler { focus.requestFocus() }, UIControlEventEditingDidBegin)
            // Con una acción aquí, iOS cierra el teclado al tocar la tecla de terminar.
            addAction(UIAction.actionWithHandler { }, UIControlEventEditingDidEndOnExit)
        }
    }
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        if (placeholder != null) Text(label, style = MaterialTheme.typography.labelMedium, color = Ink.soft)
        UIKitView(
            { field }, Modifier.fillMaxWidth().height(44.dp).focusRequester(focus)
                .onFocusChanged { if (it.isFocused) field.becomeFirstResponder() else field.resignFirstResponder() }.focusable(),
            update = {
                if (it.text != value) it.text = value
                it.placeholder = placeholder ?: label
            },
            properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true),
        )
    }
}

/** Interruptor de encendido y apagado. */
@Composable
fun Toggle(on: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val now by rememberUpdatedState(on)
    UIKitView(
        {
            UISwitch(CGRectZero.readValue()).apply {
                overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
                onTintColor = Ink.accent.ui()
                addAction(UIAction.actionWithHandler {
                    change(isOn())
                    // Se mueve solo al tocarlo: si el cambio no se pudo hacer, vuelve a su lugar.
                    later(300) { if (isOn() != now) setOn(now, true) }
                }, UIControlEventValueChanged)
            }
        },
        modifier.size(SWITCH.first, SWITCH.second),
        update = { if (it.isOn() != on) it.setOn(on, true) },
        properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true),
    )
}

/** El tamaño del interruptor cambia entre versiones de iOS, y desde la 26 dibuja más ancho de lo que dice intrinsicContentSize. */
private val SWITCH by lazy { UISwitch(CGRectZero.readValue()).frame.useContents { size.width.dp to size.height.dp } }

/** Dónde aparece el aviso breve: arriba, como los de iOS. */
fun BoxScope.toastPlace(@Suppress("UNUSED_PARAMETER") above: Dp): Modifier = Modifier.align(Alignment.TopCenter)

/** El aviso entra desde el borde en el que aparece. */
const val TOAST_FROM_TOP = true

/** El aviso también se siente en la mano. */
@Composable
fun toastSignal(): (Tone) -> Unit {
    val g = remember { UINotificationFeedbackGenerator() }
    return { t ->
        when (t) {
            Tone.Success -> g.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeSuccess)
            Tone.Warning -> g.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeWarning)
            Tone.Error -> g.notificationOccurred(UINotificationFeedbackType.UINotificationFeedbackTypeError)
            Tone.Info -> Unit
        }
    }
}

/** Recibe lo elegido en el selector de fotos y lo copia a archivos de paso. */
private class Picked(private val dir: File, private val done: (List<Uri>) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        if (didFinishPicking.isEmpty()) return
        dir.deleteRecursively()
        dir.mkdirs()
        val files = arrayOfNulls<File>(didFinishPicking.size)
        val all = dispatch_group_create()
        didFinishPicking.forEachIndexed { i, r ->
            val p: NSItemProvider = (r as PHPickerResult).itemProvider
            dispatch_group_enter(all)
            p.loadFileRepresentationForTypeIdentifier("public.image") { url, _ ->
                // El archivo desaparece al salir de aquí.
                val from = url?.path?.let(::File)
                if (from != null) runCatching {
                    val to = File(dir, "$i.${from.extension}")
                    from.copyTo(to)
                    files[i] = to
                }
                dispatch_group_leave(all)
            }
        }
        // La que no se pudo leer (por ejemplo, sin conexión y guardada en iCloud) pasa igual: al abrirla sale el error.
        dispatch_group_notify(all, dispatch_get_main_queue()) { done(files.mapIndexed { i, f -> Uri.fromFile(f ?: File(dir, "$i.falta")) }) }
    }
}

@Composable
private fun rememberPicker(max: Int, onPick: (List<Uri>) -> Unit): () -> Unit {
    val context = LocalContext.current
    val pick by rememberUpdatedState(onPick)
    val delegate = remember { Picked(File(context.cacheDir, "elegidas$max")) { if (it.isNotEmpty()) pick(it) } }
    return {
        val c = PHPickerConfiguration().apply {
            filter = PHPickerFilter.imagesFilter
            selectionLimit = max.convert()
            if (max > 1) selection = PHPickerConfigurationSelectionOrdered
            preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
        }
        Stage.open(PHPickerViewController(c).apply {
            this.delegate = delegate
            overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
        })
    }
}

/** Elegir una foto con el selector del sistema, que no necesita permiso. */
@Composable
fun rememberPhotoPicker(onPick: (Uri) -> Unit): () -> Unit = rememberPicker(1) { onPick(it.first()) }

/** Elegir hasta [max] fotos. */
@Composable
fun rememberPhotosPicker(max: Int, onPick: (List<Uri>) -> Unit): () -> Unit = rememberPicker(max, onPick)

/** Hay permiso para ver al menos parte de la fototeca. */
fun galleryAllowed(@Suppress("UNUSED_PARAMETER") context: Context) = Photos.allowed

/** Abre la página de Contraluz en Ajustes: iOS pregunta una sola vez y después solo se cambia ahí. */
private fun openSettings() {
    NSURL.URLWithString(UIApplicationOpenSettingsURLString)?.let { UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any?>(), null) }
}

/** Pide permiso para ver la fototeca; [onAnswer] corre con cualquier respuesta. */
@Composable
fun rememberGalleryAsk(onAnswer: () -> Unit): () -> Unit {
    val answer by rememberUpdatedState(onAnswer)
    return {
        if (PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite) == PHAuthorizationStatusNotDetermined)
            PHPhotoLibrary.requestAuthorizationForAccessLevel(PHAccessLevelReadWrite) { main { answer() } }
        else openSettings()
    }
}

/** Pide permiso para avisar. */
@Composable
fun rememberNoticeAsk(onAnswer: () -> Unit): (() -> Unit)? {
    val answer by rememberUpdatedState(onAnswer)
    return {
        UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(UNAuthorizationOptionAlert or UNAuthorizationOptionSound) { _, _ -> main { answer() } }
    }
}

fun sharePhoto(context: Context, photo: Uri, mime: String) =
    Stage.open(UIActivityViewController(listOf(NSURL.fileURLWithPath(Photos.file(context, photo, mime).real)), null))

fun shareText(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") subject: String, text: String) =
    Stage.open(UIActivityViewController(listOf(text), null))

/** Lo que falta por hacer después de cambiar el idioma: nada, los textos a la vista se vuelven a escribir solos. */
@Composable
fun rememberLanguageRefresh(): () -> Unit = {}

/** La hora si fue hoy; si no, el día. */
fun moment(@Suppress("UNUSED_PARAMETER") context: Context, at: Long): String {
    val d = NSDate.dateWithTimeIntervalSince1970(at / 1000.0)
    return NSDateFormatter().apply {
        locale = NSLocale(Texts.locale.id)
        setLocalizedDateFormatFromTemplate(if (NSCalendar.currentCalendar.isDateInToday(d)) "jmm" else "dMMM")
    }.stringFromDate(d)
}

/** El lápiz de Apple solo funciona en el iPad. */
fun hasPressurePen() = false

/** El lienzo de Compose como el que usan los dibujos sobre imágenes. */
fun Canvas.system(): android.graphics.Canvas = android.graphics.Canvas(nativeCanvas)

/** Pone en pantalla la vista donde se dibuja la foto. */
@Composable
fun PhotoSurface(modifier: Modifier, create: (Context) -> PhotoView, update: (PhotoView) -> Unit) {
    val context = LocalContext.current
    val photo = remember { create(context) }
    UIKitView(
        { photo.view }, modifier, update = { update(photo) }, onRelease = { photo.release() },
        properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false),
    )
}
