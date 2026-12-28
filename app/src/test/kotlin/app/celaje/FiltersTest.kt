package app.celaje

import app.celaje.render.Filters
import app.celaje.render.Plane
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class FiltersTest {
    private val w = 331
    private val h = 217
    private val p = Random(7).let { r -> Plane(w, h, FloatArray(w * h) { r.nextFloat() }) }

    private fun around(x: Int, y: Int, r: Int) = sequence {
        for (j in -r..r) for (i in -r..r) yield((y + j).coerceIn(0, h - 1) to (x + i).coerceIn(0, w - 1))
    }.map { (b, a) -> p.d[b * w + a] }

    @Test
    fun parallelFiltersMatchTheDefinition() {
        val r = 5
        val box = Filters.box(p, r)
        val low = Filters.extreme(p, r, false)
        val high = Filters.extreme(p, r, true)
        for (y in 0 until h step 6) for (x in 0 until w step 5) {
            val v = around(x, y, r).toList()
            assertEquals(v.average().toFloat(), box.d[y * w + x], 1e-3f)
            assertEquals(v.min(), low.d[y * w + x], 0f)
            assertEquals(v.max(), high.d[y * w + x], 0f)
        }
    }
}
