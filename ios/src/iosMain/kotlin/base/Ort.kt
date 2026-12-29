@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package ai.onnxruntime

import java.io.File
import java.nio.FloatBuffer
import kotlinx.cinterop.COpaquePointer

// ONNX Runtime es de C++ y Kotlin no lo puede llamar aquí directamente: la app de Xcode le presta el motor con
// OrtBridge (ios/Contraluz/OrtEngine.mm). El resto son los nombres de la biblioteca de Android.

/** Una entrada de números para un modelo. */
class OrtInput(val name: String, val data: COpaquePointer, val count: Long, val shape: List<Long>)

/** Da la memoria donde se escribe cada salida. */
interface OrtSink {
    fun reserve(name: String, count: Long): COpaquePointer
}

interface OrtModel {
    val inputs: List<String>
    val outputs: List<String>

    /** Corre el modelo y devuelve null, o la explicación del fallo. */
    fun run(inputs: List<OrtInput>, outputs: List<String>, sink: OrtSink): String?
    fun close()
}

interface OrtBridge {
    /** Abre un modelo. Con un fallo devuelve null y lo explica en [error]. */
    fun open(path: String, threads: Int, basic: Boolean, arena: Boolean, config: Map<String, String>): OrtModel?
    val error: String?
}

class OrtException(message: String) : Exception(message)

class OrtEnvironment private constructor() {
    fun createSession(path: String, o: OrtSession.SessionOptions): OrtSession {
        val b = checkNotNull(bridge) { "Falta ONNX Runtime" }
        return OrtSession(b.open(File(path).real, o.threads, o.level == OrtSession.SessionOptions.OptLevel.BASIC_OPT, o.arena, o.config) ?: throw OrtException(b.error ?: "No se pudo abrir el modelo"))
    }

    companion object {
        var bridge: OrtBridge? = null
        private val it = OrtEnvironment()
        fun getEnvironment() = it
    }
}

class OrtSession internal constructor(private val model: OrtModel) : AutoCloseable {
    class SessionOptions : AutoCloseable {
        enum class OptLevel { BASIC_OPT, ALL_OPT }

        internal var threads = 1
        internal var level = OptLevel.ALL_OPT
        internal var arena = true
        internal val config = HashMap<String, String>()
        fun setIntraOpNumThreads(n: Int) { threads = n }
        fun setOptimizationLevel(l: OptLevel) { level = l }
        fun addConfigEntry(k: String, v: String) { config[k] = v }
        fun setCPUArenaAllocator(on: Boolean) { arena = on }
        override fun close() {}
    }

    /** Las salidas, en el orden en que se pidieron. */
    class Result internal constructor(private val all: Map<String, OnnxTensor>) : AutoCloseable {
        class Found internal constructor(private val t: OnnxTensor?) { fun get(): Any = t ?: throw NoSuchElementException() }

        operator fun get(i: Int): Any = all.values.elementAt(i)
        operator fun get(name: String) = Found(all[name])
        override fun close() {}
    }

    val inputNames: Set<String> = model.inputs.toSet()
    val outputNames: Set<String> = model.outputs.toSet()

    fun run(inputs: Map<String, OnnxTensor>, outputs: Set<String> = outputNames): Result {
        val out = LinkedHashMap<String, OnnxTensor>()
        val problem = model.run(
            inputs.map { (n, t) -> OrtInput(n, t.floatBuffer.ptr, t.floatBuffer.capacity().toLong(), t.shape) }, outputs.toList(),
            object : OrtSink {
                override fun reserve(name: String, count: Long): COpaquePointer {
                    val b = FloatBuffer.allocate(count.toInt())
                    out[name] = OnnxTensor(b, emptyList())
                    return b.ptr
                }
            },
        )
        if (problem != null) throw OrtException(problem)
        return Result(out)
    }

    override fun close() = model.close()
}

class OnnxTensor internal constructor(val floatBuffer: FloatBuffer, internal val shape: List<Long>) : AutoCloseable {
    override fun close() {}

    companion object {
        fun createTensor(env: OrtEnvironment, data: FloatBuffer, shape: LongArray) = OnnxTensor(data, shape.toList())
    }
}
