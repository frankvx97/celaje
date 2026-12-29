package app.celaje

import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import platform.Foundation.NSRecursiveLock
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
