package app.celaje

import app.celaje.ai.AiException
import app.celaje.ai.OpenRouter
import app.celaje.ai.Segmenter
import app.celaje.ai.SkyMatte
import app.celaje.ai.Target
import app.celaje.data.json
import app.celaje.model.Changes
import app.celaje.model.Edit
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.MaskOp
import app.celaje.model.Pt
import app.celaje.model.Stroke
import app.celaje.render.AreaCodec
import app.celaje.render.Filters
import app.celaje.render.MaskProgram
import app.celaje.render.MaskRaster
import app.celaje.render.MaskSource
import app.celaje.render.Plane
import app.celaje.ui.EditorModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.abs
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
class MaskTest {
    private var next = 100L
    private val id = { next++ }
    private val sky = Mask(1, MaskKind.Sky, "Cielo")
    private val subject = Mask(2, MaskKind.Subject, "Sujeto")
    private fun stroke(erase: Boolean = false) = Stroke(listOf(Pt(0.5f, 0.5f)), 0.2f, 0.5f, erase)

    /** Ejecuta los pasos como lo hace maskValue() en common.glsl, en un punto donde se conoce cada forma. */
    private fun value(m: Mask, sky: Float = 0f, subject: Float = 0f, painted: Float = 1f): Float {
        val p = MaskProgram(listOf(m))
        assertEquals(1, p.masks.size)
        val st = ArrayDeque<Float>()
        for (s in p.steps) when (s.code) {
            MaskProgram.LAYER -> st.addLast(if (p.sources[s.layer] is MaskSource.Sky) sky else subject)
            MaskProgram.EMPTY -> st.addLast(0f)
            MaskProgram.INVERT -> st.addLast(1f - st.removeLast())
            MaskProgram.STROKES -> {
                val last = (p.sources[s.layer] as MaskSource.Painted).strokes.last()
                st.addLast(if (last.erase) st.removeLast() * (1f - painted) else maxOf(st.removeLast(), painted))
            }
            else -> {
                val b = st.removeLast()
                val a = st.removeLast()
                st.addLast(when (s.code) { MaskProgram.SUBTRACT -> a * (1f - b); MaskProgram.ADD -> a + b - a * b; else -> a * b })
            }
        }
        assertEquals(1, st.size)
        return st.last()
    }

    @Test
    fun masksCombine() {
        val minus = sky.combine(MaskOp.Subtract, subject, id)
        assertEquals(1f, value(minus, sky = 1f, subject = 0f), 0f)
        assertEquals(0f, value(minus, sky = 1f, subject = 1f), 0f)
        assertEquals(1f, value(sky.combine(MaskOp.Add, subject, id), sky = 0f, subject = 1f), 0f)
        assertEquals(0f, value(sky.combine(MaskOp.Intersect, subject, id), sky = 1f, subject = 0f), 0f)
        // Restar algo que a su vez está combinado.
        val nested = subject.combine(MaskOp.Subtract, minus, id)
        assertEquals(0f, value(nested, sky = 1f, subject = 0f), 0f)
        assertEquals(1f, value(nested, sky = 1f, subject = 1f), 0f)
    }

    @Test
    fun orderOfTheStepsIsKept() {
        // Lo pintado antes de restar también se resta; lo pintado después, se conserva.
        val before = sky.copy(strokes = listOf(stroke())).combine(MaskOp.Subtract, subject, id)
        assertEquals(0f, value(before, sky = 0f, subject = 1f), 0f)
        assertEquals(1f, value(before.copy(strokes = before.strokes + stroke()), sky = 0f, subject = 1f), 0f)
        // Una máscara invertida se combina tal como se ve.
        val inverted = sky.copy(invert = true).combine(MaskOp.Subtract, subject, id)
        assertEquals(0f, value(inverted, sky = 0f, subject = 1f), 0f)
        assertEquals(1f, value(inverted, sky = 0f, subject = 0f), 0f)
        assertEquals(sky.copy(invert = true), inverted.without(0))
        val two = inverted.combine(MaskOp.Add, subject, id).without(0)
        assertEquals(1f, value(two, sky = 0f, subject = 0f), 0f)
    }

