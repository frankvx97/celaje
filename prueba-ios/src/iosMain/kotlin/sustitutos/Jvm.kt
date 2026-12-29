@file:Suppress("PackageDirectoryMismatch", "unused")
package app.celaje.render

import kotlin.math.PI

internal object Math {
    fun toRadians(d: Double) = d * PI / 180
    fun toDegrees(r: Double) = r * 180 / PI
    fun cbrt(v: Double) = kotlin.math.cbrt(v)
    fun round(v: Float) = kotlin.math.floor(v + 0.5f).toInt()
    fun round(v: Double) = kotlin.math.floor(v + 0.5).toLong()
}

internal class Runtime {
    fun availableProcessors() = 1
    companion object { fun getRuntime() = Runtime() }
}

object AreaCodec {
    fun decode(s: String): Plane? = null
}

object Device {
    class Limits(val previewSide: Int, val blurSide: Int)
    val limits = Limits(4096, 1280)
}
