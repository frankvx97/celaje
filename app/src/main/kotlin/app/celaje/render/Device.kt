package app.celaje.render

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLES30
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Límites de trabajo según la memoria y la GPU de cada teléfono; no dependen de la marca ni del modelo. */
class Limits(
    /** Píxeles que se abren como máximo al exportar. */
    val maxPixels: Double,
    /** Lado largo de la foto mientras se edita. */
    val previewSide: Int,
    /** Lado largo del desenfoque de fondo. */
    val blurSide: Int,
    val threads: Int,
) {
    /** Escala con la que se abre una foto de [w] x [h]; nunca amplía. */
    fun scale(w: Int, h: Int, side: Int?, maxTexture: Int): Double {
        val limit = min(side ?: Int.MAX_VALUE, maxTexture).toDouble()
        return minOf(1.0, sqrt(maxPixels / (w.toDouble() * h)), limit / max(w, h))
    }

    companion object {
        /** [ram] es la memoria total en MB. Android informa algo menos que la anunciada. */
        fun of(ram: Long, cores: Int) = when {
            ram >= 9_000 -> Limits(64e6, 4096, 1920, cores.coerceIn(2, 4))
            ram >= 5_000 -> Limits(50.5e6, 3584, 1440, cores.coerceIn(2, 4))
            else -> Limits(24.5e6, 2560, 1024, cores.coerceIn(1, 3))
        }
    }
}

object Device {
    var limits = Limits.of(4_000, 4)
        private set

    fun init(context: Context) {
        val m = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(m)
        limits = Limits.of(m.totalMem shr 20, Runtime.getRuntime().availableProcessors())
    }

    /** Textura más grande que admite la GPU. Muchos teléfonos de gama media se quedan en 8192. */
    val maxTexture: Int by lazy {
        // En un hilo propio para no tocar el contexto GL de quien pregunta.
        var n = 0
        val t = Thread {
            runCatching {
                OffscreenContext().use { n = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0] }
            }
        }
        t.start()
        t.join(3000)
        if (n >= 2048) n else 4096
    }
}