    @Test
    fun copiesAreIndependentAndRepeatedMapsShareLayer() {
        val painted = subject.copy(strokes = listOf(stroke()), values = mapOf("exposure" to 1f))
        val m = sky.combine(MaskOp.Subtract, painted, id)
        assertTrue(m.parts[0].shape.id != painted.id)
        assertTrue(m.parts[0].shape.values.isEmpty())
        val p = MaskProgram(listOf(painted, m))
        assertEquals(1, p.sources.count { it is MaskSource.Subject })
        assertEquals(2, p.sources.count { it is MaskSource.Painted })
        assertTrue(Edit(masks = listOf(Mask(3, MaskKind.Brush, "").combine(MaskOp.Add, sky, id))).needsAi)
    }

    @Test
    fun limitsAreRespected() {
        val brush = Mask(5, MaskKind.Brush, "", strokes = listOf(stroke()))
        var m = brush
        repeat(MaskProgram.MAX_LAYERS - 1) { m = m.combine(MaskOp.Add, brush, id) }
        assertTrue(MaskProgram.fits(listOf(m)))
        val over = m.combine(MaskOp.Add, brush, id)
        assertFalse(MaskProgram.fits(listOf(over)))
        // La que no cabe se omite y las demás se dibujan bien.
        val p = MaskProgram(listOf(over, sky))
        assertEquals(listOf(sky), p.masks)
        assertEquals(listOf<MaskSource>(MaskSource.Sky()), p.sources)
        var deep = sky
        repeat(MaskProgram.MAX_DEPTH) { deep = subject.combine(MaskOp.Subtract, deep, id) }
        assertFalse(MaskProgram.fits(listOf(deep)))
    }

    @Test
    fun editsSurviveSaving() {
        val area = AreaCodec.encode(Plane(3, 2, floatArrayOf(0f, 1f, 0.5f, 1f, 0f, 0.2f)))
        val e = Edit(masks = listOf(Mask(1, MaskKind.Prompt, "Blusa", area = area).combine(MaskOp.Subtract, subject, id)))
        assertEquals(e, json.decodeFromString(Edit.serializer(), json.encodeToString(Edit.serializer(), e)))
        // Una edición de la versión anterior sigue abriendo.
        val old = """{"masks":[{"id":1,"kind":"Sky","name":"Cielo","invert":true}]}"""
        assertEquals(sky.copy(invert = true), json.decodeFromString(Edit.serializer(), old).masks[0])
    }

    @Test
    fun areasAreStoredSmall() {
        val p = Plane(577, 1024).also { for (i in it.d.indices) it.d[i] = (200f - hypot(i % 577 - 280f, i / 577 - 500f)).coerceIn(0f, 4f) / 4f }
        val s = AreaCodec.encode(p)
        assertTrue("${s.length}", s.length < 20_000)
        val q = AreaCodec.decode(s)!!
        assertEquals(577, q.w)
        assertTrue(p.d.indices.all { abs(p.d[it] - q.d[it]) < 0.011f })
        assertNull(AreaCodec.decode("dañado"))
    }

    @Test
    fun strokesPaintAndErase() {
        val r = MaskRaster(1f)
        val c = (512 * 1024 + 512) * 2
        assertTrue(r.update(listOf(stroke())))
        assertFalse(r.update(listOf(stroke())))
        assertEquals(255, r.px[c].toInt() and 255)
        r.update(listOf(stroke(), stroke(erase = true)))
        assertEquals(0, r.px[c].toInt() and 255)
        assertEquals(255, r.px[c + 1].toInt() and 255)
        r.update(emptyList())
        assertTrue(r.px.all { it == 0.toByte() })
    }

    /** Lo que da el shader con esa capa: dentro de una forma ([shape] 1) o fuera de ella. */
    private fun MaskRaster.seen(x: Float, y: Float, shape: Float = 0f): Float {
        val i = ((y * 1024).toInt() * 1024 + (x * 1024).toInt()) * 2
        return (px[i].toInt() and 255) / 255f * (1f - shape) + (1f - (px[i + 1].toInt() and 255) / 255f) * shape
    }

