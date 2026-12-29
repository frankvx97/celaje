package app.celaje

import app.celaje.ai.Blend
import app.celaje.render.Plane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.sin

class BlendTest {
    private val w = 256
    private val h = 192

    /** Escena sintética con textura; [object] agrega un disco en el centro. */
    private fun scene(dx: Float = 0f, dy: Float = 0f, scale: Float = 1f, tint: Int = 0, disc: Boolean = false) = Blend.Pixels(
        w, h,
        IntArray(w * h) {
            val x = ((it % w + 0.5f) / w - 0.5f - dx) / scale * w
            val y = ((it / w + 0.5f) / h - 0.5f - dy) / scale * h
            val v = (120 + 45 * sin(x * 0.11f) + 35 * sin(y * 0.17f + x * 0.03f)).toInt()
            val inside = disc && hypot(x, y) < 25
            val r = if (inside) 230 else v + tint
            val g = if (inside) 40 else v
            val b = if (inside) 40 else v - tint
            (255 shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
        },
    )

    private val zone = Plane(w, h, FloatArray(w * h) { if (it % w in 70..186 && it / w in 40..152) 1f else 0f })

    private val all = Plane(w, h, FloatArray(w * h) { 1f })

    @Test
    fun recoversShiftAndScale() {
        val s = Blend.align(scene(), scene(0.012f, -0.008f, 1.015f, disc = true), zone)
        assertEquals(0.012f, s.dx, 0.002f)
        assertEquals(-0.008f, s.dy, 0.002f)
        assertEquals(1.015f, s.scale, 0.005f)
    }

    @Test
    fun alignedImagesStayPut() = assertEquals(Blend.Shift(), Blend.align(scene(), scene(tint = 6, disc = true), zone))

    @Test
    fun colorDriftIsCancelled() {
        val f = Blend.colorField(scene(), scene(tint = 10, disc = true), zone)
        val c = h / 2 * w + w / 2
        assertEquals(-10f, f[0].d[c], 1f)
        assertEquals(0f, f[1].d[c], 1f)
        assertEquals(10f, f[2].d[c], 1f)
    }

    /** La franja adonde no llegó el resultado no tiñe el resto ni cuenta como un cambio. */
    @Test
    fun whatWasNotReachedIsIgnored() {
        val result = scene(tint = 10)
        for (i in result.px.indices) if (i % w < 6) result.px[i] = scene().px[i] + 0x141414
        val known = Plane(w, h, FloatArray(w * h) { if (it % w < 6) 0f else 1f })
        val f = Blend.colorField(scene(), result, Plane(w, h), known)
        assertEquals(-10f, f[0].d[h / 2 * w], 1f)
        assertEquals(0f, f[1].d[h / 2 * w], 1f)
        assertEquals(0f, Blend.follow(scene(), result, f, null, all, known).d.max(), 0f)
    }

    @Test
    fun looseZoneShrinksToTheChange() {
        val result = scene(tint = 10, disc = true)
        val m = Blend.follow(scene(), result, Blend.colorField(scene(), result, zone), zone, all)
        assertTrue("centro ${m.d[h / 2 * w + w / 2]}", m.d[h / 2 * w + w / 2] > 0.95f)
        assertTrue("esquina ${m.d[45 * w + 75]}", m.d[45 * w + 75] < 0.05f)
        assertEquals(0f, m.d[5 * w + 5], 0f)
    }

    @Test
    fun withoutChangesTheZoneIsKept() {
        val m = Blend.follow(scene(), scene(), Blend.colorField(scene(), scene(), zone), zone, all)
        assertEquals(zone.d.sum(), m.d.sum(), 1f)
    }
}
