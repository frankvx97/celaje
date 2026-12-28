package app.celaje

import app.celaje.render.Limits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LimitsTest {
    @Test
    fun photosFitEveryKindOfPhone() {
        for (ram in listOf(3_600L, 5_500L, 7_300L, 11_200L)) for (tex in listOf(4096, 8192, 16384)) {
            val l = Limits.of(ram, 8)
            for ((w, h) in listOf(4000 to 2252, 8160 to 6120, 16320 to 12240, 20000 to 3000)) {
                val k = l.scale(w, h, null, tex)
                assertTrue(w * k <= tex + 1 && h * k <= tex + 1)
                assertTrue(w * k * h * k <= l.maxPixels * 1.001)
                assertTrue(l.scale(w, h, l.previewSide, tex) * maxOf(w, h) <= l.previewSide + 1)
            }
        }
    }

    @Test
    fun ordinaryPhotosKeepTheirSize() {
        assertEquals(1.0, Limits.of(5_500, 8).scale(8160, 6120, null, 8192), 0.0)
        assertEquals(1.0, Limits.of(3_600, 8).scale(4000, 3000, null, 8192), 0.0)
    }
}