    @Test
    fun softStrokesBuildUpWithoutRepeatingThemselves() {
        fun line(opacity: Float, erase: Boolean = false, n: Int = 3) =
            Stroke(listOf(Pt(0.3f, 0.5f), Pt(0.6f, 0.5f), Pt(0.4f, 0.5f)).take(n), 0.1f, 0.9f, erase, opacity = opacity)
        val r = MaskRaster(1f)
        // El trazo vuelve sobre sí mismo y crece punto a punto: no se acumula.
        for (n in 1..3) r.update(listOf(line(0.5f, n = n)))
        assertEquals(0.5f, r.seen(0.5f, 0.5f), 0.01f)
        assertEquals("donde empezó", 0.5f, r.seen(0.3f, 0.5f), 0.01f)
        assertEquals(1f, r.seen(0.5f, 0.5f, shape = 1f), 0.01f)
        // Donde la forma ya está a medias, avanza la mitad de lo que falta.
        assertEquals(0.75f, r.seen(0.5f, 0.5f, shape = 0.5f), 0.01f)
        // Otro trazo encima sí.
        r.update(listOf(line(0.5f), line(0.5f)))
        assertEquals(0.75f, r.seen(0.5f, 0.5f), 0.01f)
        // Borrar a medias deja la mitad, dentro y fuera de una forma, y volver a pintar recupera la mitad de lo que falta.
        r.update(listOf(line(1f), line(0.5f, erase = true)))
        assertEquals(0.5f, r.seen(0.5f, 0.5f), 0.01f)
        assertEquals(0.5f, r.seen(0.5f, 0.5f, shape = 1f), 0.01f)
        r.update(listOf(line(1f), line(1f, erase = true), line(0.5f)))
        assertEquals(0.5f, r.seen(0.5f, 0.5f), 0.01f)
        assertEquals(0.5f, r.seen(0.5f, 0.5f, shape = 1f), 0.01f)
        // Pintar por partes da lo mismo que pintar todo de una vez.
        val all = MaskRaster(1f).apply { update(listOf(line(1f), line(1f, erase = true), line(0.5f))) }
        assertTrue(all.px.contentEquals(r.px))
    }

    @Test
    fun pressureChangesTheWidth() {
        val s = Stroke(listOf(Pt(0.2f, 0.5f), Pt(0.8f, 0.5f)), 0.1f, 0.98f, press = listOf(0.2f, 1f))
        val r = MaskRaster(1f).apply { update(listOf(s)) }
        fun width(x: Float) = (0 until 1024).count { r.seen(x, it / 1024f) > 0.5f } / 1024f
        assertEquals(0.04f, width(0.2f), 0.01f)
        assertEquals(0.12f, width(0.5f), 0.01f)
        assertEquals(0.2f, width(0.8f), 0.01f)
        // Más presión, más grueso; sin medida (siempre 1), el grosor completo.
        val widths = listOf(0f, 0.1f, 0.3f, 0.5f, 0.85f, 1f).map(EditorModel::pressWidth)
        assertEquals(widths.sorted(), widths)
        assertEquals(0.4f, widths.first(), 0f)
        assertEquals(1f, widths.last(), 0f)
        assertEquals(1f, widths[4], 0f)
    }

    @Test
    fun outlinesGrowShrinkAndSoften() {
        val disc = Plane(200, 100, FloatArray(200 * 100) { if (hypot(it % 200 - 100f, it / 200 - 50f) <= 20f) 1f else 0f })
        fun Plane.radius() = kotlin.math.sqrt(d.sum() / Math.PI.toFloat())
        assertEquals(disc.radius() + 8f, Filters.grow(disc, 8f).radius(), 0.7f)
        assertEquals(disc.radius() - 8f, Filters.grow(disc, -8f).radius(), 0.7f)
        assertEquals(disc.radius() + 0.5f, Filters.grow(disc, 0.5f).radius(), 0.25f)
        val soft = Filters.soften(disc, 4f)
        assertEquals(1f, soft.d[50 * 200 + 100], 0.01f)
        assertTrue(soft.d[50 * 200 + 120] in 0.3f..0.7f)

        // El fondo crece hacia el sujeto, y las ediciones guardadas sin estos campos siguen igual.
        val bg = Mask(1, MaskKind.Background, "Fondo", grow = 0.01f)
        assertEquals(listOf<MaskSource>(MaskSource.Subject(-0.01f)), MaskProgram(listOf(bg)).sources)
        assertEquals(1, MaskProgram(listOf(subject, bg.copy(grow = 0f))).sources.size)
        assertEquals(sky, json.decodeFromString(Mask.serializer(), """{"id":1,"kind":"Sky","name":"Cielo"}"""))
        assertTrue(bg.copy(invert = true).flipped)
        fun step(a: Mask, b: Mask) = Changes.describe(Edit(masks = listOf(a)), Edit(masks = listOf(b)))
        assertEquals("Cielo: expandir", step(sky, sky.copy(grow = 0.01f)))
        assertEquals("Cielo: contraer", step(sky.copy(invert = true), sky.copy(invert = true, grow = 0.01f)))
        assertEquals("Cielo: suavizar", step(sky, sky.copy(smooth = 0.5f)))
        assertFalse(bg.copy(invert = true).combine(MaskOp.Add, sky, id).copy(invert = true).flipped)
    }

