package prueba

import android.graphics.Bitmap
import android.opengl.GLES30
import androidx.compose.ui.window.ComposeUIViewController
import app.celaje.model.*
import app.celaje.render.AiMaps
import app.celaje.render.Plane
import kotlinx.cinterop.*
import kotlinx.serialization.json.Json
import platform.Foundation.*
import platform.UIKit.*
import platform.posix.exit
import kotlin.math.abs
import kotlin.time.measureTimedValue

private val args get() = NSProcessInfo.processInfo.arguments.map { it.toString() }

fun main() = memScoped {
    val argv = arrayOf("Contraluz").map { it.cstr.ptr }.toCValues()
    autoreleasepool { UIApplicationMain(1, argv, null, NSStringFromClass(AppDelegate)) }
    Unit
}

class AppDelegate @OverrideInit constructor() : UIResponder(), UIApplicationDelegateProtocol {
    companion object : UIResponderMeta(), UIApplicationDelegateProtocolMeta

    private var ventana: UIWindow? = null
    override fun window() = ventana
    override fun setWindow(window: UIWindow?) { ventana = window }

    override fun application(application: UIApplication, didFinishLaunchingWithOptions: Map<Any?, *>?): Boolean {
        if ("medir" in args) {
            runCatching { medir() }.onFailure { anotar("FALLO ${it.stackTraceToString()}") }
            anotar("FIN")
            exit(0)
        }
        val motor = Motor("landscape.jpg", 900)
        lateinit var raiz: UIViewController
        fun hoja() {
            val c = ComposeUIViewController { Hoja() }
            c.sheetPresentationController?.apply {
                detents = listOf(UISheetPresentationControllerDetent.mediumDetent(), UISheetPresentationControllerDetent.largeDetent())
                prefersGrabberVisible = true
            }
            raiz.presentViewController(c, true, null)
        }
        raiz = ComposeUIViewController { Pantalla(motor, "aviso" in args, ::hoja) }
        ventana = UIWindow(frame = UIScreen.mainScreen.bounds).apply { rootViewController = raiz; makeKeyAndVisible() }
        if ("hoja" in args) NSTimer.scheduledTimerWithTimeInterval(2.0, false) { hoja() }
        return true
    }
}

private fun guardar(n: String, b: ByteArray) {
    val dir = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first().toString()
    b.usePinned { NSData.dataWithBytes(it.addressOf(0), b.size.toULong()) }.writeToFile("$dir/$n", true)
}

private val lineas = StringBuilder()

/** Deja cada resultado en disco apenas se obtiene. */
private fun anotar(t: String) {
    lineas.appendLine(t)
    guardar("resultado.txt", lineas.toString().encodeToByteArray())
}

private fun diferencia(a: Bitmap, b: Bitmap): Float {
    check(a.width == b.width && a.height == b.height) { "${a.width}x${a.height} y ${b.width}x${b.height}" }
    var s = 0L
    for (i in a.px.indices) for (k in intArrayOf(0, 8, 16)) s += abs((a.px[i] shr k and 255) - (b.px[i] shr k and 255))
    return s / (a.px.size * 3f)
}

/** Las mismas ediciones de RenderTest, para comparar con Android. */
private fun medir() {
    val (m, abrir) = measureTimedValue { Motor("cat.jpg", 1000) }
    anotar("abrir y analizar: ${abrir.inWholeMilliseconds} ms")
    anotar("GPU ${GLES30.text(GLES30.GL_RENDERER)} / ${GLES30.text(GLES30.GL_VERSION)}")
    anotar("foto ${m.foto.width}x${m.foto.height}")
    val lado = maxOf(m.foto.width, m.foto.height)
    val mapas = AiMaps(
        64, 64, Plane(64, 64, FloatArray(4096) { (it / 64) / 63f }), Plane(64, 64), Plane(64, 64), 1f,
    )
    val pruebas = listOf(
        "sin-cambios" to Edit(),
        "preset" to Presets.builtIn.first { it.id == "Atardecer/Celaje" }.applyTo(Edit(), 1f),
        "mascaras" to Edit(
            masks = listOf(
                Mask(1, MaskKind.Radial, "a", a = listOf(0.5f, 0.5f, 0.3f, 0.3f), b = listOf(0f, 0.5f, 0f, 0f), values = mapOf("exposure" to 1.5f)),
                Mask(2, MaskKind.Brush, "b", strokes = listOf(Stroke(listOf(Pt(0.1f, 0.1f), Pt(0.9f, 0.1f)), 0.05f, 0.5f)), values = mapOf("saturation" to -100f)),
            ),
        ),
        "desenfoque" to Edit().set(Params.lensBlur, 80f),
        "encuadre" to Edit(crop = Crop(0.25f, 0f, 0.75f, 1f, quarter = 1, angle = 6f)).set(Params.grain, 40f).set(Params.vignette, -40f),
    )
    for ((n, e) in pruebas) {
        if (n == "desenfoque") m.r.setAi(mapas)
        val vuelta = Json.decodeFromString<Edit>(Json.encodeToString(e))
        check(vuelta == e) { "la edición $n no sobrevive al guardado" }
        val (img, t) = measureTimedValue { m.ver(vuelta, lado) }
        guardar("$n.png", img.png())
        val d = if (img.width == m.foto.width && img.height == m.foto.height) diferencia(m.foto, img).toString() else "${img.width}x${img.height}"
        anotar("$n: diferencia con la original $d, ${t.inWholeMilliseconds} ms")
    }
}
