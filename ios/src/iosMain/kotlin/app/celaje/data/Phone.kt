package app.celaje.data

import android.content.Context
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIDevice
import platform.posix.uname
import platform.posix.utsname

/** Una vez que la app terminó. [unexpected] distingue un fallo de un cierre normal. */
class Exit(val at: Long, val unexpected: Boolean, val text: String)

/** Lo que la bitácora pregunta al sistema. */
object Phone {
    fun describe(@Suppress("UNUSED_PARAMETER") context: Context): String {
        val model = memScoped { alloc<utsname>().let { uname(it.ptr); it.machine.toKString() } }
        return "Apple $model, iOS ${UIDevice.currentDevice.systemVersion}\nMemoria ${NSProcessInfo.processInfo.physicalMemory shr 20} MB"
    }

    /** Avisa de un error que va a cerrar la app. */
    fun onCrash(report: (String, Throwable) -> Unit) {
        setUnhandledExceptionHook { e ->
            report("iOS", e)
            terminateWithUnhandledException(e)
        }
    }

    /** iOS no cuenta a la app cómo terminó la vez anterior: basta con saber si quedó un trabajo a medias. */
    fun exits(@Suppress("UNUSED_PARAMETER") context: Context): List<Exit>? = null
}
