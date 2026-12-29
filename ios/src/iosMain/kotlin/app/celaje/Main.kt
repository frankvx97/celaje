package app.celaje

import ai.onnxruntime.OrtBridge
import ai.onnxruntime.OrtEnvironment
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.ComposeUIViewController
import app.celaje.data.Notices
import app.celaje.ui.ContraluzRoot
import java.io.File
import platform.Foundation.NSURL
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController

/** Lo que la app de Xcode (ios/Contraluz) usa de este código. Todo se llama desde el hilo de la interfaz. */
object Main {
    private val app = ContraluzApp()
    private var incoming by mutableStateOf<Uri?>(null)

    /** Arranca la app. [ort] es ONNX Runtime. */
    fun start(ort: OrtBridge) {
        OrtEnvironment.bridge = ort
        Notices.register { app.updates }
        app.onCreate()
        Trial.prepare(app)
    }

    /** La pantalla de la app. */
    fun screen(): UIViewController = ComposeUIViewController {
        CompositionLocalProvider(LocalContext provides app) { ContraluzRoot(incoming) { incoming = null } }
    }.apply { overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark }

    /** Abre una foto que llega de otra app. */
    fun open(url: NSURL) {
        val path = url.path ?: return
        // El permiso para leerla dura solo mientras se atiende: se copia aquí mismo.
        val scoped = url.startAccessingSecurityScopedResource()
        try {
            val copy = File(app.cacheDir, "recibida." + File(path).extension)
            File(path).copyTo(copy)
            // iOS deja en Inbox una copia que nadie más borra.
            if ("/Documents/Inbox/" in path) File(path).delete()
            incoming = Uri.fromFile(copy).buildUpon().fragment(System.nanoTime().toString()).build()
        } catch (e: java.io.IOException) {
            android.util.Log.w("Contraluz", "Foto recibida", e)
        } finally {
            if (scoped) url.stopAccessingSecurityScopedResource()
        }
    }

    /** Se tocó el aviso de una versión nueva. */
    fun showUpdate() = app.updates.run { showing = available != null }

    /** La app vuelve a verse: el idioma del teléfono pudo cambiar. */
    fun refresh() = Texts.refresh()
}
