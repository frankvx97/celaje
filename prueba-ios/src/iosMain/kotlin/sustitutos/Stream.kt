@file:Suppress("PackageDirectoryMismatch", "unused")
package java.util.stream

class IntStream(private val r: IntRange) {
    fun parallel() = this
    fun forEach(f: (Int) -> Unit) = r.forEach(f)
    companion object { fun range(a: Int, b: Int) = IntStream(a until b) }
}
