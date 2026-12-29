@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.util.zip

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.ZLIB_VERSION
import platform.zlib.Z_DEFAULT_COMPRESSION
import platform.zlib.Z_FINISH
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.deflate
import platform.zlib.deflateEnd
import platform.zlib.deflateInit_
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit_
import platform.zlib.z_stream

class Deflater(internal val level: Int = Z_DEFAULT_COMPRESSION)

class DeflaterOutputStream(private val to: OutputStream, d: Deflater = Deflater()) : OutputStream() {
    private val z = nativeHeap.alloc<z_stream>().apply { zalloc = null; zfree = null; opaque = null }
    private val out = ByteArray(1 shl 16)
    private var open = true

    init {
        check(deflateInit_(z.ptr, d.level, ZLIB_VERSION, sizeOf<z_stream>().toInt()) == Z_OK)
    }

    override fun write(b: ByteArray, at: Int, n: Int) { if (n > 0) b.usePinned { run(it.addressOf(at).reinterpret(), n, Z_NO_FLUSH) } }

    private fun run(from: kotlinx.cinterop.CPointer<kotlinx.cinterop.UByteVar>?, n: Int, mode: Int) {
        z.next_in = from
        z.avail_in = n.convert()
        out.usePinned { o ->
            do {
                z.next_out = o.addressOf(0).reinterpret()
                z.avail_out = out.size.convert()
                val r = deflate(z.ptr, mode)
                if (r != Z_OK && r != Z_STREAM_END) break
                to.write(out, 0, out.size - z.avail_out.toInt())
            } while (z.avail_out == 0u)
        }
    }

    override fun close() {
        if (!open) return
        open = false
        run(null, 0, Z_FINISH)
        deflateEnd(z.ptr)
        nativeHeap.free(z.ptr)
        to.close()
    }
}

class InflaterInputStream(private val from: InputStream) : InputStream() {
    private val z = nativeHeap.alloc<z_stream>().apply { zalloc = null; zfree = null; opaque = null; next_in = null; avail_in = 0u }
    private val held = ByteArray(1 shl 16)
    private var at = 0
    private var size = 0
    private var ended = false
    private var open = true

    init {
        check(inflateInit_(z.ptr, ZLIB_VERSION, sizeOf<z_stream>().toInt()) == Z_OK)
    }

    override fun read(b: ByteArray, at: Int, n: Int): Int {
        if (ended) return -1
        if (n == 0) return 0
        while (true) {
            if (this.at >= size) {
                size = from.read(held)
                this.at = 0
                if (size <= 0) throw IOException("Datos comprimidos incompletos")
            }
            val got = held.usePinned { i ->
                b.usePinned { o ->
                    z.next_in = i.addressOf(this.at).reinterpret()
                    z.avail_in = (size - this.at).convert()
                    z.next_out = o.addressOf(at).reinterpret()
                    z.avail_out = n.convert()
                    val r = inflate(z.ptr, Z_NO_FLUSH)
                    if (r == Z_STREAM_END) ended = true else if (r != Z_OK) throw IOException("Datos comprimidos dañados ($r)")
                    this.at = size - z.avail_in.toInt()
                    n - z.avail_out.toInt()
                }
            }
            if (got > 0) return got
            if (ended) return -1
        }
    }

    override fun close() {
        if (!open) return
        open = false
        inflateEnd(z.ptr)
        nativeHeap.free(z.ptr)
        from.close()
    }
}
