package app.celaje.model

import androidx.annotation.StringRes
import app.celaje.R
import app.celaje.Texts
import app.celaje.str
import kotlin.math.round

/** Un control deslizante del editor. Los valores se guardan en unidades de interfaz (-100..100, etc.). */
class Param(
    val key: String,
    @param:StringRes private val title: Int,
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
    val label get() = str(title)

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
        val s = if (decimals == 0) round(v).toInt().toString() else "%.${decimals}f".format(Texts.locale, v)
        return if (min < 0 && v > 0 && s.any { it in '1'..'9' }) "+$s" else s
    }
}

/** Forma que toman las luces desenfocadas. El orden coincide con uLens en blur_gather.frag. */
enum class Lens(@param:StringRes private val title: Int) {
    Circle(R.string.lens_circle), Bubble(R.string.lens_bubble), Blades(R.string.lens_blades), Ring(R.string.lens_ring), Oval(R.string.lens_oval);

    val label get() = str(title)
}

enum class Track { Plain, Temperature, Tint, Saturation, Hue }

object Params {
    /**
     * Los primeros lugares de uGlobal existen también por máscara. Tiene que coincidir con LOCALS en common.glsl,
     * con los índices de develop.frag y L_BLUR en blur_coc.frag, y ser múltiplo de 4.
     */
    const val LOCAL_SLOTS = 24

    // Luz
    val exposure = Param("exposure", R.string.exposure, -5f, 5f, decimals = 2, slot = 0, scale = 1f)
    val contrast = Param("contrast", R.string.contrast, slot = 1)
    val highlights = Param("highlights", R.string.highlights, slot = 2)
    val shadows = Param("shadows", R.string.shadows, slot = 3)
    val whites = Param("whites", R.string.whites, slot = 4)
    val blacks = Param("blacks", R.string.blacks, slot = 5)

    // Color
    val temp = Param("temp", R.string.temperature, slot = 6, track = Track.Temperature)
    val tint = Param("tint", R.string.tint, slot = 7, track = Track.Tint)
    val vibrance = Param("vibrance", R.string.vibrance, slot = 16, track = Track.Saturation)
    val saturation = Param("saturation", R.string.saturation, slot = 8, track = Track.Saturation)

    // Efectos
    val texture = Param("texture", R.string.texture, slot = 9)
    val clarity = Param("clarity", R.string.clarity, slot = 10)
    val dehaze = Param("dehaze", R.string.dehaze, slot = 11)
    val glow = Param("glow", R.string.glow, 0f, slot = 15)
    val vignette = Param("vignette", R.string.vignette, slot = 26)
    val vigMid = Param("vig_mid", R.string.midpoint, 0f, default = 50f, slot = 27)
    val vigFeather = Param("vig_feather", R.string.feather, 0f, default = 50f, slot = 29)
    val vigRound = Param("vig_round", R.string.roundness, slot = 28)
    val grain = Param("grain", R.string.grain, 0f, slot = 30)
    val grainSize = Param("grain_size", R.string.size, 0f, default = 25f, slot = 31)
    val grainRough = Param("grain_rough", R.string.roughness, 0f, default = 50f, slot = 32)

    // Detalle
    val sharpen = Param("sharpen", R.string.sharpening, 0f, 150f, slot = 12)
    val sharpRadius = Param("sharp_radius", R.string.radius, 0.5f, 3f, default = 1f, decimals = 1, slot = 24, scale = 1f)
    val sharpMask = Param("sharp_mask", R.string.edges_only, 0f, slot = 25)
    val noise = Param("noise", R.string.noise, 0f, slot = 13)
    val noiseColor = Param("noise_color", R.string.noise_color, 0f, slot = 17)

    // Óptica
    val distort = Param("distort", R.string.distortion, slot = 36)
    val fringe = Param("fringe", R.string.fringe, slot = 18)
    val lensVig = Param("lens_vig", R.string.lens_vignetting, slot = 37)

    // Profundidad
    val near = Param("near", R.string.light_near, slot = 33)
    val far = Param("far", R.string.light_far, slot = 34)
    val depthSplit = Param("depth_split", R.string.depth_split, 0f, default = 50f, slot = 35)
    val lensBlur = Param("lens_blur", R.string.blur, 0f)
    /** Centro de la zona nítida: 0 es lo más lejano y 100 lo más cercano. En -1 sigue al sujeto. */
    val focus = Param("focus", R.string.focus_range, 0f, default = -1f)
    /** Mitad del ancho de la zona nítida. */
    val focusRange = Param("focus_range", R.string.focus_range, 0f, default = 8f)
    /** Forma del diafragma: posición en [Lens]. */
    val lens = Param("lens", R.string.lens, 0f, 4f, scale = 1f)
    val protectSubject = Param("protect_subject", R.string.protect_subject, 0f, 1f, default = 1f, scale = 1f)

    // Color avanzado
    val mono = Param("mono", R.string.black_white, 0f, 1f, slot = 38, scale = 1f)
    val gradeBalance = Param("grade_balance", R.string.balance, slot = 39)
    val gradeBlend = Param("grade_blend", R.string.blending, 0f, default = 50f, slot = 40)

    // Solo en máscaras
    val localBlur = Param("local_blur", R.string.blur, 0f, slot = 14)
    val localHue = Param("local_hue", R.string.hue, -180f, 180f, slot = 19, scale = 180f, track = Track.Hue)
    /** Color con el que se tiñe la zona. En el shader van como dirección y fuerza, en los lugares [TINT_SLOT] y siguiente. */
    val localTintHue = Param("local_tint.h", R.string.color, 0f, 360f, track = Track.Hue)
    val localTint = Param("local_tint.s", R.string.colorize, 0f)
    const val TINT_SLOT = 20

    class Band(val key: String, @param:StringRes private val title: Int, val color: Long) {
        val label get() = str(title)
    }

    val bands = listOf(
        Band("red", R.string.red, 0xFFE5484D), Band("orange", R.string.orange, 0xFFF2883A),
        Band("yellow", R.string.yellow, 0xFFEBCB3F), Band("green", R.string.green, 0xFF4FB463),
        Band("aqua", R.string.aqua, 0xFF3FBFC4), Band("blue", R.string.blue, 0xFF4A7DF0),
        Band("purple", R.string.purple, 0xFF8F62E8), Band("magenta", R.string.magenta, 0xFFD957B8),
    )
    val mixHue = bands.map { Param("mix.h.${it.key}", R.string.hue, track = Track.Hue) }
    val mixSat = bands.map { Param("mix.s.${it.key}", R.string.saturation, track = Track.Saturation) }
    val mixLum = bands.map { Param("mix.l.${it.key}", R.string.luminance) }

    class Zone(val key: String, @param:StringRes private val title: Int) {
        val label get() = str(title)
        val hue = Param("grade.$key.h", R.string.hue, 0f, 360f, track = Track.Hue)
        val sat = Param("grade.$key.s", R.string.saturation, 0f)
        val lum = Param("grade.$key.l", R.string.luminance)
    }

    val zones = listOf(Zone("sh", R.string.shadows), Zone("mid", R.string.zone_mids), Zone("hi", R.string.zone_highlights), Zone("all", R.string.zone_global))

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
