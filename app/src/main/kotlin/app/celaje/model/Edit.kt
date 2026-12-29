package app.celaje.model

import androidx.annotation.StringRes
import app.celaje.R
import app.celaje.str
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
enum class MaskKind(@param:StringRes private val title: Int) {
    Subject(R.string.subject), Background(R.string.background), Sky(R.string.sky),
    Brush(R.string.brush), Linear(R.string.mask_linear), Radial(R.string.mask_radial),
    Luminance(R.string.mask_luminance), Color(R.string.mask_color),
    /** Zona que se pidió con palabras; su contorno va en [Mask.area]. */
    Prompt(R.string.mask_words);

    val label get() = str(title)

    val usesAi get() = this == Subject || this == Background || this == Sky
}

/** Trazo de pincel en coordenadas de la foto original; el radio es fracción del lado largo. */
@Serializable
data class Stroke(
    val pts: List<Pt>, val radius: Float, val hardness: Float, val erase: Boolean = false,
    /** Verdadero si el trazo rodea un área; se rellena por dentro. Solo lo usan las zonas de la IA. */
    val fill: Boolean = false,
    /** De 0 a 1. Los trazos a medias se acumulan unos sobre otros; dentro de un mismo trazo no. */
    val opacity: Float = 1f,
    /** Parte del radio que se usa en cada punto, según la presión del lápiz. Vacía si el grosor es parejo. */
    val press: List<Float> = emptyList(),
) {
    fun radiusAt(i: Int) = radius * (press.getOrNull(i) ?: 1f)
}

@Serializable
enum class MaskOp(@param:StringRes private val title: Int, @param:StringRes private val joint: Int) {
    Subtract(R.string.op_subtract, R.string.op_subtract_word), Add(R.string.op_add, R.string.op_add_word), Intersect(R.string.op_intersect, R.string.op_intersect_word);

    val label get() = str(title)
    val word get() = str(joint)
}

/** Una máscara completa que se combina con otra. Es una copia: cambiar la original después no la afecta. */
@Serializable
data class MaskPart(
    val op: MaskOp,
    val shape: Mask,
    /** Cuántos trazos había al combinarla: esos van antes y los siguientes, después. */
    val after: Int = 0,
    /** La máscara estaba invertida al combinarla. */
    val flip: Boolean = false,
)

/** Se evalúa en orden: la forma de [kind], las partes con sus trazos intercalados y, al final, [invert]. */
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
    val parts: List<MaskPart> = emptyList(),
    /** Contorno ya trazado, comprimido con [app.celaje.render.AreaCodec]. */
    val area: String? = null,
    /** Cuánto se expande el borde de lo detectado, o se contrae si es negativo: fracción del lado largo de la foto. */
    val grow: Float = 0f,
    /** Cuánto se suaviza ese borde, de 0 a 1. */
    val smooth: Float = 0f,
) {
    /** Tiene un contorno detectado, que se puede expandir, contraer y suavizar. */
    val refinable: Boolean get() = kind.usesAi || kind == MaskKind.Prompt

    /** Su propia forma se ve al revés: cuenta también las veces que se invirtió antes de combinarla. */
    val flipped: Boolean get() = invert != (parts.count { it.flip } % 2 == 1)

    /** Necesita los mapas de la escena para poder dibujarse. */
    val usesScene: Boolean get() = kind.usesAi || parts.any { it.shape.usesScene }

    /** Resultados intermedios que hay que recordar a la vez para calcularla. */
    val depth: Int get() = maxOf(1, parts.maxOfOrNull { 1 + it.shape.depth } ?: 1)

    fun combine(op: MaskOp, other: Mask, newId: () -> Long) =
        copy(invert = false, parts = parts + MaskPart(op, other.shape(newId), strokes.size, invert))

    /** Quita una parte y conserva lo demás en su orden. */
    fun without(part: Int): Mask {
        val gone = parts.getOrNull(part) ?: return this
        val rest = parts.filterIndexed { i, _ -> i != part }
        // Si estaba invertida antes de esa parte, la inversión pasa a la siguiente o al final.
        return if (part < rest.size) copy(parts = rest.mapIndexed { i, p -> if (i == part) p.copy(flip = p.flip != gone.flip) else p })
        else copy(parts = rest, invert = invert != gone.flip)
    }

    /** Solo la forma, sin ajustes y con identidad propia. */
    private fun shape(newId: () -> Long): Mask =
        copy(id = newId(), visible = true, values = emptyMap(), parts = parts.map { it.copy(shape = it.shape.shape(newId)) })
}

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
    /** Archivo con el cambio de luz que la capa le da a toda la foto; vacío si no tiene. */
    val light: String = "",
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
            masks.any { it.usesScene }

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
            Params.protectSubject, Params.lens,
        ).map { it.key }.toSet()
    }
}
