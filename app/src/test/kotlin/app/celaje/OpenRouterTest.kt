package app.celaje

import app.celaje.ai.AiException
import app.celaje.ai.ModelInfo
import app.celaje.ai.OpenRouter
import app.celaje.ai.Recommended
import app.celaje.ai.Target
import app.celaje.data.json
import app.celaje.model.Crop
import app.celaje.model.Edit
import app.celaje.model.Params
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OpenRouterTest {
    @Test
    fun suggestionIsClampedAndFiltered() {
        val e = OpenRouter.parseSuggestion(
            "```json\n{\"exposure\": 9, \"temp\": 12, \"distort\": 50, \"inventado\": 1}\n```", Edit(crop = Crop(angle = 3f)),
        )
        assertEquals(5f, e[Params.exposure], 0f)
        assertEquals(12f, e[Params.temp], 0f)
        assertEquals(0f, e[Params.distort], 0f)
        assertEquals(3f, e.crop.angle, 0f)
    }

    @Test
    fun wrappedSuggestionIsAccepted() =
        assertEquals(-20f, OpenRouter.parseSuggestion("{\"ajustes\":{\"highlights\":-20}}", Edit())[Params.highlights], 0f)

    @Test
    fun nonsenseIsRejected() {
        assertThrows(AiException::class.java) { OpenRouter.parseSuggestion("no puedo ayudar", Edit()) }
    }

    @Test
    fun targetBoxesAreNormalized() {
        val t = OpenRouter.parseTarget("```json\n{\"target\":\"area\",\"boxes\":[[100,200,300,1200],[5,5,5,5]],\"label\":\"Quitar poste\"}\n```")
        assertEquals(Target.Kind.Area, t.kind)
        assertEquals(listOf(Target.Box(0.2f, 0.1f, 1f, 0.3f)), t.boxes)
        assertEquals("Quitar poste", t.label)
        assertEquals(false, t.keepSubject || t.light)
        assertEquals(true, OpenRouter.parseTarget("{\"target\":\"sky\",\"relight\":true}").light)
        assertEquals(true, OpenRouter.parseTarget("{\"target\":\"area\",\"boxes\":[[0,0,430,735]],\"keep_subject\":true}").keepSubject)
        assertEquals(Target.Kind.Sky, OpenRouter.parseTarget("{\"target\":\"sky\",\"boxes\":[]}").kind)
        assertThrows(AiException::class.java) { OpenRouter.parseTarget("{\"target\":\"area\",\"boxes\":[]}") }
    }

    @Test
    fun onlyEditingModelsAreListed() {
        fun read(s: String) = OpenRouter.imageModel(json.parseToJsonElement(s).jsonObject)
        val m = read("{\"id\":\"a/b\",\"name\":\"A: B\",\"supported_parameters\":{\"aspect_ratio\":{\"values\":[\"1:1\",\"auto\"]},\"input_references\":{\"max\":1}}}")!!
        assertEquals(listOf("1:1"), m.ratios)
        assertEquals(1, m.references)
        assertNull(read("{\"id\":\"a/c\",\"supported_parameters\":{\"input_references\":{\"max\":0}}}"))
        assertNull(read("{\"id\":\"a/d\",\"supported_parameters\":{\"output_format\":{\"values\":[\"svg\"]},\"input_references\":{\"max\":1}}}"))
    }

    @Test
    fun resolutionMatchesTheZone() {
        val m = Recommended("a/b", "B").apply { info = ModelInfo(id, name, resolutions = listOf("1K", "2K", "4K")) }
        assertEquals("1K", OpenRouter.resolution(m, 900))
        assertEquals("2K", OpenRouter.resolution(m, 1536))
        assertNull(OpenRouter.resolution(Recommended("a/c", "C"), 900))
    }
}
