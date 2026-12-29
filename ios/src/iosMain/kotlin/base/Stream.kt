@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.util.stream

import kotlinx.cinterop.convert
import platform.darwin.dispatch_apply
import platform.darwin.dispatch_get_global_queue
import platform.posix.QOS_CLASS_USER_INITIATED

/** Repartir un trabajo entre los núcleos. */
class IntStream private constructor(private val r: IntRange) {
    fun parallel() = this
    fun forEach(work: (Int) -> Unit) =
        dispatch_apply(r.count().convert(), dispatch_get_global_queue(QOS_CLASS_USER_INITIATED.convert(), 0u)) { work(r.first + it.toInt()) }

    companion object { fun range(a: Int, b: Int) = IntStream(a until b) }
}
