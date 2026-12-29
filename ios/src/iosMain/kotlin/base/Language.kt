@file:Suppress("PackageDirectoryMismatch")
package app.celaje.base

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import platform.Foundation.NSDate
import platform.Foundation.NSProcessInfo
import platform.Foundation.timeIntervalSince1970
import platform.posix.CLOCK_UPTIME_RAW
import platform.posix.clock_gettime_nsec_np

/** Lo que en Android está en java.lang, que no necesita importarse. Cada paquete lo toma con un alias. */
object System {
    fun currentTimeMillis() = (NSDate().timeIntervalSince1970 * 1000).toLong()
    fun nanoTime() = clock_gettime_nsec_np(CLOCK_UPTIME_RAW.toUInt()).toLong()
}

object Math {
    fun toRadians(d: Double) = d * kotlin.math.PI / 180
    fun toDegrees(r: Double) = r * 180 / kotlin.math.PI
    fun cbrt(v: Double) = kotlin.math.cbrt(v)
    fun round(v: Float) = floor(v.toDouble() + 0.5).toInt()
    fun round(v: Double) = floor(v + 0.5).toLong()
}

class Runtime private constructor() {
    fun availableProcessors() = NSProcessInfo.processInfo.activeProcessorCount.toInt()
    companion object {
        private val it = Runtime()
        fun getRuntime() = it
    }
}

private val HOLE = Regex("""%(?:(\d+)\$)?([+0]*)(\d*)(?:\.(\d+))?([sdfx%])""")

/** Los formatos de Java que usa la app: %s, %d, %x y %f, con posición, signo, relleno y decimales. */
fun format(pattern: String, locale: Locale, args: Array<out Any?>): String {
    var next = 0
    return HOLE.replace(pattern) { m ->
        val (at, flags, width, digits, kind) = m.destructured
        if (kind == "%") return@replace "%"
        val v = args[if (at.isEmpty()) next++ else at.toInt() - 1]
        val text = when (kind) {
            "f" -> decimal((v as Number).toDouble(), digits.ifEmpty { "6" }.toInt()).replace(".", locale.point())
            "x" -> (v as Number).toLong().toString(16)
            else -> v.toString()
        }
        val signed = if ('+' in flags && !text.startsWith("-")) "+$text" else text
        if (width.isEmpty()) signed else signed.padStart(width.toInt(), if ('0' in flags) '0' else ' ')
    }
}

private fun decimal(v: Double, digits: Int): String {
    val k = 10.0.pow(digits)
    val n = floor(abs(v) * k + 0.5).toLong()
    val whole = n / k.toLong()
    val rest = if (digits == 0) "" else "." + (n % k.toLong()).toString().padStart(digits, '0')
    // Java conserva el signo aunque el número se redondee a cero.
    return (if (v < 0 || 1 / v < 0) "-" else "") + whole + rest
}
