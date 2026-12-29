package app.celaje.render

import android.app.ActivityManager
import android.content.Context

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
                OffscreenContext().use { n = it.maxTexture() }
            }
        }
        t.start()
        t.join(3000)
        if (n >= 2048) n else 4096
    }
}
