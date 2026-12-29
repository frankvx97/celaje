@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package android.os

import platform.posix.CLOCK_MONOTONIC
import platform.posix.clock_gettime_nsec_np

object SystemClock {
    /** Cuenta también el tiempo que el teléfono pasa dormido. */
    fun elapsedRealtime() = (clock_gettime_nsec_np(CLOCK_MONOTONIC.toUInt()) / 1_000_000u).toLong()
}
