package app.celaje.data

import android.content.Context
import java.io.File
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIDevice
import platform.posix.uname
import platform.posix.utsname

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

    /**
     * iOS no cuenta a la app cómo terminó la vez anterior. Se sabe si dejó escrito un error y si la cerraron cuando ya
     * no estaba a la vista, que es normal; en otro caso (null) solo queda saber si había un trabajo a medias.
     */
    fun exits(context: Context): List<Exit>? = (known ?: Known(read(context)).also { known = it }).exits

    private class Known(val exits: List<Exit>?)
    private var known: Known? = null

    /** Se hace una vez por arranque: lee cómo quedó el anterior y empieza a anotar este. */
    private fun read(context: Context): List<Exit>? {
        val prefs = context.getSharedPreferences("phone", Context.MODE_PRIVATE)
        val started = prefs.getLong("started", 0)
        val away = prefs.getBoolean("away", false)
        fun away(v: Boolean) = prefs.edit().putBoolean("away", v).commit()
        prefs.edit().putLong("started", System.currentTimeMillis()).commit()
        away(false)
        fun on(name: String?, work: () -> Unit) = NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) { work() }
        on(UIApplicationDidEnterBackgroundNotification) { away(true) }
        on(UIApplicationWillEnterForegroundNotification) { away(false) }
        val crash = File(context.filesDir, "crash.txt")
        return when {
            started > 0 && crash.lastModified() > started -> listOf(Exit(crash.lastModified(), true, "error de la app"))
            away -> emptyList()
            else -> null
        }
    }
}
