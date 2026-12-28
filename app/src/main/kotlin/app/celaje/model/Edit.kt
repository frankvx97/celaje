package app.celaje.model

import kotlinx.serialization.Serializable

@Serializable
data class Pt(val x: Float, val y: Float)

/** Curva de tono: puntos en 0..1, siempre ordenados por x. */
@Serializable
data class Curves(
    val rgb: List<Pt> = LINEAR,
    val r: List<Pt> = LINEAR,
    val g: List<Pt> = LINEAR,
    val b: List<Pt> = LINEAR,
) {
    val isIdentity get() = rgb == LINEAR && r == LINEAR && g == LINEAR && b == LINEAR

    fun channel(i: Int) = when (i) { 0 -> rgb; 1 -> r; 2 -> g; else -> b }

    fun with(i: Int, pts: List<Pt>) = when (i) {
        0 -> copy(rgb = pts)
        1 -> copy(r = pts)
        2 -> copy(g = pts)
        else -> copy(b = pts)
    }

    companion object {
        val LINEAR = listOf(Pt(0f, 0f), Pt(1f, 1f))
    }
}

/** Encuadre. El rectángulo está normalizado sobre la foto ya girada en pasos de 90° y volteada. */
@Serializable
data class Crop(
    val l: Float = 0f,
    val t: Float = 0f,
    val r: Float = 1f,
    val b: Float = 1f,
    val quarter: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val angle: Float = 0f,
    val perspV: Float = 0f,
    val perspH: Float = 0f,
) {
    val w get() = r - l
    val h get() = b - t
}

@Serializable
enum class MaskKind(val label: String) {
    Subject("Sujeto"), Background("Fondo"), Sky("Cielo"),
    Brush("Pincel"), Linear("Degradado lineal"), Radial("Degradado radial"),
    Luminance("Rango de luz"), Color("Rango de color");

    val usesAi get() = this == Subject || this == Background || this == Sky
}

/** Trazo de pincel en coordenadas de la foto original; el radio es fracción del lado largo. */
@Serializable
data class Stroke(
    val pts: List<Pt>, val radius: Float, val hardness: Float, val erase: Boolean = false,
    /** Verdadero si el trazo rodea un área; se rellena por dentro. Solo lo usan las zonas de la IA. */
    val fill: Boolean = false,
)

@Serializable
data class Mask(
    val id: Long,
    val kind: MaskKind,
    val name: String,
    val invert: Boolean = false,
    val visible: Boolean = true,
    /** Significado según el tipo; ver common.glsl. */
    val a: List<Float> = listOf(0f, 0f, 0f, 0f),
    val b: List<Float> = listOf(0f, 0f, 0f, 0f),
    val strokes: List<Stroke> = emptyList(),
    val values: Map<String, Float> = emptyMap(),
)

/** Parche circular: copia desde (sx, sy) hacia (x, y). Radio como fracción del lado largo. */
@Serializable
data class Heal(val x: Float, val y: Float, val sx: Float, val sy: Float, val radius: Float, val clone: Boolean = false)

/** Imagen generada que se coloca sobre una parte de la foto. Coordenadas de 0 a 1 en la foto original. */
@Serializable
data class Layer(
    val id: Long,
    val name: String,
    val model: String,
    /** Nombres de archivo en la carpeta de capas: la imagen y su máscara. */
    val image: String,
    val mask: String,
    val l: Float,
    val t: Float,
    val r: Float,
    val b: Float,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    /** Retoques del borde: suman o quitan partes de la máscara. */
    val strokes: List<Stroke> = emptyList(),
    /** Cuántos parches había al crearla: esos van debajo y los siguientes, encima. */
    val heals: Int = 0,
)

/** Todo lo que se le hizo a una foto. Es inmutable: deshacer consiste en volver a un valor anterior. */
@Serializable
data class Edit(
    val values: Map<String, Float> = emptyMap(),
    val curves: Curves = Curves(),
    val crop: Crop = Crop(),
    val masks: List<Mask> = emptyList(),
    val heals: List<Heal> = emptyList(),
    val layers: List<Layer> = emptyList(),
    /** Archivo que reemplaza a la foto original, generado por una edición con IA. */
    val baseFile: String? = null,
    val preset: String? = null,
    val presetAmount: Float = 1f,
) {
    operator fun get(p: Param): Float = values[p.key] ?: p.default

    fun set(p: Param, v: Float): Edit =
        copy(values = if (v == p.default) values - p.key else values + (p.key to v))

    val isIdentity get() = copy(preset = null, presetAmount = 1f) == EMPTY

    val needsAi
        get() = this[Params.lensBlur] > 0f || this[Params.near] != 0f || this[Params.far] != 0f ||
            masks.any { it.kind.usesAi }

    /** Copia solo los ajustes de estilo (sin encuadre, parches ni máscaras). */
    fun look() = Edit(values = values.filterKeys { it !in PHOTO_ONLY }, curves = curves)

    fun withLook(o: Edit) = copy(
        values = values.filterKeys { it in PHOTO_ONLY } + o.values.filterKeys { it !in PHOTO_ONLY },
        curves = o.curves,
        preset = o.preset,
        presetAmount = o.presetAmount,
    )

    companion object {
        val EMPTY = Edit()
        private val PHOTO_ONLY = setOf(
            Params.distort, Params.fringe, Params.lensVig, Params.focus, Params.lensBlur, Params.focusRange,
            Params.protectSubject,
        ).map { it.key }.toSet()
    }
}
