package app.celaje

import app.celaje.model.Params
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Los lugares de los parámetros están escritos en Kotlin y en los shaders: tienen que decir lo mismo. */
class SlotsTest {
    private fun shader(n: String) = File("src/main/assets/shaders/$n").readText()

    @Test
    fun localSlotsMatchTheShader() {
        val n = Regex("""LOCALS\s*=?\s*(\d+)""").find(shader("common.glsl"))!!.groupValues[1].toInt()
        assertEquals(Params.LOCAL_SLOTS, n)
        assertTrue(Params.local.all { it.slot in 0 until n })
        assertTrue((Params.global - Params.local.toSet()).all { it.slot >= n })
    }

    @Test
    fun slotsAreNotShared() {
        val used = (Params.local + Params.global).filter { it.slot >= 0 }.distinctBy { it.key }.map { it.slot }
        assertEquals(used.size, used.toSet().size)
    }
}
