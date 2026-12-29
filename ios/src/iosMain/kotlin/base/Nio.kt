@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.nio

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.get
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
import kotlin.native.ref.createCleaner
import platform.posix.memcpy

/** Memoria nativa que se libera sola cuando nadie la usa. */
internal class Memory(val size: Int) {
    val at: CPointer<ByteVar> = nativeHeap.allocArray<ByteVar>(maxOf(size, 1)).also { app.celaje.base.Pressure.took(size.toLong()) }
    @Suppress("unused") private val cleaner = createCleaner(at) { nativeHeap.free(it) }
}

abstract class Buffer {
    abstract val ptr: COpaquePointer
}

class ByteOrder private constructor() {
    companion object {
        private val native = ByteOrder()
        fun nativeOrder() = native
    }
}

class ByteBuffer private constructor(internal val memory: Memory) : Buffer() {
    private var at = 0
    override val ptr: COpaquePointer get() = memory.at
    fun order(o: ByteOrder) = this
    fun capacity() = memory.size
    fun clear(): ByteBuffer { at = 0; return this }
    fun position(p: Int): ByteBuffer { at = p; return this }
    fun put(b: Byte): ByteBuffer { memory.at[at++] = b; return this }
    fun put(b: ByteArray): ByteBuffer {
        require(at + b.size <= memory.size)
        if (b.isNotEmpty()) b.usePinned { memcpy(memory.at + at, it.addressOf(0), b.size.convert()) }
        at += b.size
        return this
    }

    operator fun get(i: Int) = memory.at[i]
    fun asFloatBuffer() = FloatBuffer(memory)

    companion object { fun allocateDirect(n: Int) = ByteBuffer(Memory(n)) }
}

class FloatBuffer internal constructor(private val memory: Memory) : Buffer() {
    private val f: CPointer<FloatVar> = memory.at.reinterpret()
    private val size = memory.size / 4
    private var at = 0
    override val ptr: COpaquePointer get() = f
    fun put(a: FloatArray): FloatBuffer {
        require(at + a.size <= size)
        if (a.isNotEmpty()) a.usePinned { memcpy(f + at, it.addressOf(0), (a.size * 4).convert()) }
        at += a.size
        return this
    }

    fun put(i: Int, v: Float): FloatBuffer { f[i] = v; return this }
    fun get(i: Int): Float { require(i in 0 until size); return f[i] }
    fun get(out: FloatArray): FloatBuffer {
        require(at + out.size <= size)
        if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), f + at, (out.size * 4).convert()) }
        at += out.size
        return this
    }

    fun remaining() = size - at
    fun capacity() = size
    fun position(p: Int): FloatBuffer { at = p; return this }

    companion object {
        fun allocate(n: Int) = FloatBuffer(Memory(n * 4))
        fun wrap(a: FloatArray) = allocate(a.size).apply { put(a); position(0) }
    }
}
