package app.celaje.render

import android.content.Context
import platform.Foundation.NSProcessInfo

object Device {
    var limits = Limits.of(4_000, 4)
        private set

    fun init(@Suppress("UNUSED_PARAMETER") context: Context) {
        val p = NSProcessInfo.processInfo
        limits = Limits.of((p.physicalMemory shr 20).toLong(), p.activeProcessorCount.toInt())
    }

    /** Textura más grande que admite la GPU. */
    val maxTexture: Int by lazy { OffscreenContext().maxTexture() }
}