    /** Cielo en degradado con una reja oscura que tapa la parte de abajo; el contorno solo conoce la de arriba. */
    @Test
    fun skyIsFoundBetweenBranches() {
        val w = 300
        val h = 400
        fun branch(x: Int, y: Int) = y in 150..299 && (x % 24 < 6 || y % 24 < 6)
        val px = IntArray(w * h) {
            val x = it % w
            val y = it / w
            when {
                y >= 300 -> 0xFF6B7F3A.toInt()
                branch(x, y) -> 0xFF2C3320.toInt()
                else -> (255 shl 24) or ((60 + y / 4) shl 16) or ((130 + y / 5) shl 8) or 235
            }
        }
        val outline = Plane(w, h, FloatArray(w * h) { if (it / w < 150) 1f else 0f })
        val sky = SkyMatte(px, w, h).refine(outline, Plane(w, h))
        fun at(x: Int, y: Int) = sky.d[y * w + x]
        assertTrue(at(150, 60) > 0.95f)
        for (y in listOf(183, 231, 279)) for (x in listOf(39, 159, 255)) {
            assertTrue("hueco $x,$y: ${at(x, y)}", at(x, y) > 0.9f)
            assertTrue("rama $x,$y: ${at(x - x % 24 + 3, y)}", at(x - x % 24 + 3, y) < 0.1f)
        }
        assertTrue((0 until w).all { at(it, 350) < 0.05f })
    }

    /** El agua y una pared pueden tener el color del cielo: están debajo de él y no entre hojas. */
    @Test
    fun skyDoesNotSpillOverWaterOrWalls() {
        val w = 400
        val h = 300
        fun rgb(r: Float, g: Float, b: Float) = (255 shl 24) or ((r * 255).toInt() shl 16) or ((g * 255).toInt() shl 8) or (b * 255).toInt()
        fun above(y: Int) = rgb(0.3f + y * 0.001f, 0.55f + y * 0.0007f, 0.9f)
        val scenes = mapOf<String, (Int, Int) -> Int>(
            "lago con orilla de árboles" to { _, y -> if (y < 156) rgb(0.12f, 0.2f, 0.1f) else above(300 - y) },
            "mar turquesa" to { _, _ -> rgb(0.45f, 0.75f, 0.85f) },
            "mar con olas" to { x, y -> if ((x + y * 7) % 11 < 3) rgb(0.3f, 0.5f, 0.72f) else rgb(0.37f, 0.6f, 0.82f) },
            "pared azul" to { _, _ -> rgb(0.4f, 0.6f, 0.85f) },
        )
        val outline = Plane(w, h, FloatArray(w * h) { if (it / w < 150) 1f else 0f })
        for ((name, below) in scenes) {
            val px = IntArray(w * h) { val y = it / w; if (y < 150) above(y) else below(it % w, y) }
            val sky = SkyMatte(px, w, h).refine(outline, Plane(w, h))
            val spill = (160 * w until w * h).map { sky.d[it] }.average()
            assertTrue("$name: $spill", spill < 0.02)
            assertTrue("$name: el cielo se conserva", (0 until 140 * w).map { sky.d[it] }.average() > 0.97)
        }
    }

