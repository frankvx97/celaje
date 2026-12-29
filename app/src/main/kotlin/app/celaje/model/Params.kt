package app.celaje.model

import kotlin.math.round

/** Un control deslizante del editor. Los valores se guardan en unidades de interfaz (-100..100, etc.). */
class Param(
    val key: String,
    val label: String,
    val min: Float = -100f,
    val max: Float = 100f,
    val default: Float = 0f,
    val decimals: Int = 0,
    /** Posición en el arreglo uGlobal del shader, o -1 si no va directo. */
    val slot: Int = -1,
    /** Divisor para pasar de unidades de interfaz a unidades del shader. */
    val scale: Float = 100f,
    val track: Track = Track.Plain,
) {
    /** Nombre con su grupo, para cuando se lee fuera de su panel: «Rojo: Saturación». */
    val fullLabel: String
        get() {
            val part = key.split('.')
            val group = when (part.first()) {
                "mix" -> Params.bands.find { it.key == part.last() }?.label
                "grade" -> Params.zones.find { it.key == part[1] }?.label
                else -> null
            }
            return if (group == null) label else "$group: $label"
        }

    fun format(v: Float): String {
        val s = if (decimals == 0) round(v).toInt().toString() else "%.${decimals}f".format(v)
        return if (min < 0 && v > 0 && s.any { it in '1'..'9' }) "+$s" else s
    }
}

/** Forma que toman las luces desenfocadas. El orden coincide con uLens en blur_gather.frag. */
enum class Lens(val label: String) { Circle("Círculo"), Bubble("Burbuja"), Blades("5 hojas"), Ring("Aro"), Oval("Óvalo") }

enum class Track { Plain, Temperature, Tint, Saturation, Hue }

object Params {
    /**
     * Los primeros lugares de uGlobal existen también por máscara. Tiene que coincidir con LOCALS en common.glsl,
     * con los índices de develop.frag y L_BLUR en blur_coc.frag, y ser múltiplo de 4.
     */
    const val LOCAL_SLOTS = 24

    // Luz
    val exposure = Param("exposure", "Exposición", -5f, 5f, decimals = 2, slot = 0, scale = 1f)
    val contrast = Param("contrast", "Contraste", slot = 1)
    val highlights = Param("highlights", "Luces altas", slot = 2)
    val shadows = Param("shadows", "Sombras", slot = 3)
    val whites = Param("whites", "Blancos", slot = 4)
    val blacks = Param("blacks", "Negros", slot = 5)

    // Color
    val temp = Param("temp", "Temperatura", slot = 6, track = Track.Temperature)
    val tint = Param("tint", "Matiz", slot = 7, track = Track.Tint)
    val vibrance = Param("vibrance", "Intensidad", slot = 16, track = Track.Saturation)
    val saturation = Param("saturation", "Saturación", slot = 8, track = Track.Saturation)

    // Efectos
    val texture = Param("texture", "Textura", slot = 9)
    val clarity = Param("clarity", "Claridad", slot = 10)
    val dehaze = Param("dehaze", "Quitar neblina", slot = 11)
    val glow = Param("glow", "Resplandor", 0f, slot = 15)
    val vignette = Param("vignette", "Viñeta", slot = 26)
    val vigMid = Param("vig_mid", "Punto medio", 0f, default = 50f, slot = 27)
    val vigFeather = Param("vig_feather", "Difuminado", 0f, default = 50f, slot = 29)
    val vigRound = Param("vig_round", "Redondez", slot = 28)
    val grain = Param("grain", "Grano", 0f, slot = 30)
    val grainSize = Param("grain_size", "Tamaño", 0f, default = 25f, slot = 31)
    val grainRough = Param("grain_rough", "Aspereza", 0f, default = 50f, slot = 32)

    // Detalle
    val sharpen = Param("sharpen", "Enfoque", 0f, 150f, slot = 12)
    val sharpRadius = Param("sharp_radius", "Radio", 0.5f, 3f, default = 1f, decimals = 1, slot = 24, scale = 1f)
    val sharpMask = Param("sharp_mask", "Solo bordes", 0f, slot = 25)
    val noise = Param("noise", "Reducir ruido", 0f, slot = 13)
    val noiseColor = Param("noise_color", "Ruido de color", 0f, slot = 17)

    // Óptica
    val distort = Param("distort", "Distorsión", slot = 36)
    val fringe = Param("fringe", "Aberración cromática", slot = 18)
    val lensVig = Param("lens_vig", "Viñeteo del lente", slot = 37)

