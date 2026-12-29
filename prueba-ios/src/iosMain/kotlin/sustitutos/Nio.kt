@file:Suppress("PackageDirectoryMismatch", "unused")
package java.nio

import kotlinx.cinterop.*

/** Lo mínimo de java.nio que usa el motor, sobre memoria nativa. */
abstract class Buffer { abstract val ptr: COpaquePointer }

class ByteOrder { companion object { fun nativeOrder() = ByteOrder() } }

class ByteBuffer private constructor(private val n: Int) : Buffer() {
    private val mem = nativeHeap.allocArray<ByteVar>(n)
    private var at = 0
    override val ptr: COpaquePointer get() = mem
    fun order(o: ByteOrder) = this
    fun capacity() = n
    fun clear(): ByteBuffer { at = 0; return this }
    fun position(p: Int): ByteBuffer { at = p; return this }
    fun put(b: Byte): ByteBuffer { mem[at++] = b; return this }
    fun put(b: ByteArray): ByteBuffer { b.forEach { mem[at++] = it }; return this }
    operator fun get(i: Int) = mem[i]
    fun asFloatBuffer() = FloatBuffer(this, mem.reinterpret())
    companion object { fun allocateDirect(n: Int) = ByteBuffer(n) }
}

class FloatBuffer(@Suppress("unused") private val owner: ByteBuffer, private val mem: CPointer<FloatVar>) : Buffer() {
    override val ptr: COpaquePointer get() = mem
    fun put(a: FloatArray): FloatBuffer { a.forEachIndexed { i, v -> mem[i] = v }; return this }
    fun position(p: Int): FloatBuffer = this
}
