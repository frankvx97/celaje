package app.celaje

import app.celaje.ai.AiException
import app.celaje.ai.OpenRouter
import app.celaje.model.Crop
import app.celaje.model.Edit
import app.celaje.model.Params
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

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
    fun ratioIsTheClosestOne() {
        assertEquals("4:3", OpenRouter.nearestRatio(4000f / 3000))
        assertEquals("9:16", OpenRouter.nearestRatio(0.5f))
    }
}
