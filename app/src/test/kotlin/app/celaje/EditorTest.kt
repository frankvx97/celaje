package app.celaje

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.Params
import app.celaje.render.AiMaps
import app.celaje.render.AreaCodec
import app.celaje.render.Plane
import app.celaje.ui.ContraluzTheme
import app.celaje.ui.EditorModel
import app.celaje.ui.EditorScreen
import app.celaje.ui.Tool
import app.celaje.ui.failure
import app.celaje.ui.success
import app.celaje.ui.warning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Los paneles del editor con su modelo real, sin emulador. La foto sale vacía porque aquí no hay OpenGL;
 * las capturas quedan en build/paneles para revisar el aspecto.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w384dp-h832dp-xhdpi", shadows = [FakeImageDecoder::class])
class EditorTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<ContraluzApp>()
    private lateinit var m: EditorModel

    @Before
    fun open() {
        FakeKeyStore.install()
        app.settings.apiKey = "prueba"
        // Aquí no corren los modelos: la escena ya viene analizada.
        app.store.saveMaps(Uri.fromFile(File(app.filesDir, "foto.jpg")), scene())
        val photo = File(app.filesDir, "foto.jpg")
        File("src/androidTest/assets/landscape.jpg").copyTo(photo, true)
        m = EditorModel(app)
        ui.setContent { ContraluzTheme { EditorScreen(m, {}, {}) } }
        ui.runOnUiThread { m.open(Uri.fromFile(photo)) }
        // El modelo trabaja en otros hilos y vuelve al principal, que aquí solo avanza cuando se le pide.
        ui.waitUntil(8_000) { shadowOf(Looper.getMainLooper()).idle(); m.ready || m.message != null }
        assertTrue(m.message?.text, m.ready)
    }

    /** Una persona cerca, a la izquierda, delante de un fondo que se aleja hacia arriba. */
    private fun scene(): AiMaps {
        val w = 80
        val h = 60
        val person = Plane(w, h, FloatArray(w * h) { if (it % w in 20..35 && it / w > 15) 1f else 0f })
        val depth = Plane(w, h, FloatArray(w * h) { if (person.d[it] > 0f) 0.8f else 0.5f * (it / w) / h })
        return AiMaps(w, h, depth, person, Plane(w, h))
    }

    private fun shot(name: String) {
        ui.waitForIdle()
        val v = ui.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { v.draw(Canvas(b)) }
        File("build/paneles").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun press(description: String) = ui.onNodeWithContentDescription(description).performClick()
    private fun photoHeight() = ui.onNodeWithContentDescription("Foto en edición").fetchSemanticsNode().size.height
    private fun rootHeight() = ui.onRoot().fetchSemanticsNode().size.height

    @Test
    fun historyGoesBackAndPointsSurvive() {
        ui.runOnUiThread {
            m.apply(m.edit.set(Params.contrast, 20f))
            m.apply(m.edit.set(Params.exposure, 1f))
        }
        press("Historial")
        ui.onNodeWithText("Exposición +1.00").assertExists()
        shot("historial")
        // El cuadro para ponerle nombre lo recorre TourTest: aquí los diálogos con texto no llegan a reposo.
        ui.runOnUiThread { m.savePoint("Versión 1") }
        ui.onNodeWithText("Puntos guardados · 1").performClick()
        ui.onNodeWithText("Versión 1").assertExists()
        shot("historial_puntos")
        tap("Cambios")
        press("Paso 1: Original")
        ui.runOnIdle { assertTrue(m.edit.isIdentity) }
        // Un cambio nuevo descarta los pasos siguientes, pero no el punto guardado.
        ui.runOnUiThread { m.apply(m.edit.set(Params.shadows, 30f)) }
        ui.onNodeWithText("Puntos guardados · 1").performClick()
        press("Punto Versión 1")
        ui.runOnIdle { assertEquals(20f, m.edit[Params.contrast], 0f) }
        // Con el historial abierto, tocar la foto no la edita.
        ui.runOnUiThread { m.openHistory(false); m.selectTool(Tool.Heal); m.openHistory(true) }
        val steps = m.timeline.steps.size
        ui.onNodeWithContentDescription("Foto en edición").performTouchInput { down(center); up() }
        ui.runOnIdle { assertEquals(steps, m.timeline.steps.size) }
        press("Cerrar historial")
        ui.onNodeWithText("Historial").assertDoesNotExist()
    }

    @Test
    fun masksHaveTheirOwnModules() {
        ui.runOnUiThread { m.selectTool(Tool.Masks) }
        shot("mascaras_nueva")
        ui.onNodeWithText("Curvas").assertDoesNotExist()
        tap("Radial")
        shot("mascara_luz")
        tap("Color")
        shot("mascara_color")
        ui.onNodeWithContentDescription("Tono").performScrollTo().performTouchInput { swipe(center, Offset(center.x + width * 0.2f, center.y), 200) }
        ui.runOnIdle { assertTrue(m.mask!!.values.getValue(Params.localHue.key) > 0f) }
        ui.onNodeWithContentDescription("Colorear").performScrollTo()
        shot("mascara_tinte")
        tap("Forma")
        shot("mascara_forma")
        press("Opciones de la máscara")
        tap("Duplicar")
        ui.runOnIdle { assertEquals(2, m.edit.masks.size) }
        press("Listo")
        shot("mascaras_lista")
        assertTrue(photoHeight() > rootHeight() * 0.7f)
        press("Recoger las máscaras")
        shot("mascaras_recogidas")
        press("Ver las máscaras, 2")
        press("Nueva máscara")
        ui.onNodeWithText("Pincel").assertExists()
        press("Cancelar")
        press("Cerrar máscaras")
        ui.onNodeWithText("Exposición").assertExists()
    }

    @Test
    fun detectedMasksCanBeRefinedAndPaintedSoftly() {
        val disc = AreaCodec.encode(Plane(64, 64, FloatArray(64 * 64) { if (it % 64 in 16..47 && it / 64 in 16..47) 1f else 0f }))
        ui.runOnUiThread { m.selectTool(Tool.Masks); m.duplicateMask(Mask(1, MaskKind.Prompt, "Casa", area = disc)) }
        tap("Forma")
        ui.onNodeWithContentDescription("Expandir o contraer").performScrollTo().performTouchInput { swipe(center, Offset(center.x + width * 0.2f, center.y), 200) }
        ui.runOnIdle { assertTrue(m.mask!!.grow > 0f); assertFalse(m.refining) }
        ui.onNodeWithContentDescription("Suavizar el borde").performScrollTo().performTouchInput { swipe(center, Offset(center.x + width * 0.2f, center.y), 200) }
        ui.runOnIdle { assertTrue(m.mask!!.smooth > 0f) }
        shot("mascara_borde")
        assertTrue(photoHeight() > rootHeight() * 0.4f)
        // Volver a entrar deja el panel arriba, donde está el pincel.
        tap("Luz")
        tap("Forma")
        tap("Pincel")
        shot("mascara_pincel")
        ui.onNodeWithContentDescription("Opacidad").performTouchInput { swipe(center, Offset(center.x - width * 0.2f, center.y), 200) }
        ui.runOnIdle { assertTrue(m.brushOpacity < 1f) }
        assertTrue(photoHeight() > rootHeight() * 0.4f)
        // Un toque y un arrastre con lápiz guardan la opacidad y el grosor; con el dedo, el grosor es parejo.
        ui.runOnUiThread {
            m.strokeStart(Offset(200f, 200f), 0.1f); m.strokeMove(Offset(260f, 200f), 0.8f); m.strokeEnd()
            m.strokeStart(Offset(200f, 300f)); m.strokeMove(Offset(260f, 300f)); m.strokeEnd()
        }
        ui.runOnIdle {
            val (pen, finger) = m.mask!!.strokes
            assertEquals(pen.pts.size, pen.press.size)
            assertTrue(pen.press[1] > pen.press[0])
            assertEquals(m.brushOpacity, pen.opacity, 0f)
            assertTrue(finger.press.isEmpty())
        }
    }

    @Test
    fun aiAsksInItsOwnPanel() {
        ui.runOnUiThread { m.selectTool(Tool.Ai) }
        ui.onNodeWithText("Encuadre").assertDoesNotExist()
        shot("ia")
        ui.onNodeWithContentDescription("Tu pedido").performTextInput(
            "Reemplaza el cielo quemado por el de la imagen de referencia, con la misma luz de la tarde, y quita los cables que cruzan " +
                "la montaña de la derecha. No cambies nada de las personas ni de la casa, y conserva la niebla que hay entre los árboles " +
                "del fondo porque le da profundidad a la foto. Que se vea natural y sin bordes.",
        )
        press("Adjuntar imágenes o dibujar")
        tap("La foto original")
        ui.waitUntilAtLeastOneExists(hasContentDescription("Original: dibujar encima"), 10_000)
        shot("ia_referencias")
        assertTrue(photoHeight() > rootHeight() * 0.4f)
        press("Original: dibujar encima")
        tap("Flecha")
        // La foto ocupa todo el ancho del lienzo y queda centrada a lo alto.
        val box = ui.onNodeWithContentDescription("Lienzo para dibujar").fetchSemanticsNode().size
        val tall = box.width * m.srcSize.second / m.srcSize.first.toFloat()
        val first = 0.5f + 0.1f * box.height / tall
        ui.onNodeWithContentDescription("Lienzo para dibujar").performTouchInput { swipe(Offset(width * 0.2f, height * 0.6f), Offset(width * 0.6f, height * 0.45f), 200) }
        tap("Círculo")
        ui.onNodeWithContentDescription("Lienzo para dibujar").performTouchInput { swipe(Offset(width * 0.6f, height * 0.4f), Offset(width * 0.8f, height * 0.5f), 200) }
        shot("ia_boceto")
        tap("Listo")
        ui.runOnIdle {
            val (arrow, circle) = m.studio.attachments.single().marks
            // La marca queda donde se puso el dedo: el lienzo no cambia de tamaño al empezar.
            assertEquals(arrow.pts[1].x, circle.pts[0].x, 0.02f)
            assertEquals(0.2f, arrow.pts[0].x, 0.02f)
            assertEquals(first, arrow.pts[0].y, 0.02f)
        }
        ui.onNodeWithText("Pintar").performScrollTo().performClick()
        shot("ia_pintar")
        press("Listo")
        press("Quitar original")
        tap("Estilo")
        shot("ia_estilo")
        press("Cerrar IA")
        ui.onNodeWithText("Exposición").assertExists()
    }

    @Test
    fun blurFollowsTheSubjectOrTheZoneYouPick() {
        ui.runOnUiThread { m.selectTool(Tool.Blur) }
        ui.onNodeWithText("Cerca").assertIsDisplayed()
        ui.onNodeWithContentDescription("Cantidad de desenfoque").performTouchInput { swipe(center, Offset(center.x + width * 0.3f, center.y), 200) }
        tap("Aro")
        shot("desenfoque")
        ui.runOnIdle {
            assertTrue(m.edit[Params.lensBlur] > 20f)
            assertEquals("Lente: Aro", m.timeline.current!!.label)
            assertTrue(0.8f in m.focusZone && 0.4f !in m.focusZone)
        }
        // El borde de la derecha es el lejano: hacia afuera entra más fondo.
        ui.onNodeWithContentDescription("Zona nítida").performTouchInput {
            val edge = 28.dp.toPx() + (1f - m.focusZone.start) * (width - 56.dp.toPx())
            swipe(Offset(edge, centerY), Offset(edge + width * 0.25f, centerY), 200)
        }
        shot("desenfoque_zona")
        ui.runOnIdle { assertTrue("${m.focusZone}", 0.8f in m.focusZone && 0.55f in m.focusZone && m.edit[Params.focus] >= 0f) }
        // Tocar el fondo lo enfoca y deja al sujeto fuera de la zona.
        tap("Elegir punto")
        ui.onNodeWithContentDescription("Foto en edición").performTouchInput { down(center); up() }
        ui.runOnIdle { assertTrue("${m.focusZone}", 0.8f !in m.focusZone) }
        shot("desenfoque_punto")
        tap("Sujeto")
        ui.runOnIdle { assertTrue(0.8f in m.focusZone && m.edit[Params.focus] < 0f) }
    }

    @Test
    fun noticesSayWhatKindTheyAre() {
        for ((name, t) in listOf("exito" to success("Punto «Versión 1» guardado"), "aviso" to warning("Puedes usar hasta 8 máscaras por foto"), "error" to failure("No hay conexión con OpenRouter. Revisa tu internet."))) {
            ui.runOnUiThread { m.message = t }
            ui.onNodeWithContentDescription(t.tone.label).assertExists()
            shot("mensaje_$name")
            press("Cerrar aviso")
            ui.waitUntilDoesNotExist(hasText(t.text), 5_000)
        }
    }
}
