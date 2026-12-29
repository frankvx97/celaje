package app.celaje

import app.celaje.data.json
import app.celaje.model.Changes
import app.celaje.model.Crop
import app.celaje.model.Edit
import app.celaje.model.Layer
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.Params
import app.celaje.model.Step
import app.celaje.model.Timeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TimelineTest {
    private fun step(n: Int) = Step(n.toLong(), "paso $n", n.toLong(), Edit().set(Params.exposure, n / 100f))
    private fun line(n: Int) = (0 until n).fold(Timeline()) { t, i -> t.push(step(i)) }

    @Test
    fun aNewChangeDropsWhatWasUndone() {
        val t = line(4).move(1).push(step(9))
        assertEquals(listOf(0L, 1L, 9L), t.steps.map { it.id })
        assertEquals(2, t.now)
        assertTrue(t.canUndo)
        assertFalse(t.canRedo)
    }

    @Test
    fun movingStaysInside() {
        assertEquals(0, line(3).move(-1).now)
        assertEquals(2, line(3).move(9).now)
        assertEquals(0, Timeline().move(5).now)
    }

    @Test
    fun longHistoriesKeepTheNewestAndTheCurrentStep() {
        val t = line(Timeline.MAX_STEPS + 5)
        assertEquals(Timeline.MAX_STEPS, t.steps.size)
        assertEquals(5L, t.steps.first().id)
        assertEquals(t.current, t.trimmed().current)
        for (at in listOf(0, 3, 70, 99)) {
            val m = t.move(at)
            assertEquals(m.current, m.trimmed().current)
            assertEquals(Timeline.SAVED_STEPS, m.trimmed().steps.size)
        }
    }

    @Test
    fun pointsSurviveNewChanges() {
        val p = Step(77, "Versión 1", 0, Edit().set(Params.contrast, 10f))
        val t = line(2).keep(p).push(step(5)).rename(77, "La buena")
        assertEquals("La buena", t.points.single().label)
        assertTrue(p.edit in t.edits)
        assertTrue(t.forget(77).points.isEmpty())
        assertEquals(t, json.decodeFromString(Timeline.serializer(), json.encodeToString(Timeline.serializer(), t)))
    }

    @Test
    fun changesAreNamedInWords() {
        val e = Edit()
        assertEquals("Contraste +20", Changes.describe(e, e.set(Params.contrast, 20f)))
        assertEquals("2 ajustes", Changes.describe(e, e.set(Params.contrast, 20f).set(Params.shadows, 5f)))
        assertEquals("Enderezar", Changes.describe(e, e.copy(crop = Crop(angle = 2f))))
        assertEquals("Contraste 0", Changes.describe(e.set(Params.contrast, 20f), e))
        val k = Mask(1, MaskKind.Subject, "Sujeto")
        val with = e.copy(masks = listOf(k))
        assertEquals("Máscara: Sujeto", Changes.describe(e, with))
        assertEquals("Sujeto: ocultar", Changes.describe(with, with.copy(masks = listOf(k.copy(visible = false)))))
        assertEquals("Sujeto: contraste +15", Changes.describe(with, with.copy(masks = listOf(k.copy(values = mapOf(Params.contrast.key to 15f))))))
        val l = Layer(1, "Globo", "modelo", "a", "b", 0f, 0f, 1f, 1f)
        assertEquals("IA: Globo", Changes.describe(e, e.copy(layers = listOf(l))))
        assertEquals("Globo: opacidad 50", Changes.describe(e.copy(layers = listOf(l)), e.copy(layers = listOf(l.copy(opacity = 0.5f)))))
    }
}
