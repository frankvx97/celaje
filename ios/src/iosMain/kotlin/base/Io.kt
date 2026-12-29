@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.io

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.Foundation.NSHomeDirectory
import platform.posix.FILE
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.closedir
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.mkdir
import platform.posix.opendir
import platform.posix.readdir
import platform.posix.remove
import platform.posix.stat

// Archivos y flujos con los nombres de Java, solo con lo que usa la app.

open class IOException(message: String? = null, cause: Throwable? = null) : Exception(message, cause)
class EOFException : IOException("Fin inesperado del archivo")

/**
 * Archivo o carpeta. iOS cambia de lugar la carpeta de la app en cada actualización, así que lo que está dentro se
 * nombra desde ella: `~/…`. Esos nombres se pueden guardar.
 */
class File(name: String) {
    constructor(dir: File, name: String) : this(dir.path + "/" + name)

    val path: String = name.removePrefix(HOME).let { if (it.length != name.length) "~$it" else name }

    /** Dónde está de verdad. */
    val real: String get() = if (path.startsWith("~")) HOME + path.drop(1) else path
    val name get() = path.substringAfterLast('/')
    val extension get() = name.substringAfterLast('.', "")
    val nameWithoutExtension get() = name.substringBeforeLast('.')

    private inline fun <T> info(read: (stat) -> T): T? = memScoped {
        val s = alloc<stat>()
        if (stat(real, s.ptr) == 0) read(s) else null
    }

    fun exists() = info { true } == true
    fun isDirectory() = info { it.st_mode.toInt() and S_IFMT == S_IFDIR } == true
    fun length() = info { it.st_size } ?: 0L
    fun lastModified() = info { it.st_mtimespec.tv_sec * 1000 + it.st_mtimespec.tv_nsec / 1_000_000 } ?: 0L
    fun delete() = remove(real) == 0
    fun renameTo(to: File) = platform.posix.rename(real, to.real) == 0

    fun mkdirs(): Boolean {
        if (exists()) return false
        val up = path.substringBeforeLast('/', "")
        if (up.isNotEmpty() && up != "~") File(up).mkdirs()
        return mkdir(real, 0x1EDu.convert()) == 0
    }

    fun listFiles(): Array<File>? {
        val d = opendir(real) ?: return null
        val out = ArrayList<File>()
        try {
            while (true) {
                val n = readdir(d)?.pointed?.d_name?.toKString() ?: break
                if (n != "." && n != "..") out += File(this, n)
            }
        } finally {
            closedir(d)
        }
        return out.toTypedArray()
    }

    fun listFiles(keep: (File) -> Boolean): Array<File>? = listFiles()?.filter(keep)?.toTypedArray()
    fun deleteRecursively(): Boolean {
        if (isDirectory()) listFiles()?.forEach { it.deleteRecursively() }
        return delete()
    }

    fun inputStream() = FileInputStream(this)
    fun outputStream() = FileOutputStream(this, false)
    fun readBytes() = inputStream().use { it.readBytes() }
    fun readText() = readBytes().decodeToString()
    fun writeBytes(b: ByteArray) = outputStream().use { it.write(b) }
    fun writeText(s: String) = writeBytes(s.encodeToByteArray())
    fun appendText(s: String) = FileOutputStream(this, true).use { it.write(s.encodeToByteArray()) }

    fun copyTo(to: File) = inputStream().use { i -> to.outputStream().use { o -> i.copyTo(o) } }

    override fun equals(other: Any?) = other is File && path == other.path
    override fun hashCode() = path.hashCode()
    override fun toString() = path

    private companion object {
        val HOME = NSHomeDirectory()
    }
}

abstract class InputStream : AutoCloseable {
    /** Lee hasta [n] bytes en [b]; -1 al final. */
    abstract fun read(b: ByteArray, at: Int, n: Int): Int
    fun read(b: ByteArray) = read(b, 0, b.size)
    override fun close() {}

    fun readBytes(): ByteArray = ByteArrayOutputStream().also { copyTo(it) }.toByteArray()
    fun copyTo(out: OutputStream, size: Int = 1 shl 16): Long {
        val b = ByteArray(size)
        var total = 0L
        while (true) {
            val n = read(b)
            if (n < 0) return total
            out.write(b, 0, n)
            total += n
        }
    }

    fun buffered(): InputStream = BufferedInputStream(this)
    fun bufferedReader() = Reader(this)
}

class Reader(private val from: InputStream) : AutoCloseable {
    fun readText() = from.readBytes().decodeToString()
    override fun close() = from.close()
}

