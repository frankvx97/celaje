package app.celaje.render

import app.celaje.model.Edit
import app.celaje.model.Params
import kotlin.math.log2

/** Ajuste automático sin conexión, a partir del histograma de la foto. */
object AutoTune {
    fun apply(edit: Edit, s: Analysis.Stats): Edit {
        val target = 0.47f
        val ev = (log2(Filters.srgbToLinear(target) / Filters.srgbToLinear(s.p50.coerceIn(0.05f, 0.95f))) * 0.45f)
            .coerceIn(-1.2f, 1.5f)
        val bright = (s.p90 - 0.78f).coerceIn(0f, 0.22f) / 0.22f
        val deep = (0.22f - s.p10).coerceIn(0f, 0.22f) / 0.22f
        val span = s.p99 - s.p01
        fun r(v: Float) = Math.round(v).toFloat()
        // Mundo gris a media fuerza, solo si la dominante es moderada.
        val avg = (s.r + s.b) / 2
        val cast = ((s.b - s.r) / (avg + 1e-3f)).coerceIn(-0.35f, 0.35f)
        val green = ((s.g - avg) / (avg + 1e-3f)).coerceIn(-0.25f, 0.25f)
        return edit
            .set(Params.exposure, Math.round(ev * 20) / 20f)
            .set(Params.highlights, r(-12f - 48f * bright))
            .set(Params.shadows, r(10f + 34f * deep))
            .set(Params.whites, r(((0.97f - s.p99) * 90f).coerceIn(-10f, 30f)))
            .set(Params.blacks, r(((0.03f - s.p01) * 130f).coerceIn(-28f, 6f)))
            .set(Params.contrast, r(((0.88f - span) * 45f).coerceIn(0f, 22f)))
            .set(Params.dehaze, r(((s.haze - 0.55f) * 60f).coerceIn(0f, 22f)))
            .set(Params.vibrance, r(((0.32f - s.chroma) * 80f).coerceIn(4f, 24f)))
            .set(Params.temp, r(cast * 28f))
            .set(Params.tint, r(green * 24f))
            .copy(preset = null, presetAmount = 1f)
    }
}