    /** Una rama de 2 píxeles en una foto de 3072 no llega a uno en el mapa; el detalle del borde la recupera. */
    @Test
    fun thinBranchesSurviveAtFullSize() {
        val k = 3
        val w = 256
        val h = 256
        val sky = floatArrayOf(90 / 255f, 160 / 255f, 235 / 255f)
        val branch = floatArrayOf(44 / 255f, 51 / 255f, 32 / 255f)
        // En tamaño completo hay 2 columnas de rama cada 60: el mapa promedia de a tres.
        fun full(x: Int) = if (x % 60 in 30..31) branch else sky
        fun small(x: Int, c: Int) = (0 until k).map { full(x * k + it)[c] }.average().toFloat()
        val px = IntArray(w * h) { i -> (0..2).fold(255) { v, c -> (v shl 8) or (small(i % w, c) * 255f + 0.5f).toInt() } }
        val matte = SkyMatte(px, w, h)
        val found = matte.refine(Plane(w, h, FloatArray(w * h) { 1f }), Plane(w, h))
        val edge = matte.edge(found)
        // Lo mismo que outlineValue en common.glsl.
        fun value(x: Int): Float {
            val i = 128 * w + x / k
            val exact = full(x).let { SkyMatte.weigh(it[0], it[1], it[2]) }
            return (found.d[i] + edge.d[i] * (exact - matte.guide.d[i])).coerceIn(0f, 1f)
        }
        assertTrue("rama ${value(390)} ${value(391)}", value(390) < 0.2f && value(391) < 0.2f)
        assertTrue("al lado ${value(389)} ${value(392)}", value(389) > 0.85f && value(392) > 0.85f)
        assertTrue("cielo ${value(420)}", value(420) > 0.95f)
    }

    @Test
    fun selectionsAreParsed() {
        val s = OpenRouter.parseSelection(
            """```json
            {"target":"items","items":[{"box":[100,200,500,600],"inside":[[300,400],[7]],"outside":[[120,210]]},{"box":[9,9,1,1]}],"label":"blusa"}
            ```""",
        )
        assertEquals(Target.Kind.Area, s.kind)
        assertEquals(1, s.hints.size)
        assertEquals(Target.Box(0.2f, 0.1f, 0.6f, 0.5f), s.hints[0].box)
        assertEquals(listOf(Pt(0.4f, 0.3f)), s.hints[0].inside)
        assertEquals(Target.Kind.Sky, OpenRouter.parseSelection("""{"target":"sky","items":[]}""").kind)
        assertThrows(AiException::class.java) { OpenRouter.parseSelection("""{"target":"none","items":[]}""") }
        assertThrows(AiException::class.java) { OpenRouter.parseSelection("no sé") }
    }

    private fun plane(f: (Int, Int) -> Boolean) = Plane(300, 600, FloatArray(300 * 600) { if (f(it % 300, it / 300)) 1f else 0f })
    private fun Plane.logits() = map { if (it > 0.5f) 8f else -8f }

    @Test
    fun missingPartsOfTheSubjectAreRecovered() {
        // El torso está; las piernas no. Uno de los contornos se confunde con un poste.
        val torso = plane { x, y -> x in 100..200 && y in 100..300 }
        val body = plane { x, y -> x in 100..200 && y in 100..500 }
        val post = plane { x, y -> x in 100..200 && y in 100..500 || x in 230..280 && y > 200 }
        val r = Segmenter.complete(torso, listOf(body, post, body).map { it.logits() })
        fun at(x: Int, y: Int) = r.d[y * 300 + x]
        assertTrue(at(150, 450) > 0.95f && at(150, 302) > 0.9f)
        assertTrue(at(250, 400) < 0.05f && at(60, 400) < 0.05f)
        // Un contorno apenas más ancho no engorda el borde.
        val wide = plane { x, y -> x in 97..203 && y in 97..303 }
        assertEquals(torso, Segmenter.complete(torso, List(3) { wide.logits() }))
        // Si miran a otra parte, no se cambia nada.
        val other = plane { x, y -> x < 80 && y > 350 }
        assertEquals(torso, Segmenter.complete(torso, List(3) { other.logits() }))
    }

    @Test
    fun pointsFallInsideTheMask() {
        val ring = plane { x, y -> hypot(x - 150f, y - 300f) in 80f..120f }
        for (n in 2..6) {
            val pts = Segmenter.spread(ring, n)
            assertEquals(n, pts.toSet().size)
            assertTrue(pts.all { ring.d[(it.y * 600).toInt() * 300 + (it.x * 300).toInt()] == 1f })
        }
        assertTrue(Segmenter.spread(Plane(300, 600), 3).isEmpty())
    }
}