abstract class OutputStream : AutoCloseable {
    abstract fun write(b: ByteArray, at: Int, n: Int)
    fun write(b: ByteArray) = write(b, 0, b.size)
    override fun close() {}
    fun buffered(): OutputStream = BufferedOutputStream(this)
}

class FileInputStream(private val file: File) : InputStream() {
    private var f: kotlinx.cinterop.CPointer<FILE>? = fopen(file.real, "rb") ?: throw IOException("No se puede leer ${file.name}")
    override fun read(b: ByteArray, at: Int, n: Int): Int {
        if (n == 0) return 0
        val got = b.usePinned { fread(it.addressOf(at), 1u, n.convert(), f) }.toInt()
        return if (got == 0) -1 else got
    }

    override fun close() { f?.let(::fclose); f = null }
}

class FileOutputStream(private val file: File, append: Boolean) : OutputStream() {
    private var f: kotlinx.cinterop.CPointer<FILE>? = fopen(file.real, if (append) "ab" else "wb") ?: throw IOException("No se puede escribir ${file.name}")
    override fun write(b: ByteArray, at: Int, n: Int) {
        if (n > 0 && b.usePinned { fwrite(it.addressOf(at), 1u, n.convert(), f) }.toInt() != n) throw IOException("No se pudo escribir ${file.name}")
    }

    override fun close() {
        val open = f ?: return
        f = null
        if (fclose(open) != 0) throw IOException("No se pudo terminar de escribir ${file.name}")
    }
}

class ByteArrayInputStream(private val d: ByteArray) : InputStream() {
    private var at = 0
    override fun read(b: ByteArray, at: Int, n: Int): Int {
        if (this.at >= d.size) return -1
        val k = minOf(n, d.size - this.at)
        d.copyInto(b, at, this.at, this.at + k)
        this.at += k
        return k
    }
}

class ByteArrayOutputStream : OutputStream() {
    private var d = ByteArray(1024)
    private var size = 0
    override fun write(b: ByteArray, at: Int, n: Int) {
        if (size + n > d.size) d = d.copyOf(maxOf(d.size * 2, size + n))
        b.copyInto(d, size, at, at + n)
        size += n
    }

    fun toByteArray() = d.copyOf(size)
}

private class BufferedInputStream(private val from: InputStream) : InputStream() {
    private val d = ByteArray(1 shl 16)
    private var at = 0
    private var size = 0
    override fun read(b: ByteArray, at: Int, n: Int): Int {
        if (this.at >= size) {
            size = from.read(d)
            this.at = 0
            if (size <= 0) { size = 0; return -1 }
        }
        val k = minOf(n, size - this.at)
        d.copyInto(b, at, this.at, this.at + k)
        this.at += k
        return k
    }

    override fun close() = from.close()
}

private class BufferedOutputStream(private val to: OutputStream) : OutputStream() {
    private val d = ByteArray(1 shl 16)
    private var size = 0
    private fun flush() { if (size > 0) to.write(d, 0, size); size = 0 }
    override fun write(b: ByteArray, at: Int, n: Int) {
        if (size + n > d.size) flush()
        if (n > d.size) return to.write(b, at, n)
        b.copyInto(d, size, at, at + n)
        size += n
    }

    override fun close() { flush(); to.close() }
}

/** Números en el mismo orden de bytes que Java. */
class DataInputStream(private val from: InputStream) : AutoCloseable {
    private val b = ByteArray(4)
    fun readFully(out: ByteArray) = fill(out, out.size)
    private fun fill(out: ByteArray, size: Int) {
        var n = 0
        while (n < size) {
            val k = from.read(out, n, size - n)
            if (k < 0) throw EOFException()
            n += k
        }
    }

    private fun byte(i: Int) = b[i].toInt() and 255
    fun readInt(): Int { fill(b, 4); return (byte(0) shl 24) or (byte(1) shl 16) or (byte(2) shl 8) or byte(3) }
    fun readShort(): Short { fill(b, 2); return ((byte(0) shl 8) or byte(1)).toShort() }
    fun readFloat() = Float.fromBits(readInt())
    override fun close() = from.close()
}

class DataOutputStream(private val to: OutputStream) : AutoCloseable {
    private val b = ByteArray(4)
    fun write(d: ByteArray) = to.write(d)
    fun writeInt(v: Int) {
        for (i in 0..3) b[i] = (v ushr (24 - 8 * i)).toByte()
        to.write(b, 0, 4)
    }

    fun writeShort(v: Int) {
        b[0] = (v ushr 8).toByte()
        b[1] = v.toByte()
        to.write(b, 0, 2)
    }

    fun writeFloat(v: Float) = writeInt(v.toRawBits())
    override fun close() = to.close()
}
