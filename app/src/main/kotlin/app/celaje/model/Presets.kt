package app.celaje.model

import kotlinx.serialization.Serializable

@Serializable
data class Preset(
    val id: String,
    val name: String,
    val group: String,
    val values: Map<String, Float>,
    val curves: Curves = Curves(),
) {
    /** Aplica el estilo con una intensidad de 0 a 1.5 sobre los ajustes de la foto. */
    fun applyTo(edit: Edit, amount: Float): Edit {
        val scaled = values.mapNotNull { (k, v) ->
            val p = Params.byKey[k] ?: return@mapNotNull null
            // El tono de una gradación es un ángulo: no se escala, solo su fuerza.
            val out = if (k.startsWith("grade.") && k.endsWith(".h") || k == Params.mono.key) v
            else (p.default + (v - p.default) * amount).coerceIn(p.min, p.max)
            k to out
        }.toMap()
        return edit.withLook(
            Edit(scaled, curves.scaled(amount), preset = id, presetAmount = amount),
        )
    }
}

private fun Curves.scaled(a: Float): Curves {
    fun s(l: List<Pt>) = l.map { Pt(it.x, (it.x + (it.y - it.x) * a).coerceIn(0f, 1f)) }
    return Curves(s(rgb), s(r), s(g), s(b))
}

object Presets {
    private class Builder {
        val v = mutableMapOf<String, Float>()
        var c = Curves()
        infix fun Param.to(x: Number) { v[key] = x.toFloat() }
        fun hue(b: String, x: Number) { v["mix.h.$b"] = x.toFloat() }
        fun sat(b: String, x: Number) { v["mix.s.$b"] = x.toFloat() }
        fun lum(b: String, x: Number) { v["mix.l.$b"] = x.toFloat() }
        fun grade(z: String, h: Number, s: Number, l: Number = 0) {
            v["grade.$z.h"] = h.toFloat(); v["grade.$z.s"] = s.toFloat()
            if (l.toFloat() != 0f) v["grade.$z.l"] = l.toFloat()
        }
        fun curve(vararg p: Pair<Double, Double>) {
            c = c.copy(rgb = p.map { Pt(it.first.toFloat(), it.second.toFloat()) })
        }
    }

    private fun preset(group: String, name: String, id: String = "$group/$name", block: Builder.() -> Unit): Preset {
        val b = Builder().apply(block)
        return Preset(id, name, group, b.v, b.c)
    }