    // Profundidad
    val near = Param("near", "Luz en primer plano", slot = 33)
    val far = Param("far", "Luz en el fondo", slot = 34)
    val depthSplit = Param("depth_split", "Separación", 0f, default = 50f, slot = 35)
    val lensBlur = Param("lens_blur", "Desenfoque", 0f)
    /** Centro de la zona nítida: 0 es lo más lejano y 100 lo más cercano. En -1 sigue al sujeto. */
    val focus = Param("focus", "Zona nítida", 0f, default = -1f)
    /** Mitad del ancho de la zona nítida. */
    val focusRange = Param("focus_range", "Zona nítida", 0f, default = 8f)
    /** Forma del diafragma: posición en [Lens]. */
    val lens = Param("lens", "Lente", 0f, 4f, scale = 1f)
    val protectSubject = Param("protect_subject", "Proteger sujeto", 0f, 1f, default = 1f, scale = 1f)

    // Color avanzado
    val mono = Param("mono", "Blanco y negro", 0f, 1f, slot = 38, scale = 1f)
    val gradeBalance = Param("grade_balance", "Balance", slot = 39)
    val gradeBlend = Param("grade_blend", "Fusión", 0f, default = 50f, slot = 40)

    // Solo en máscaras
    val localBlur = Param("local_blur", "Desenfoque", 0f, slot = 14)
    val localHue = Param("local_hue", "Tono", -180f, 180f, slot = 19, scale = 180f, track = Track.Hue)
    /** Color con el que se tiñe la zona. En el shader van como dirección y fuerza, en los lugares [TINT_SLOT] y siguiente. */
    val localTintHue = Param("local_tint.h", "Color", 0f, 360f, track = Track.Hue)
    val localTint = Param("local_tint.s", "Colorear", 0f)
    const val TINT_SLOT = 20

    class Band(val key: String, val label: String, val color: Long)

    val bands = listOf(
        Band("red", "Rojo", 0xFFE5484D), Band("orange", "Naranja", 0xFFF2883A),
        Band("yellow", "Amarillo", 0xFFEBCB3F), Band("green", "Verde", 0xFF4FB463),
        Band("aqua", "Aguamarina", 0xFF3FBFC4), Band("blue", "Azul", 0xFF4A7DF0),
        Band("purple", "Morado", 0xFF8F62E8), Band("magenta", "Magenta", 0xFFD957B8),
    )
    val mixHue = bands.map { Param("mix.h.${it.key}", "Tono", track = Track.Hue) }
    val mixSat = bands.map { Param("mix.s.${it.key}", "Saturación", track = Track.Saturation) }
    val mixLum = bands.map { Param("mix.l.${it.key}", "Luminancia") }

    class Zone(val key: String, val label: String) {
        val hue = Param("grade.$key.h", "Tono", 0f, 360f, track = Track.Hue)
        val sat = Param("grade.$key.s", "Saturación", 0f)
        val lum = Param("grade.$key.l", "Luminancia")
    }

    val zones = listOf(Zone("sh", "Sombras"), Zone("mid", "Medios"), Zone("hi", "Luces"), Zone("all", "Global"))

    val light = listOf(exposure, contrast, highlights, shadows, whites, blacks)
    val color = listOf(temp, tint, vibrance, saturation)
    val effects = listOf(texture, clarity, dehaze, glow)
    val vignetteGroup = listOf(vignette, vigMid, vigFeather, vigRound)
    val grainGroup = listOf(grain, grainSize, grainRough)
    val detail = listOf(sharpen, sharpRadius, sharpMask, noise, noiseColor)
    val optics = listOf(distort, fringe, lensVig)
    val relight = listOf(near, far, depthSplit)
    val blurGroup = listOf(lensBlur, focus, focusRange, lens)
    val grading = zones.flatMap { listOf(it.hue, it.sat, it.lum) } + gradeBalance + gradeBlend

    /** Ajustes disponibles dentro de una máscara, en los mismos módulos que la foto completa. */
    val localColor = listOf(temp, tint, vibrance, saturation, localHue)
    val localDetail = listOf(sharpen, noise, noiseColor)
    val localOptics = listOf(localBlur, fringe)
    val local = light + localColor + effects + localDetail + localOptics
    private val onlyLocal = listOf(localBlur, localHue, localTintHue, localTint)

    /** Los que se aplican a toda la foto y van directo a uGlobal. */
    val global: List<Param> by lazy { (all - onlyLocal.toSet()).filter { it.slot >= 0 } }

    val all: List<Param> = light + color + effects + vignetteGroup + grainGroup + detail + optics + relight +
        blurGroup + protectSubject + mono + mixHue + mixSat + mixLum + grading + onlyLocal

    val byKey: Map<String, Param> = all.associateBy { it.key }
}
