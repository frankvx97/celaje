package app.celaje

import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import app.celaje.model.MaskKind
import app.celaje.ui.ContraluzTheme
import app.celaje.ui.EditorModel
import app.celaje.ui.EditorScreen
import app.celaje.ui.GuideContent
import app.celaje.ui.GuidePage
import app.celaje.ui.MaskModule
import app.celaje.ui.SettingsScreen
import app.celaje.ui.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Recorre los paneles en inglés: nada debe quedar en español. Las capturas quedan en build/paneles con el prefijo en_. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-w384dp-h832dp-xhdpi", shadows = [FakeImageDecoder::class])
class EnglishTest {
    @get:Rule
    val ui = createAndroidComposeRule<ComponentActivity>()
    private val app = ApplicationProvider.getApplicationContext<ContraluzApp>()

    /** Textos en español que se escriben distinto en inglés. */
    private val spanish = readTexts("values").let { en -> readTexts("values-es").filter { (k, v) -> v !in en.values && '%' !in v && en[k] != v }.values.toSet() }

    private fun check(name: String) {
        ui.waitForIdle()
        val shown = ui.onAllNodes(SemanticsMatcher("todo") { true }, useUnmergedTree = true).fetchSemanticsNodes(atLeastOneRootRequired = true).flatMap { n ->
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }
        assertEquals(name, emptyList<String>(), shown.filter { it in spanish || it.any { c -> c in "áéíóúñ¿¡«»" } && it != "Español" })
        val v = ui.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { v.draw(Canvas(b)) }
        File("build/paneles").apply { mkdirs() }.resolve("en_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun editor(key: String?): EditorModel {
        FakeKeyStore.install()
        app.settings.apiKey = key
        val photo = File(app.filesDir, "foto.jpg")
        File("src/androidTest/assets/landscape.jpg").copyTo(photo, true)
        app.store.saveMaps(Uri.fromFile(photo), scene())
        val m = EditorModel(app)
        ui.setContent { ContraluzTheme { EditorScreen(m, {}, {}) } }
        ui.runOnUiThread { m.open(Uri.fromFile(photo)) }
        ui.waitUntil(8_000) { shadowOf(Looper.getMainLooper()).idle(); m.ready || m.message != null }
        assertTrue(m.message?.text, m.ready)
        return m
    }

    @Test
    fun everyToolIsInEnglish() {
        val m = editor("prueba")
        for (t in Tool.entries) {
            ui.runOnUiThread { m.selectTool(t) }
            check(t.name.lowercase())
            if (t.alone) ui.runOnUiThread { m.leaveTool() }
        }
        ui.runOnUiThread { m.selectTool(Tool.Masks); m.addMask(MaskKind.Linear) }
        for (s in MaskModule.entries) {
            ui.runOnUiThread { m.openModule(s) }
            check("mask_${s.name.lowercase()}")
        }
        ui.runOnUiThread { m.openModule(MaskModule.Shape); m.brushing = true }
        check("mask_brush")
        ui.runOnUiThread { m.leaveTool(); m.openHistory(true) }
        check("history")
    }

    @Test
    fun withoutAKeyTheAiPanelExplainsWhy() {
        val m = editor(null)
        ui.runOnUiThread { m.selectTool(Tool.Ai) }
        check("ai_locked")
        ui.onNodeWithText("See how").performClick()
        ui.runOnIdle { assertEquals(GuidePage.Key, app.guide) }
    }

    @Test
    fun theGuideGoesFromWhatIsFreeToTheKey() {
        var closed = false
        var key = false
        ui.setContent { ContraluzTheme { GuideContent(GuidePage.Free, false, { closed = true }) { key = true } } }
        ui.onNodeWithText("No account, no key").assertExists()
        check("guide_free")
        ui.onNodeWithText("Next").performClick()
        ui.onNodeWithContentDescription("Page 2 of 3").assertExists()
        check("guide_online")
        ui.onNodeWithText("Next").performClick()
        check("guide_key")
        ui.onNodeWithText("Add my key").performClick()
        ui.runOnIdle { assertTrue(key && !closed) }
    }

    @Test
    fun theGuideDoesNotAskForAKeyYouAlreadyHave() {
        var closed = false
        ui.setContent { ContraluzTheme { GuideContent(GuidePage.Key, true, { closed = true }) { error("Ya hay una clave") } } }
        ui.onNodeWithText("Add my key").assertDoesNotExist()
        ui.onNodeWithText("Done").performClick()
        ui.runOnIdle { assertTrue(closed) }
    }

    @Test
    fun addMyKeyLeavesTheFieldReady() {
        FakeKeyStore.install()
        app.settings.apiKey = null
        var ask by mutableStateOf(false)
        ui.setContent { ContraluzTheme { SettingsScreen(ask, { ask = false }) {} } }
        ui.onNodeWithText("View the guide").performScrollTo()
        ui.runOnIdle { ask = true }
        ui.onNodeWithText("API key").assertIsDisplayed().assertIsFocused()
        ui.runOnIdle { assertEquals(false, ask) }
    }

    @Test
    fun settingsChangeTheLanguageRightAway() {
        FakeKeyStore.install()
        app.settings.apiKey = null
        ui.setContent { ContraluzTheme { SettingsScreen {} } }
        check("settings")
        ui.onNodeWithText("Español").performScrollTo()
        check("settings_language")
        ui.onNodeWithText("Español").performClick()
        ui.onNodeWithText("Idioma").assertExists()
        ui.onNodeWithText("Same as phone").assertDoesNotExist()
    }
}
