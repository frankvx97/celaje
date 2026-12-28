package app.celaje.model

/** Un control deslizante del editor. Los valores se guardan en unidades de interfaz (-100..100, etc.). */
class Param(
    val key: String,
    val label: String,
    val min: Float = -100f,
    val max: Float = 100f,
    val default: Float = 0f,
    val decimals: Int = 0,
    /** Posición en el arreglo uG del shader, o -1 si no va directo. */
    val slot: Int = -1,
    /** Divisor para pasar de unidades de interfaz a unidades del shader. */
    val scale: Float = 100f,
    val track: Track = Track.Plain,
)

enum class Track { Plain, Temperature, Tint, Saturation, Hue }

object Params {
    const val LOCAL_SLOTS = 16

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
    val vignette = Param("vignette", "Viñeta", slot = 20)
    val vigMid = Param("vig_mid", "Punto medio", 0f, default = 50f, slot = 21)
    val vigFeather = Param("vig_feather", "Difuminado", 0f, default = 50f, slot = 23)
    val vigRound = Param("vig_round", "Redondez", slot = 22)
    val grain = Param("grain", "Grano", 0f, slot = 24)
    val grainSize = Param("grain_size", "Tamaño", 0f, default = 25f, slot = 25)
    val grainRough = Param("grain_rough", "Aspereza", 0f, default = 50f, slot = 26)

    // Detalle
    val sharpen = Param("sharpen", "Enfoque", 0f, 150f, slot = 12)
    val sharpRadius = Param("sharp_radius", "Radio", 0.5f, 3f, default = 1f, decimals = 1, slot = 17, scale = 1f)
    val sharpMask = Param("sharp_mask", "Solo bordes", 0f, slot = 18)
    val noise = Param("noise", "Reducir ruido", 0f, slot = 13)
    val noiseColor = Param("noise_color", "Ruido de color", 0f, slot = 19)

    // Óptica
    val distort = Param("distort", "Distorsión", slot = 30)
    val fringe = Param("fringe", "Aberración cromática", slot = 31)
    val lensVig = Param("lens_vig", "Viñeteo del lente", slot = 32)

    // Profundidad
    val near = Param("near", "Luz en primer plano", slot = 27)
    val far = Param("far", "Luz en el fondo", slot = 28)
    val depthSplit = Param("depth_split", "Separación", 0f, default = 50f, slot = 29)
    val lensBlur = Param("lens_blur", "Desenfoque", 0f)
    val focus = Param("focus", "Punto de enfoque", 0f, default = -1f)
    val focusRange = Param("focus_range", "Zona nítida", 0f, default = 8f)
    val protectSubject = Param("protect_subject", "Proteger sujeto", 0f, 1f, default = 1f, scale = 1f)

    // Color avanzado
    val mono = Param("mono", "Blanco y negro", 0f, 1f, slot = 33, scale = 1f)
    val gradeBalance = Param("grade_balance", "Balance", slot = 34)
    val gradeBlend = Param("grade_blend", "Fusión", 0f, default = 50f, slot = 35)

    // Solo en máscaras
    val localBlur = Param("local_blur", "Desenfoque", 0f, slot = 14)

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
    val blurGroup = listOf(lensBlur, focus, focusRange)
    val grading = zones.flatMap { listOf(it.hue, it.sat, it.lum) } + gradeBalance + gradeBlend

    /** Ajustes disponibles dentro de una máscara. */
    val local = listOf(
        exposure, contrast, highlights, shadows, whites, blacks,
        temp, tint, saturation, texture, clarity, dehaze, glow, sharpen, noise, localBlur,
    )

    val all: List<Param> = light + color + effects + vignetteGroup + grainGroup + detail + optics + relight +
        blurGroup + protectSubject + mono + mixHue + mixSat + mixLum + grading + localBlur

    val byKey: Map<String, Param> = all.associateBy { it.key }
}
