package app.celaje

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Recorre la app como lo haría una persona y guarda capturas de cada pantalla. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TourTest {
    @get:Rule
    val ui = createEmptyComposeRule()
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as CelajeApp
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
        android.util.Log.w("CelajeTest", "Sin captura: $n")
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun tool(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()

    private fun drag(label: String, by: Float) = ui.onNodeWithContentDescription(label).performScrollTo().performTouchInput {
        swipe(center, Offset(center.x + width * by, center.y), 300)
    }

    @Test
    fun tour() {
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
        tap("Celaje")
        shot("09_preset")
        tool("Fondo")
        ui.waitUntilDoesNotExist(hasText("Detectando sujeto y profundidad…"), 120_000)
        drag("Desenfoque del fondo", 0.6f)
        shot("10_fondo", 3000)
        tool("Máscaras")
        shot("11_mascaras")
        tap("Sujeto")
        shot("12_sujeto", 700)
        drag("Exposición", 0.1f)
        tap("Listo")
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
        tool("IA")
        shot("17_ia")
        tap("Exportar")
        shot("18_exportar")
        tap("Guardar")
        ui.waitUntilAtLeastOneExists(hasText("Guardada en Imágenes/Celaje"), 180_000)
        shot("19_guardada", 100)
        ui.onNodeWithContentDescription("Volver").performClick()
        ui.waitUntilAtLeastOneExists(hasText("Editadas"), 30_000)
        shot("20_galeria_editada", 2000)
        ui.onAllNodesWithContentDescription("Foto")[1].performTouchInput { longClick() }
        shot("21_seleccion")
        ui.onNodeWithContentDescription("Cancelar selección").performClick()
        ui.onNodeWithContentDescription("Ajustes").performClick()
        shot("22_ajustes")
    }
}
