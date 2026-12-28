package app.celaje

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.celaje.ai.AiException
import app.celaje.ai.OpenRouter
import app.celaje.data.json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

/** Recorre la app como lo haría una persona y guarda capturas de cada pantalla. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TourTest {
    @get:Rule
    val ui = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as ContraluzApp
    private val out = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }

    @Before
    fun gallery() {
        val r = app.contentResolver
        r.delete(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, null, null)
        for (n in listOf("cat", "landscape", "portrait")) {
            val u = r.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "$n.jpg")
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Viaje")
                },
            )!!
            r.openOutputStream(u)!!.use { o -> inst.context.assets.open("$n.jpg").use { it.copyTo(o) } }
            Thread.sleep(1100)
        }
    }

    private fun shot(n: String, wait: Long = 900) {
        ui.waitForIdle()
        Thread.sleep(wait)
        // Con la GPU por software el emulador a veces tarda en entregar la captura.
        repeat(6) {
            val b = inst.uiAutomation.takeScreenshot()
            if (b != null) {
                File(out, "$n.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) }
                return
            }
            Thread.sleep(2000)
        }
        android.util.Log.w("ContraluzTest", "Sin captura: $n")
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun tool(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    private fun drag(label: String, by: Float) = ui.onNodeWithContentDescription(label).performScrollTo().performTouchInput {
        swipe(center, Offset(center.x + width * by, center.y), 300)
    }

    /** Responde como OpenRouter sin usar la red: ubica el casco del retrato, encuentra una caja y pinta un disco en el centro de la imagen. */
    private class FakeOpenRouter : OpenRouter("prueba") {
        override fun request(path: String, body: JsonObject?): JsonObject = json.parseToJsonElement(
            when (path) {
                "images/models" -> """{"data":[]}"""
                "chat/completions" -> {
                    val target = if ("Select: " in body.toString())
                        """{\"target\":\"area\",\"items\":[{\"box\":[670,540,1000,995],\"inside\":[[850,800],[740,860]],\"outside\":[]}],\"label\":\"casco\"}"""
                    else """{\"target\":\"area\",\"boxes\":[[350,350,600,650]],\"label\":\"Agregar un globo\"}"""
                    """{"choices":[{"message":{"content":"$target"}}]}"""
                }
                else -> {
                    val model = body!!["model"].toString()
                    Thread.sleep(if ("google" in model) 1500 else 4000)
                    if ("microsoft" in model) throw AiException("El modelo rechazó este pedido por sus normas de contenido.")
                    val url = body["input_references"]!!.jsonArray[0].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
                    val raw = Base64.decode(url.substringAfter(','), Base64.DEFAULT)
                    val b = BitmapFactory.decodeByteArray(raw, 0, raw.size).copy(Bitmap.Config.ARGB_8888, true)
                    Canvas(b).drawCircle(b.width / 2f, b.height / 2f, b.width * 0.09f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if ("openai" in model) Color.BLUE else Color.RED })
                    val out = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                    """{"data":[{"b64_json":"${Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)}"}],"usage":{"cost":0.034}}"""
                }
            },
        ).jsonObject
    }

    /** Resta a la máscara abierta algo pedido con palabras y ajusta el pincel. */
    private fun combine() {
        tap("Restar")
        shot("12b_restar")
        ui.onNodeWithContentDescription("Qué seleccionar").performScrollTo().performTextInput("el casco")
        ui.onNodeWithContentDescription("Seleccionar").performClick()
        ui.waitUntilAtLeastOneExists(hasText("menos Casco"), 120_000)
        shot("12c_restada", 300)
        tap("Pincel")
        ui.onNodeWithContentDescription("Tamaño del pincel").performTouchInput { down(center); moveTo(Offset(center.x + width * 0.1f, center.y)); moveBy(Offset(width * 0.1f, 0f)) }
        ui.waitUntilAtLeastOneExists(hasContentDescription("Vista previa del pincel"), 10_000)
        shot("12d_pincel", 1500)
        ui.onNodeWithContentDescription("Tamaño del pincel").performTouchInput { up() }
        tap("Ajustes")
        tap("Sumar")
        shot("12e_sumar")
        ui.onNodeWithContentDescription("Cancelar").performClick()
    }

    private fun ai() {
        tool("IA")
        shot("17_ia")
        ui.onNodeWithContentDescription("Elegir modelos").performClick()
        ui.waitUntilAtLeastOneExists(hasText("Comparar varios"), 10_000)
        ui.onNodeWithContentDescription("Usar varios modelos").performClick()
        shot("17b_modelos", 2000)
        tap("Aplicar")
        ui.waitUntilDoesNotExist(hasText("Comparar varios"), 10_000)
        ui.onNodeWithContentDescription("Tu pedido").performTextInput("agrega un globo")
        tap("Crear")
        ui.waitUntilAtLeastOneExists(hasText("Comparar"), 90_000)
        ui.waitUntilAtLeastOneExists(hasText("Descartar"), 90_000)
        shot("17c_resultados", 2500)
        tap("Comparar")
        shot("17d_comparar", 2000)
        ui.onAllNodesWithContentDescription("Resultado de GPT Image 2.6").onLast().performClick()
        shot("17e_elegido", 2500)
        // El resultado se puede refinar: ver su máscara y cambiar de dónde parte.
        tap("Refinar")
        ui.waitUntilAtLeastOneExists(hasText("Empezar desde"), 10_000)
        ui.onNodeWithText("Ver máscara").performScrollTo().performClick()
        shot("17e2_mascara", 2500)
        // El análisis de la capa nueva ocupa todos los núcleos del emulador.
        ui.waitUntilDoesNotExist(hasText("Detectando sujeto y profundidad…"), 120_000)
        ui.onNodeWithText("Todo").performScrollTo().performClick()
        ui.waitUntilAtLeastOneExists(hasText("Todo") and isSelected(), 60_000)
        // El análisis pudo empezar después del toque.
        ui.waitUntilDoesNotExist(hasText("Detectando sujeto y profundidad…"), 120_000)
        shot("17e3_mascara_todo", 6000)
        ui.onNodeWithText("Lo que cambió").performScrollTo().performClick()
        ui.waitUntilAtLeastOneExists(hasText("Lo que cambió") and isSelected(), 60_000)
        ui.onNodeWithText("Listo").performScrollTo().performClick()
        ui.waitUntilAtLeastOneExists(hasText("Agregar un globo"), 10_000)
        shot("17f_capa", 2500)
        // El lápiz empieza a pintar sin elegir nada antes.
        val photo = ui.onNodeWithContentDescription("Foto en edición").fetchSemanticsNode().boundsInWindow
        stylus(photo.left + photo.width * 0.3f, photo.top + photo.height * 0.35f, photo.width * 0.3f)
        shot("17g_lapiz", 1500)
        ui.onNodeWithText("Deshacer trazo").performScrollTo().assertExists()
        ui.onNodeWithText("Automática").performScrollTo().performClick()
    }

    private fun stylus(x: Float, y: Float, length: Float) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, px: Float, t: Long) {
            val p = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
            val c = MotionEvent.PointerCoords().apply { this.x = px; this.y = y; pressure = 0.6f; size = 0.1f }
            val e = MotionEvent.obtain(start, start + t, action, 1, arrayOf(p), arrayOf(c), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0)
            inst.sendPointerSync(e)
            e.recycle()
        }
        send(MotionEvent.ACTION_DOWN, x, 0)
        for (i in 1..12) send(MotionEvent.ACTION_MOVE, x + length * i / 12, i * 16L)
        send(MotionEvent.ACTION_UP, x + length, 210)
    }

    @Test
    fun tour() {
        app.openRouter = { FakeOpenRouter() }
        app.settings.apiKey = "prueba"
        app.updates.fetch = { null }
        app.updates.check(force = true)
        ActivityScenario.launch(MainActivity::class.java)
        ui.waitUntilAtLeastOneExists(hasContentDescription("Foto"), 15_000)
        shot("01_galeria", 2500)
        ui.onAllNodesWithContentDescription("Foto")[0].performClick()
        ui.waitUntilAtLeastOneExists(hasText("Exposición"), 30_000)
        shot("02_editor", 3000)
        tap("Auto")
        shot("03_auto")
        drag("Exposición", 0.1f)
        drag("Sombras", 0.2f)
        shot("04_luz")
        tap("Curvas")
        ui.onNodeWithContentDescription("Curva de tono").performTouchInput {
            swipe(Offset(width * 0.3f, height * 0.7f), Offset(width * 0.3f, height * 0.8f), 300)
        }
        shot("05_curvas")
        tool("Color")
        tap("Mezclador")
        shot("06_mezclador")
        tap("Gradación")
        ui.onNodeWithContentDescription("Rueda de color").performTouchInput { swipe(center, Offset(center.x - 60f, center.y + 40f), 300) }
        shot("07_gradacion")
        tool("Presets")
        shot("08_presets", 9000)
        tap("Atardecer")
        tap("Arrebol")
        shot("09_preset")
        tool("Fondo")
        ui.waitUntilDoesNotExist(hasText("Detectando sujeto y profundidad…"), 120_000)
        drag("Desenfoque del fondo", 0.6f)
        shot("10_fondo", 3000)
        tool("Máscaras")
        shot("11_mascaras")
        tap("Sujeto")
        shot("12_sujeto", 700)
        combine()
        drag("Exposición", 0.1f)
        tap("Listo")
        ui.onNodeWithText("menos Casco").assertExists()
        ui.onNodeWithText("Radial").performScrollTo().performClick()
        shot("13_radial", 2500)
        tap("Listo")
        tool("Encuadre")
        drag("Enderezar", 0.12f)
        shot("14_encuadre")
        tap("4:5")
        shot("15_proporcion")
        tool("Corregir")
        ui.onNodeWithContentDescription("Foto en edición").performTouchInput { down(Offset(width * 0.75f, height * 0.4f)); up() }
        shot("16_corregir")
        ai()
        tap("Exportar")
        shot("18_exportar")
        tap("Guardar")
        ui.waitUntilAtLeastOneExists(hasText("Guardada en Imágenes/Contraluz"), 180_000)
        shot("19_guardada", 100)
        ui.onNodeWithContentDescription("Volver").performClick()
        ui.waitUntilAtLeastOneExists(hasText("Editadas"), 30_000)
        shot("20_galeria_editada", 2000)
        ui.onAllNodesWithContentDescription("Foto")[1].performTouchInput { longClick() }
        shot("21_seleccion")
        ui.onNodeWithContentDescription("Cancelar selección").performClick()
        ui.onNodeWithContentDescription("Ajustes").performClick()
        shot("22_ajustes")
        ui.onNodeWithText("Buscar actualizaciones").performScrollTo()
        shot("22b_actualizaciones")
        ui.onNodeWithContentDescription("Volver").performClick()
        update()
    }

    /** Aparece una versión nueva: aviso en la galería y detalle con sus novedades. */
    private fun update() {
        app.updates.fetch = {
            """{"tag_name":"v99.0.0","html_url":"https://github.com/a/b/releases/tag/v99.0.0","body":"- Pinceles más rápidos\n- Máscaras que se combinan",
                "assets":[{"name":"contraluz.apk","size":181000000,"browser_download_url":"https://github.com/a/b/releases/download/v99.0.0/contraluz.apk"}]}"""
        }
        app.updates.check(force = true)
        ui.waitUntilAtLeastOneExists(hasText("Contraluz 99.0.0 está lista"), 10_000)
        shot("23_aviso")
        tap("Contraluz 99.0.0 está lista")
        ui.waitUntilAtLeastOneExists(hasText("Descarga de 181 MB", substring = true), 10_000)
        shot("23b_novedades", 1500)
    }
}
