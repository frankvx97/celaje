package app.celaje

import android.graphics.Bitmap
import android.graphics.Color
import app.celaje.ai.Extra
import app.celaje.ai.Mark
import app.celaje.ai.ModelInfo
import app.celaje.ai.OpenRouter
import app.celaje.ai.Recommended
import app.celaje.ai.RegionEdit
import app.celaje.ai.Sketch
import app.celaje.data.json
import app.celaje.model.Pt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Las imágenes que acompañan a un pedido de IA y lo que se dibuja sobre ellas. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SketchTest {
    private fun gray(w: Int = 200, h: Int = 100) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
    private fun extra(r: Extra.Role) = Extra(gray(8, 8), r)

    @Test
    fun marksAreDrawnOnACopy() {
        val base = gray(1000, 500)
        val red = Sketch.COLORS.first()
        val out = Sketch.over(base, listOf(Mark(Mark.Tool.Arrow, red, listOf(Pt(0.1f, 0.5f), Pt(0.9f, 0.5f)))))
        assertEquals(red, out.getPixel(500, 250))
        assertEquals(Color.GRAY, out.getPixel(500, 50))
        assertEquals(Color.GRAY, base.getPixel(500, 250))
        assertSame(base, Sketch.over(base, emptyList()))
    }

    @Test
    fun arrowsKeepOnlyTheirEnds() {
        val m = Mark(Mark.Tool.Arrow, 0, listOf(Pt(0f, 0f)))
        assertFalse(m.valid)
        assertEquals(listOf(Pt(0f, 0f), Pt(0.5f, 0.5f)), m.to(Pt(0.2f, 0.2f)).to(Pt(0.5f, 0.5f)).pts)
        assertEquals(3, Mark(Mark.Tool.Pen, 0, listOf(Pt(0f, 0f))).to(Pt(0.2f, 0.2f)).to(Pt(0.5f, 0.5f)).pts.size)
    }

    @Test
    fun modelsReceiveTheImagesTheyCanTake() {
        val all = listOf(extra(Extra.Role.Reference), extra(Extra.Role.Original), extra(Extra.Role.Notes))
        fun model(refs: Int) = Recommended("a/b", "B", "A").apply { info = ModelInfo("a/b", "B", references = refs) }
        val zone = Bitmap.createBitmap(20, 10, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val frame = RegionEdit.frame(gray(), zone, model(4))
        assertEquals(2, frame.sent.size)
        assertEquals(listOf(Extra.Role.Notes, Extra.Role.Original), RegionEdit.fitting(model(4), frame, all).map { it.role })
        assertTrue(RegionEdit.fitting(model(1), frame, all).isEmpty())

        val sent = ArrayList<JsonObject>()
        val api = object : OpenRouter("x") {
            override fun request(path: String, body: JsonObject?): JsonObject {
                sent += body!!
                return json.parseToJsonElement(
                    if (path == "images") """{"data":[]}""" else """{"choices":[{"message":{"content":"{\"target\":\"sky\"}"}}]}""",
                ).jsonObject
            }
        }
        runCatching { api.editImage(model(4), "x", frame, RegionEdit.fitting(model(4), frame, all)) }
        assertEquals(4, sent[0]["input_references"]!!.jsonArray.size)
        api.locate("t", "", gray(), extras = all)
        val user = sent[1]["messages"]!!.jsonArray[1].jsonObject["content"]!!.jsonArray
        assertEquals(1 + 1 + all.size, user.size)
        assertTrue("hand-drawn" in user[0].toString())
    }

    @Test
    fun promptExplainsEachImageInOrder() {
        val frame = RegionEdit.frame(gray(), null, Recommended("a/b", "B", "A"))
        val p = RegionEdit.prompt("arregla el cielo", frame, extras = listOf(extra(Extra.Role.Notes), extra(Extra.Role.Reference)))
        assertTrue(p, "The second image is a view of the photo with notes" in p)
        assertTrue(p, "The third image is a reference" in p)
        assertTrue(p, "never reproduce them" in p)
        assertFalse("second image" in RegionEdit.prompt("arregla el cielo", frame))
    }
}
