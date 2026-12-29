package app.celaje.render

import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.MaskOp
import app.celaje.model.Stroke

/** Contenido de una capa de la textura de máscaras. */
sealed interface MaskSource {
    /** Contorno detectado: [grow] lo expande o contrae y [smooth] lo suaviza; ver [Mask.grow]. */
    sealed interface Outline : MaskSource {
        val grow: Float
        val smooth: Float
    }
    data class Subject(override val grow: Float = 0f, override val smooth: Float = 0f) : Outline
    data class Sky(override val grow: Float = 0f, override val smooth: Float = 0f) : Outline
    data class Area(val data: String, override val grow: Float = 0f, override val smooth: Float = 0f) : Outline
    data class Painted(val key: String, val strokes: List<Stroke>) : MaskSource {
        // Al pintar, la capa es la misma aunque crezcan los trazos.
        override fun equals(other: Any?) = other is Painted && other.key == key
        override fun hashCode() = key.hashCode()
    }
}

/**
 * Traduce las máscaras a los pasos que ejecuta maskValue() en common.glsl, en notación posfija: una
 * forma se apila y una operación combina las dos últimas.
 */
class MaskProgram(masks: List<Mask>) {
    class Step(val code: Int, val layer: Int = -1, val a: List<Float> = ZERO, val b: List<Float> = ZERO)

    val steps = ArrayList<Step>()
    val sources = ArrayList<MaskSource>()
    /** Paso en el que termina cada máscara. */
    val ends = ArrayList<Int>()
    /** Las máscaras que caben; las demás no se dibujan. */
    val masks: List<Mask>

    init {
        val kept = ArrayList<Mask>()
        for (m in masks) {
            val s = steps.size
            val l = sources.size
            emit(m)
            if (steps.size > MAX_STEPS || sources.size > MAX_LAYERS || kept.size == MAX_MASKS || m.depth > MAX_DEPTH) {
                while (steps.size > s) steps.removeAt(steps.lastIndex)
                while (sources.size > l) sources.removeAt(sources.lastIndex)
                continue
            }
            kept += m
            ends += steps.size
        }
        this.masks = kept
    }

    private fun emit(m: Mask) {
        when (m.kind) {
            MaskKind.Subject -> steps += Step(LAYER, layer(MaskSource.Subject(m.grow, m.smooth)))
            MaskKind.Background -> {
                // Expandir el fondo es contraer al sujeto. Restar de cero evita un -0, que contaría como otra capa.
                steps += Step(LAYER, layer(MaskSource.Subject(0f - m.grow, m.smooth)))
                steps += Step(INVERT)
            }
            MaskKind.Sky -> steps += Step(LAYER, layer(MaskSource.Sky(m.grow, m.smooth)))
            MaskKind.Prompt -> steps += m.area?.let { Step(LAYER, layer(MaskSource.Area(it, m.grow, m.smooth))) } ?: Step(EMPTY)
            MaskKind.Brush -> steps += Step(EMPTY)
            MaskKind.Linear -> steps += Step(LINEAR, a = m.a, b = m.b)
            MaskKind.Radial -> steps += Step(RADIAL, a = m.a, b = m.b)
            MaskKind.Luminance -> steps += Step(LUMINANCE, a = m.a, b = m.b)
            MaskKind.Color -> steps += Step(COLOR, a = m.a, b = m.b)
        }
        var done = 0
        m.parts.forEachIndexed { i, p ->
            val upTo = p.after.coerceIn(done, m.strokes.size)
            strokes(m, i, done, upTo)
            done = upTo
            if (p.flip) steps += Step(INVERT)
            emit(p.shape)
            steps += Step(when (p.op) { MaskOp.Subtract -> SUBTRACT; MaskOp.Add -> ADD; MaskOp.Intersect -> INTERSECT })
        }
        strokes(m, m.parts.size, done, m.strokes.size)
        if (m.invert) steps += Step(INVERT)
    }

    private fun strokes(m: Mask, segment: Int, from: Int, to: Int) {
        if (from < to) steps += Step(STROKES, layer(MaskSource.Painted("${m.id}/$segment", m.strokes.subList(from, to))))
    }

    private fun layer(s: MaskSource): Int {
        val i = sources.indexOf(s)
        if (i >= 0) return i
        sources += s
        return sources.lastIndex
    }

    companion object {
        const val MAX_MASKS = 8
        const val MAX_STEPS = 48
        const val MAX_LAYERS = 16
        const val MAX_DEPTH = 4

        // Los mismos números que en common.glsl.
        const val LAYER = 0
        const val LINEAR = 1
        const val RADIAL = 2
        const val LUMINANCE = 3
        const val COLOR = 4
        const val EMPTY = 5
        const val STROKES = 10
        const val INVERT = 11
        const val SUBTRACT = 12
        const val ADD = 13
        const val INTERSECT = 14
        private val ZERO = listOf(0f, 0f, 0f, 0f)

        fun fits(masks: List<Mask>) = MaskProgram(masks).masks.size == masks.size
    }
}
