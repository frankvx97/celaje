package app.celaje

import android.app.NotificationManager
import android.app.job.JobScheduler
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
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertNotNull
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

    /** El recorrido busca los controles en español, sea cual sea el idioma del emulador. */
    @Before
    fun spanish() {
        Texts.language = "es"
        app.settings.guideSeen = true
    }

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

    private fun press(description: String) = ui.onNodeWithContentDescription(description).performClick()

    private fun drag(label: String, by: Float) = ui.onNodeWithContentDescription(label).performScrollTo().performTouchInput {
        swipe(center, Offset(center.x + width * by, center.y), 300)
    }

    /** Responde como OpenRouter sin usar la red: ubica el casco del retrato, encuentra una caja y pinta un disco en el centro de la imagen. */
    private class FakeOpenRouter : OpenRouter("prueba") {
        override fun request(path: String, body: JsonObject?): JsonObject = json.parseToJsonElement(
            when (path) {
                "images/models" -> json.encodeToString(
                    JsonObject.serializer(),
                    buildJsonObject {
                        putJsonArray("data") {
                            // FLUX se queda con pocas para ver el aviso de que no caben todas.
                            for (id in listOf("google/gemini-nano-banana-3", "openai/gpt-image-2.6-sunburst", "microsoft/mai-image-2.7")) addJsonObject {
                                put("id", id)
                                putJsonObject("supported_parameters") { putJsonObject("input_references") { put("max", 14) } }
                            }
                        }
                    },
                )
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
        tap("Forma")
        tap("Restar")
        shot("12b_restar")
        ui.onNodeWithContentDescription("Qué seleccionar").performTextInput("el casco")
        ui.onNodeWithContentDescription("Seleccionar").performClick()
        ui.waitUntilAtLeastOneExists(hasText("menos Casco"), 120_000)
        shot("12c_restada", 300)
        tap("Pincel")
        ui.onNodeWithContentDescription("Tamaño del pincel").performTouchInput { down(center); moveTo(Offset(center.x + width * 0.1f, center.y)); moveBy(Offset(width * 0.1f, 0f)) }
        ui.waitUntilAtLeastOneExists(hasContentDescription("Vista previa del pincel"), 10_000)
        shot("12d_pincel", 1500)
        ui.onNodeWithContentDescription("Tamaño del pincel").performTouchInput { up() }
        tap("Pincel")
        tap("Sumar")
        shot("12e_sumar")
        ui.onNodeWithContentDescription("Cancelar").performClick()
    }

    /** Los pasos dados, un punto con nombre y la vuelta a él. */
    private fun history() {
        press("Historial")
        shot("16b_historial", 2500)
        tap("Guardar punto")
        shot("16c_nombre")
        tap("Guardar")
        ui.waitUntilAtLeastOneExists(hasText("Punto «Versión 1» guardado"), 10_000)
        shot("16d_punto")
        tap("Cambios")
        ui.onNodeWithContentDescription("Deshacer").performClick()
        shot("16e_paso_anterior", 1500)
        ui.onNodeWithText("Puntos guardados · 1").performClick()
        press("Punto Versión 1")
        ui.waitUntilAtLeastOneExists(hasText("La foto volvió a «Versión 1»"), 10_000)
        press("Cerrar historial")
    }

    /** Adjunta la original y un dibujo hecho sobre la foto. */
    private fun attach() {
        press("Adjuntar imágenes o dibujar")
        shot("17h_adjuntar")
        tap("La foto original")
        ui.waitUntilAtLeastOneExists(hasContentDescription("Original: dibujar encima"), 20_000)
        press("Adjuntar imágenes o dibujar")
        tap("Dibujar sobre la foto")
        ui.waitUntilAtLeastOneExists(hasContentDescription("Lienzo para dibujar"), 20_000)
        val canvas = ui.onNodeWithContentDescription("Lienzo para dibujar")
        tap("Flecha")
        canvas.performTouchInput { swipe(Offset(width * 0.2f, height * 0.6f), Offset(width * 0.45f, height * 0.5f), 300) }
        tap("Círculo")
        press("Amarillo")
        canvas.performTouchInput { swipe(Offset(width * 0.45f, height * 0.4f), Offset(width * 0.7f, height * 0.55f), 300) }
        shot("17i_boceto")
        tap("Listo")
        ui.waitUntilAtLeastOneExists(hasContentDescription("Boceto: dibujar encima"), 10_000)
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
        shot("17b2_escribiendo", 1500)
        attach()
        shot("17b3_pedido", 1500)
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
        ui.waitUntilAtLeastOneExists(hasText("Partir de"), 10_000)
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
        press("Listo")
        ui.onNodeWithText("Capas · 1").performScrollTo().performClick()
        ui.waitUntilAtLeastOneExists(hasText("Agregar un globo"), 10_000)
        shot("17f_capa", 2500)
        // El lápiz empieza a pintar sin elegir nada antes.
        val photo = ui.onNodeWithContentDescription("Foto en edición").fetchSemanticsNode().boundsInWindow
        stylus(photo.left + photo.width * 0.3f, photo.top + photo.height * 0.35f, photo.width * 0.3f)
        shot("17g_lapiz", 1500)
        press("Deshacer trazo")
        press("Listo")
        press("Cerrar IA")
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
        tool("Desenfoque")
        ui.waitUntilDoesNotExist(hasText("Detectando sujeto y profundidad…"), 120_000)
        drag("Cantidad de desenfoque", 0.6f)
        shot("10_desenfoque", 3000)
        tap("Burbuja")
        ui.onNodeWithContentDescription("Zona nítida").performTouchInput { swipe(Offset(width * 0.95f, height * 0.4f), Offset(width * 0.6f, height * 0.4f), 300) }
        shot("10b_zona", 3000)
        tool("Máscaras")
        shot("11_mascaras")
        tap("Sujeto")
        shot("12_sujeto", 700)
        combine()
        ui.onNodeWithText("menos Casco").assertExists()
        tap("Luz")
        drag("Exposición", 0.1f)
        tap("Color")
        drag("Temperatura", 0.2f)
        drag("Tono", 0.15f)
        shot("12f_color", 1500)
        ui.onNodeWithContentDescription("Colorear").performScrollTo()
        shot("12g_tinte")
        press("Listo")
        press("Nueva máscara")
        tap("Radial")
        shot("13_radial", 2500)
        press("Listo")
        shot("13b_tira", 2500)
        press("Cerrar máscaras")
        tool("Encuadre")
        drag("Enderezar", 0.12f)
        shot("14_encuadre")
        tap("4:5")
        shot("15_proporcion")
        tool("Corregir")
        ui.onNodeWithContentDescription("Foto en edición").performTouchInput { down(Offset(width * 0.75f, height * 0.4f)); up() }
        shot("16_corregir")
        history()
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
        guideAndLanguage()
        ui.onNodeWithContentDescription("Volver").performClick()
        update()
    }

    /** La guía de principio a fin y el cambio de idioma, que vuelve a abrir la pantalla. */
    private fun guideAndLanguage() {
        ui.onNodeWithText("Ver la guía").performScrollTo().performClick()
        ui.waitUntilAtLeastOneExists(hasText("Sin cuenta ni clave"), 10_000)
        shot("22c_guia")
        tap("Siguiente")
        ui.waitUntilAtLeastOneExists(hasContentDescription("Página 2 de 3"), 10_000)
        shot("22d_guia_ia")
        tap("Siguiente")
        // Ya hay una clave guardada: la guía no vuelve a pedirla.
        ui.waitUntilAtLeastOneExists(hasText("Listo"), 10_000)
        shot("22e_guia_clave")
        tap("Listo")
        ui.onNodeWithText("English").performScrollTo().performClick()
        ui.waitUntilAtLeastOneExists(hasText("Same as phone"), 15_000)
        shot("22f_ingles", 2500)
        ui.onNodeWithText("Español").performScrollTo().performClick()
        ui.waitUntilAtLeastOneExists(hasText("El del teléfono"), 15_000)
        shot("22g_espanol", 2500)
    }

    /** Aparece una versión nueva: aviso en la galería y detalle con sus novedades. */
    private fun update() {
        fun publish(version: String) {
            app.updates.fetch = {
                """{"tag_name":"v$version","html_url":"https://github.com/a/b/releases/tag/v$version","body":"- Pinceles más rápidos\n- Máscaras que se combinan",
                    "assets":[{"name":"contraluz.apk","size":181000000}]}"""
            }
        }
        publish("99.0.0")
        app.updates.check(force = true)
        ui.waitUntilAtLeastOneExists(hasText("Contraluz 99.0.0 está lista"), 10_000)
        shot("23_aviso")
        // Salió otra versión después de mostrar el aviso: al abrirlo ya aparece esa.
        publish("99.1.0")
        tap("Contraluz 99.0.0 está lista")
        ui.waitUntilAtLeastOneExists(hasText("Contraluz 99.1.0"), 10_000)
        ui.onNodeWithText("Descarga de 181 MB", substring = true).assertExists()
        shot("23b_novedades", 1500)
        // Activa el aviso con la programación real de Android y fuerza la búsqueda diaria.
        tap("Avisarme de versiones nuevas")
        ui.waitUntil(10_000) { app.updates.notices }
        app.getSystemService(JobScheduler::class.java).let { assertNotNull(it.getPendingJob(1)) }
        inst.uiAutomation.executeShellCommand("cmd jobscheduler run -f ${app.packageName} 1").close()
        ui.waitUntil(30_000) { app.getSystemService(NotificationManager::class.java).activeNotifications.isNotEmpty() }
        shot("23c_aviso_activado")
    }
}
