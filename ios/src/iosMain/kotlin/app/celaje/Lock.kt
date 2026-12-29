package app.celaje

import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import platform.Foundation.NSRecursiveLock
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.QOS_CLASS_UTILITY

/** Candado para trabajos que no pueden correr a la vez. El hilo que lo tiene puede volver a tomarlo. */
typealias Lock = NSRecursiveLock

inline fun <T> Lock.hold(work: () -> T): T {
    lock()
    try {
        return work()
    } finally {
        unlock()
    }
}

/** Corre [work] en un hilo aparte. */
fun background(work: () -> Unit) = dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY.convert(), 0u)) { autoreleasepool { work() } }

/** Hace [work] hasta el final aunque la persona salga de la app. iOS da para eso medio minuto. */
suspend fun <T> untilDone(work: suspend () -> T): T {
    val app = UIApplication.sharedApplication
    var id = UIBackgroundTaskInvalid
    fun end() {
        app.endBackgroundTask(id)
        id = UIBackgroundTaskInvalid
    }
    id = app.beginBackgroundTaskWithName("Contraluz") { end() }
    return try { work() } finally { end() }
}