    val builtIn: List<Preset> = with(Params) {
        listOf(
            preset("Esencial", "Vivo") { contrast to 14; shadows to 18; vibrance to 34; clarity to 10; whites to 10 },
            preset("Esencial", "Natural+") { highlights to -22; shadows to 24; vibrance to 16; texture to 10 },
            preset("Esencial", "Nítido") { texture to 28; clarity to 22; sharpen to 45; sharpMask to 30; contrast to 8 },
            preset("Esencial", "Suave") { contrast to -14; clarity to -16; highlights to -18; shadows to 14; glow to 14 },
            preset("Esencial", "Aire limpio") { dehaze to 32; vibrance to 14; shadows to 16; whites to 8 },

            // Conserva su id original para que las ediciones guardadas lo sigan reconociendo.
            preset("Atardecer", "Arrebol", "Atardecer/Celaje") {
                temp to 14; tint to 10; vibrance to 28; highlights to -34; shadows to 16; contrast to 10
                sat("orange", 14); hue("yellow", -30); hue("blue", 14); lum("blue", -14)
                grade("sh", 285, 16); grade("hi", 28, 18)
            },
            preset("Atardecer", "Hora dorada") {
                temp to 24; exposure to 0.15; highlights to -20; shadows to 20; vibrance to 18; glow to 18
                grade("hi", 42, 22); grade("sh", 24, 10); hue("green", -24)
            },
            preset("Atardecer", "Brasa") {
                temp to 18; contrast to 20; blacks to -12; sat("orange", 24); sat("red", 14); sat("blue", -40)
                grade("sh", 14, 18); grade("hi", 36, 16)
            },
            preset("Atardecer", "Violeta") {
                tint to 16; vibrance to 16; highlights to -22; hue("blue", 26); hue("magenta", 12)
                grade("sh", 262, 24); grade("hi", 330, 16)
            },

            preset("Cine", "Costa") {
                contrast to 16; saturation to -8; hue("aqua", 20); hue("green", 30); sat("green", -30)
                grade("sh", 196, 26); grade("hi", 34, 22); vignette to -14
            },
            preset("Cine", "Neón") {
                contrast to 22; vibrance to 30; temp to -14; tint to 12; blacks to -10; glow to 22
                grade("sh", 236, 26); grade("hi", 318, 18)
            },
            preset("Cine", "Noche azul") {
                exposure to -0.25; temp to -26; contrast to 14; sat("orange", 14); shadows to 10
                grade("sh", 222, 30); grade("hi", 48, 10); vignette to -20
            },
            preset("Cine", "Polvo") {
                temp to 12; saturation to -22; contrast to 8; hue("yellow", -24); sat("green", -44)
                grade("sh", 32, 14); grade("hi", 46, 18); grain to 16; curve(0.0 to 0.04, 0.25 to 0.23, 0.75 to 0.78, 1.0 to 0.97)
            },
            preset("Cine", "Drama") {
                contrast to 28; clarity to 30; highlights to -44; shadows to 14; saturation to -18; vignette to -26; blacks to -14
            },

            preset("Película", "Mate") {
                contrast to 8; saturation to -10; grain to 14
                curve(0.0 to 0.09, 0.25 to 0.26, 0.75 to 0.77, 1.0 to 0.95)
            },
            preset("Película", "Pastel") {
                exposure to 0.25; contrast to -14; highlights to -16; vibrance to 14; sat("orange", -10)
                lum("orange", 10); lum("green", 18); sat("green", -20); grade("sh", 200, 10); grade("hi", 18, 10)
                curve(0.0 to 0.06, 0.5 to 0.54, 1.0 to 0.98)
            },
            preset("Película", "Revelado cálido") {
                temp to 14; contrast to 12; grain to 20; hue("green", -20); sat("blue", -20)
                grade("sh", 160, 12); grade("hi", 40, 20)
                curve(0.0 to 0.05, 0.25 to 0.23, 0.75 to 0.79, 1.0 to 0.97)
            },
            preset("Película", "Diapositiva") {
                contrast to 24; vibrance to 26; blacks to -14; sat("red", 14); lum("blue", -18); sat("blue", 14); texture to 8
            },
            preset("Película", "Setentas") {
                temp to 20; tint to 6; saturation to -10; grain to 28; vignette to -16; hue("green", -36); sat("blue", -34)
                grade("sh", 20, 20); grade("hi", 50, 24)
                curve(0.0 to 0.1, 0.3 to 0.3, 0.75 to 0.76, 1.0 to 0.92)
            },

            preset("Retrato", "Piel luminosa") {
                exposure to 0.15; highlights to -14; shadows to 16; texture to -18; lum("orange", 14); sat("orange", -8); glow to 10
            },
            preset("Retrato", "Editorial") {
                contrast to 16; saturation to -14; clarity to 8; lum("orange", 8); grade("sh", 214, 12); blacks to -8
            },
            preset("Retrato", "Durazno") {
                temp to 8; tint to 8; lum("orange", 12); hue("orange", -8); vibrance to 10; contrast to -6; grade("hi", 22, 14)
            },

            preset("Paisaje", "Montaña") {
                dehaze to 24; clarity to 18; vibrance to 22; highlights to -32; shadows to 24; lum("blue", -18); hue("green", 10)
            },
            preset("Paisaje", "Bosque") {
                hue("yellow", 26); hue("green", 18); sat("green", -18); lum("green", -12); contrast to 14
                shadows to 12; grade("sh", 170, 14); clarity to 10
            },
            preset("Paisaje", "Otoño") {
                hue("green", -70); hue("yellow", -36); sat("yellow", 14); sat("orange", 18); temp to 8; contrast to 10
            },
            preset("Paisaje", "Tropical") {
                vibrance to 32; hue("aqua", -10); sat("aqua", 24); lum("aqua", 12); temp to 6; whites to 12; highlights to -18
            },

            preset("Blanco y negro", "Plata") { mono to 1; contrast to 14; clarity to 10 },
            preset("Blanco y negro", "Alto contraste") {
                mono to 1; contrast to 44; clarity to 24; blacks to -22; whites to 14; lum("blue", -40); grain to 14
            },
            preset("Blanco y negro", "Cielo negro") {
                mono to 1; contrast to 24; lum("blue", -78); lum("aqua", -50); lum("orange", 14); dehaze to 18
            },
            preset("Blanco y negro", "Papel") {
                mono to 1; contrast to -6; grain to 24; grade("all", 42, 12)
                curve(0.0 to 0.08, 0.5 to 0.52, 1.0 to 0.94)
            },
        )
    }
}
