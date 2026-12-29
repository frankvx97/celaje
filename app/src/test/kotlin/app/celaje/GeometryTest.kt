package app.celaje

import app.celaje.model.Crop
import app.celaje.model.CurveMath
import app.celaje.model.Curves
import app.celaje.model.Edit
import app.celaje.model.Params
import app.celaje.model.Presets
import app.celaje.model.Pt
import app.celaje.render.Geometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryTest {
    private val samples = listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(0.2f, 0.7f), Pt(0.9f, 0.4f))

    private fun same(a: Pt, b: Pt) {
        assertEquals(a.x, b.x, 1e-4f)
        assertEquals(a.y, b.y, 1e-4f)
    }

    @Test
    fun identityMapsToItself() {
        val m = Geometry.outToSrc(4000, 3000, Crop())
        samples.forEach { same(it, m.map(it.x, it.y)) }
    }

    @Test
    fun rotatingRightTurnsWhatIsVisible() {
        val variants = listOf(
            Crop(), Crop(0.1f, 0.2f, 0.7f, 0.9f), Crop(flipH = true, angle = 7f),
            Crop(0.2f, 0.1f, 0.8f, 0.6f, quarter = 3, flipV = true, angle = -4f, perspV = 30f, perspH = -20f),
        )
        for (c in variants) {
            val before = Geometry.outToSrc(4000, 3000, c)
            val after = Geometry.outToSrc(4000, 3000, Geometry.rotateRight(c))
            samples.forEach { same(before.map(it.y, 1 - it.x), after.map(it.x, it.y)) }
        }
    }

    @Test
    fun fourTurnsReturnToStart() {
        val c = Crop(0.1f, 0.2f, 0.7f, 0.9f, angle = 5f, perspV = 10f)
        val r = Geometry.rotateRight(Geometry.rotateRight(Geometry.rotateRight(Geometry.rotateRight(c))))
        val a = Geometry.outToSrc(4000, 3000, c)
        val b = Geometry.outToSrc(4000, 3000, r)
        samples.forEach { same(a.map(it.x, it.y), b.map(it.x, it.y)) }
    }

    @Test
    fun straighteningNeverShowsEmptyCorners() {
        for (angle in listOf(-45f, -12f, 3f, 30f)) for (pv in listOf(-100f, 0f, 60f)) {
            val c = Geometry.shrinkToFit(4000, 3000, Crop(angle = angle, perspV = pv))
            assertTrue("$angle $pv", Geometry.fits(4000, 3000, c))
            assertTrue(c.w > 0.1f)
        }
    }

    /** Aceptar un encuadre que se sale unos píxeles deja una línea negra en la foto exportada. */
    @Test
    fun theCropNeverLeavesThePhoto() {
        val over = 1.0009f
        assertFalse(Geometry.fits(4000, 3000, Crop(0.02f, 0.02f, 1f, over)))
        assertEquals(Crop(0.02f, 0.02f, 1f, 1f), Geometry.settle(4000, 3000, Crop(0.02f, 0.02f, 1f, over)))
        val inside = Crop(0.1f, 0.2f, 0.7f, 0.9f)
        assertEquals(inside, Geometry.settle(4000, 3000, inside))
        val tilted = Geometry.shrinkToFit(4000, 3000, Crop(angle = 8f, perspV = 20f))
        val wide = tilted.copy(l = tilted.l - 0.0009f, b = tilted.b + 0.0009f)
        for (c in listOf(Crop(), Crop(0f, 0f, 1f, 1f, quarter = 1), Geometry.settle(4000, 3000, wide), Geometry.cropForRatio(4000, 3000, Crop(angle = 3f), 1f))) {
            assertTrue("$c", Geometry.fits(4000, 3000, c))
            for (q in 0..3) assertTrue("$c $q", Geometry.fits(4000, 3000, (0 until q).fold(c) { k, _ -> Geometry.rotateRight(k) }))
        }
    }

    /** Un encuadre pegado al borde no se traba si el dedo se desvía un poco hacia afuera. */
    @Test
    fun theCropSlidesAlongTheEdge() {
        val c = Crop(0.1f, 0f, 0.7f, 1f)
        val moved = Geometry.approach(4000, 3000, c, c.copy(l = 0.3f, r = 0.9f, t = -0.0007f, b = 0.9993f), slide = true)
        assertEquals(0.3f, moved.l, 1e-3f)
        assertEquals(1f, moved.h, 1e-4f)
        val past = Geometry.approach(4000, 3000, c, c.copy(l = 0.6f, r = 1.2f), slide = true)
        assertEquals(1f, past.r, 1e-4f)
        assertEquals(0.6f, past.w, 1e-4f)
        val tilted = Geometry.shrinkToFit(4000, 3000, Crop(0.2f, 0.2f, 0.8f, 0.8f, angle = 6f))
        for (d in listOf(-0.5f, 0.5f)) {
            val far = Geometry.approach(4000, 3000, tilted, tilted.copy(l = tilted.l + d, r = tilted.r + d, t = tilted.t + d / 3, b = tilted.b + d / 3), slide = true)
            assertTrue("$far", Geometry.fits(4000, 3000, far))
            assertEquals(tilted.w, far.w, 1e-4f)
        }
        val locked = Geometry.approach(4000, 3000, Crop(0.1f, 0.1f, 0.5f, 0.5f), Crop(0.1f, 0.1f, 1.3f, 1.3f), slide = false)
        assertEquals(locked.w, locked.h, 1e-4f)
    }

    @Test
    fun ratioIsRespected() {
        for (q in 0..1) {
            val c = Geometry.cropForRatio(4000, 3000, Crop(quarter = q, angle = 10f), 4f / 5)
            val (w, h) = Geometry.outputSize(4000, 3000, c)
            assertEquals(0.8f, w / h, 0.01f)
        }
    }

    @Test
    fun inverseUndoesTheMap() {
        val m = Geometry.outToSrc(4000, 3000, Crop(0.1f, 0.1f, 0.8f, 0.9f, quarter = 1, angle = 9f, perspH = 40f))
        samples.forEach { val s = m.map(it.x, it.y); same(it, m.inverse().map(s.x, s.y)) }
    }

    @Test
    fun curveIsMonotoneAndHitsItsPoints() {
        val v = CurveMath.sample(listOf(Pt(0f, 0f), Pt(0.25f, 0.1f), Pt(0.75f, 0.95f), Pt(1f, 1f)))
        for (i in 1 until v.size) assertTrue(v[i] >= v[i - 1] - 1e-6f)
        assertEquals(0.1f, v[64], 0.01f)
        val id = CurveMath.compose(Curves())
        for (i in 0 until 256) assertEquals(i / 255f, id[i * 4], 1e-4f)
    }

    @Test
    fun presetsUseKnownKeysAndKeepTheCrop() {
        for (p in Presets.builtIn) for ((k, v) in p.values) {
            val q = Params.byKey[k] ?: error("${p.name}: $k")
            assertTrue("${p.name}: $k", v in q.min..q.max)
        }
        assertEquals(Presets.builtIn.size, Presets.builtIn.map { it.id }.toSet().size)
        assertEquals(Params.all.size, Params.byKey.size)
        val e = Edit(crop = Crop(0.1f, 0.1f, 0.9f, 0.9f))
        assertEquals(e.crop, Presets.builtIn[0].applyTo(e, 0.5f).crop)
    }
}
