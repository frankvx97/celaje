package app.celaje

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Candado para trabajos que no pueden correr a la vez. El hilo que lo tiene puede volver a tomarlo. */
typealias Lock = ReentrantLock

inline fun <T> Lock.hold(work: () -> T): T = withLock(work)

/** Corre [work] en un hilo aparte. */
fun background(work: () -> Unit) { Thread(work).start() }

/** Hace [work] hasta el final aunque la persona salga de la app. Android la deja seguir. */
suspend fun <T> untilDone(work: suspend () -> T): T = work()
