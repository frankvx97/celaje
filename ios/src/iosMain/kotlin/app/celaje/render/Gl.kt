package app.celaje.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.native.concurrent.ThreadLocal
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSCondition
import platform.Accelerate.vImageConvert_PlanarFtoPlanar16F
import platform.Accelerate.vImage_Buffer
import platform.Foundation.NSError
import platform.Metal.*
import platform.QuartzCore.CAMetalDrawableProtocol

// Las mismas piezas que el Gl.kt de Android, sobre Metal. Se conserva el modo de trabajar de OpenGL, con un estado
// por hilo, para que PhotoRenderer y Exporter sean los mismos archivos en los dos sistemas.

enum class Pixels(internal val metal: MTLPixelFormat, internal val bytes: Int) {
    RGBA8(MTLPixelFormatRGBA8Unorm, 4),
    RGBA16F(MTLPixelFormatRGBA16Float, 8),
    RG8(MTLPixelFormatRG8Unorm, 2),
}

internal object Gpu {
    val device: MTLDeviceProtocol = checkNotNull(MTLCreateSystemDefaultDevice()) { "Este teléfono no tiene Metal" }
    val queue: MTLCommandQueueProtocol = checkNotNull(device.newCommandQueue())
    val shaders: MTLLibraryProtocol by lazy { checkNotNull(device.newDefaultLibrary()) { "Faltan los shaders de Metal" } }

    /** Filtrado lineal y bordes fijos, con o sin niveles reducidos. */
    fun sampler(mips: Boolean) = if (mips) withMips else plain
    private val plain = make(MTLSamplerMipFilterNotMipmapped)
    private val withMips = make(MTLSamplerMipFilterLinear)
    private fun make(mips: MTLSamplerMipFilter) = device.newSamplerStateWithDescriptor(
        MTLSamplerDescriptor().apply {
            minFilter = MTLSamplerMinMagFilterLinear
            magFilter = MTLSamplerMinMagFilterLinear
            mipFilter = mips
            sAddressMode = MTLSamplerAddressModeClampToEdge
            tAddressMode = MTLSamplerAddressModeClampToEdge
        },
    )

    fun texture(w: Int, h: Int, format: MTLPixelFormat, mips: Boolean = false, layers: Int = 0): MTLTextureProtocol {
        val d = MTLTextureDescriptor.texture2DDescriptorWithPixelFormat(format, w.convert(), h.convert(), mips)
        if (layers > 0) {
            d.textureType = MTLTextureType2DArray
            d.arrayLength = layers.convert()
        }
        d.usage = if (layers > 0) MTLTextureUsageShaderRead else MTLTextureUsageShaderRead or MTLTextureUsageRenderTarget
        return checkNotNull(device.newTextureWithDescriptor(d)) { "Sin memoria para una textura de $w x $h" }
    }

    /** Lo que se lee donde no se enlazó ninguna textura. */
    val empty by lazy { texture(1, 1, MTLPixelFormatRGBA8Unorm).also { zero(it) } }
    val emptyLayers by lazy { texture(1, 1, MTLPixelFormatRGBA8Unorm, layers = 1).also { zero(it) } }
    private fun zero(t: MTLTextureProtocol) = ByteArray(4).usePinned {
        t.replaceRegion(MTLRegionMake2D(0u, 0u, 1u, 1u), 0u, 0u, it.addressOf(0), 4u, 4u)
    }
}

/** iOS no deja usar la GPU mientras la app no está a la vista: lo que se envía entonces espera a que vuelva. */
internal object InSight {
    private val gate = NSCondition()
    private var away = false
    private var last: MTLCommandBufferProtocol? = null

    init {
        fun on(name: String?, work: () -> Unit) = NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) { work() }
        on(UIApplicationDidEnterBackgroundNotification) {
            gate.lock()
            away = true
            gate.unlock()
            // Lo ya enviado termina antes de que iOS cierre el paso.
            last?.waitUntilCompleted()
        }
        on(UIApplicationWillEnterForegroundNotification) {
            gate.lock()
            away = false
            gate.broadcast()
            gate.unlock()
        }
    }

    fun commit(c: MTLCommandBufferProtocol) {
        gate.lock()
        while (away) gate.wait()
        c.commit()
        last = c
        gate.unlock()
    }
}

/** Lo enlazado en este hilo, como el contexto actual de OpenGL. */
@ThreadLocal
internal object Now {
    val units = arrayOfNulls<Tex>(16)
    var program: Program? = null
    var onto: MTLTextureProtocol? = null
    var screen: CAMetalDrawableProtocol? = null
    val live = HashSet<Tex>()
    private var last: MTLCommandBufferProtocol? = null

    inline fun send(work: (MTLCommandBufferProtocol) -> Unit) {
        val c = checkNotNull(Gpu.queue.commandBuffer()) { "Metal no respondió" }
        work(c)
        InSight.commit(c)
        last = c
    }

    /** Espera a que la GPU termine. Hace falta antes de tocar desde aquí algo que ella puede estar usando. */
    fun settle() {
        val c = last ?: return
        last = null
        c.waitUntilCompleted()
        check(c.status != MTLCommandBufferStatusError) { "Metal no pudo dibujar: ${c.error?.localizedDescription}" }
    }

    /** Suelta todo lo que se creó en este hilo. */
    fun clear() {
        runCatching { settle() }
        live.toList().forEach { it.delete() }
        units.fill(null)
        program = null
        onto = null
        screen = null
    }
}

/** Shader [name] traducido a Metal por tools/metal_shaders.py. */
class Program(@Suppress("UNUSED_PARAMETER") assets: AssetManager, private val name: String) {
    private class Field(val at: Int, val step: Int)
    private class Block(size: Int, val fields: Map<String, Field>) {
        val data = ByteArray(size)
    }

    private class Slot(val texture: Int, val layers: Boolean, val sampler: Int)

    private val pipelines = HashMap<MTLPixelFormat, MTLRenderPipelineStateProtocol>()
    private val vertex: Block?
    private val fragment: Block?
    private val slots: Map<String, Slot>
    private val units = HashMap<String, Int>()

    init {
        val (pipeline, info) = build(MTLPixelFormatRGBA8Unorm)
        pipelines[MTLPixelFormatRGBA8Unorm] = pipeline
        vertex = block(info.vertexBindings)
        fragment = block(info.fragmentBindings)
        val all = info.fragmentBindings.map { it as MTLBindingProtocol }
        val samplers = all.filter { it.type == MTLBindingTypeSampler }.associate { it.name to it.index.toInt() }
        slots = all.filter { it.type == MTLBindingTypeTexture }.associate { b ->
            b.name to Slot(b.index.toInt(), (b as MTLTextureBindingProtocol).textureType == MTLTextureType2DArray, samplers["${b.name}Smplr"] ?: -1)
        }
    }

    private fun build(format: MTLPixelFormat): Pair<MTLRenderPipelineStateProtocol, MTLRenderPipelineReflection> = memScoped {
        val d = MTLRenderPipelineDescriptor()
        d.vertexFunction = Gpu.shaders.newFunctionWithName("quad_main")
        d.fragmentFunction = checkNotNull(Gpu.shaders.newFunctionWithName("${name}_main")) { "Falta el shader $name" }
        d.colorAttachments.objectAtIndexedSubscript(0u).pixelFormat = format
        val info = alloc<ObjCObjectVar<MTLRenderPipelineReflection?>>()
        val e = alloc<ObjCObjectVar<NSError?>>()
        val p = Gpu.device.newRenderPipelineStateWithDescriptor(d, MTLPipelineOptionArgumentInfo or MTLPipelineOptionBufferTypeInfo, info.ptr, e.ptr)
        checkNotNull(p) { "Error en el shader $name: ${e.value?.localizedDescription}" } to checkNotNull(info.value)
    }

    private fun block(all: List<*>): Block? {
        val b = all.firstOrNull { (it as MTLBindingProtocol).type == MTLBindingTypeBuffer } as? MTLBufferBindingProtocol ?: return null
        val fields = checkNotNull(b.bufferStructType).members.associate {
            val m = it as MTLStructMember
            m.name to Field(m.offset.toInt(), m.arrayType()?.stride?.toInt() ?: 0)
        }
        return Block(b.bufferDataSize.toInt(), fields)
    }

    /** Escribe [n] datos de 4 bytes. Lo que el shader no usa se ignora, como en OpenGL. */
    private inline fun put(name: String, n: Int, group: Int, bits: (Int) -> Int) {
        for (b in arrayOf(vertex, fragment)) {
            val f = b?.fields?.get(name) ?: continue
            for (i in 0 until n) {
                val at = f.at + i / group * (if (f.step > 0) f.step else group * 4) + i % group * 4
                val v = bits(i)
                if (at + 4 <= b.data.size) for (k in 0..3) b.data[at + k] = (v ushr (8 * k)).toByte()
            }
        }
    }

    fun use() { Now.program = this }
    fun i(n: String, v: Int) { if (n in slots) units[n] = v else put(n, 1, 1) { v } }
    fun f(n: String, v: Float) = put(n, 1, 1) { v.toRawBits() }
    fun f2(n: String, a: Float, b: Float) = put(n, 2, 2) { (if (it == 0) a else b).toRawBits() }
    fun f3(n: String, a: Float, b: Float, c: Float) = put(n, 3, 3) { (if (it == 0) a else if (it == 1) b else c).toRawBits() }
    fun f4(n: String, a: Float, b: Float, c: Float, d: Float) = v4(n, floatArrayOf(a, b, c, d))
    fun iv(n: String, v: IntArray) = put(n, v.size, 1) { v[it] }
    fun v4(n: String, v: FloatArray) = put(n, v.size, 4) { v[it].toRawBits() }

    /** Matriz de 3 x 3 por columnas; Metal guarda cada columna en 16 bytes. */
    fun m3(n: String, v: FloatArray) = put(n, 12, 4) { if (it % 4 == 3) 0 else v[it / 4 * 3 + it % 4].toRawBits() }

    internal fun encode(e: MTLRenderCommandEncoderProtocol, format: MTLPixelFormat) {
        e.setRenderPipelineState(pipelines.getOrPut(format) { build(format).first })
        vertex?.data?.usePinned { e.setVertexBytes(it.addressOf(0), it.get().size.convert(), 0u) }
        fragment?.data?.usePinned { e.setFragmentBytes(it.addressOf(0), it.get().size.convert(), 0u) }
        for ((n, s) in slots) {
            val t = Now.units[units[n] ?: 0]
            e.setFragmentTexture(t?.metal ?: if (s.layers) Gpu.emptyLayers else Gpu.empty, s.texture.convert())
            if (s.sampler >= 0) e.setFragmentSamplerState(Gpu.sampler(t?.mips == true), s.sampler.convert())
        }
    }
}

/** Dibuja el programa en uso sobre toda la superficie enlazada. */
class Quad {
    fun draw() {
        val to = checkNotNull(Now.onto) { "No hay dónde dibujar" }
        Now.send { c ->
            val pass = MTLRenderPassDescriptor()
            pass.colorAttachments.objectAtIndexedSubscript(0u).apply {
                texture = to
                loadAction = MTLLoadActionDontCare
                storeAction = MTLStoreActionStore
            }
            val e = checkNotNull(c.renderCommandEncoderWithDescriptor(pass))
            checkNotNull(Now.program).encode(e, to.pixelFormat)
            e.drawPrimitives(MTLPrimitiveTypeTriangle, 0u, 3u)
            e.endEncoding()
        }
    }
}

/** Textura con filtrado lineal y bordes fijos. */
class Tex internal constructor(private val layers: Int) {
    constructor() : this(0)

    internal var metal: MTLTextureProtocol? = null
        private set
    internal var mips = false
        private set
    var w = 0
        private set
    var h = 0
        private set

    init { Now.live += this }

    fun bind(unit: Int) { Now.units[unit] = this }

    /** Deja lista una textura de este tamaño y formato, la misma si ya servía. */
    internal fun reserve(nw: Int, nh: Int, format: MTLPixelFormat) {
        val t = metal
        if (t != null && w == nw && h == nh && t.pixelFormat == format && (t.mipmapLevelCount > 1u) == (mips && maxOf(nw, nh) > 1)) return
        free()
        metal = Gpu.texture(nw, nh, format, mips, layers)
        w = nw
        h = nh
    }

    fun bitmap(b: Bitmap, mips: Boolean = false) {
        if (mips) this.mips = true
        Now.settle()
        reserve(b.width, b.height, MTLPixelFormatRGBA8Unorm)
        write(b.data, 4)
        if (mips) mipmaps()
    }

    fun mipmaps() {
        val old = checkNotNull(metal)
        mips = true
        if (old.mipmapLevelCount <= 1u && maxOf(w, h) > 1) {
            // Se creó sin niveles: se copia a una que los tiene.
            val t = Gpu.texture(w, h, old.pixelFormat, true, layers)
            Now.send { c ->
                val e = checkNotNull(c.blitCommandEncoder())
                e.copyFromTexture(old, 0u, 0u, t, 0u, 0u, 1u, 1u)
                e.generateMipmapsForTexture(t)
                e.endEncoding()
            }
            free()
            metal = t
        } else if (old.mipmapLevelCount > 1u) Now.send { c ->
            val e = checkNotNull(c.blitCommandEncoder())
            e.generateMipmapsForTexture(old)
            e.endEncoding()
        }
    }

    fun image(nw: Int, nh: Int, p: Pixels, data: Buffer?) {
        Now.settle()
        reserve(nw, nh, p.metal)
        if (data == null) return
        if (p != Pixels.RGBA16F) return write(data.ptr, p.bytes)
        // Los datos llegan en 32 bits y la textura es de 16.
        val half = ByteBuffer.allocateDirect(nw * nh * p.bytes)
        memScoped {
            fun plane(at: COpaquePointer, bytes: Int) = alloc<vImage_Buffer>().apply {
                this.data = at
                width = (nw * 4).convert()
                height = nh.convert()
                rowBytes = (nw * 4 * bytes).convert()
            }.ptr
            check(vImageConvert_PlanarFtoPlanar16F(plane(data.ptr, 4), plane(half.ptr, 2), 0u) == 0L) { "No se pudo convertir la textura" }
        }
        write(half.ptr, p.bytes)
    }

    internal fun write(data: COpaquePointer, bytes: Int, layer: Int = 0) = checkNotNull(metal).replaceRegion(
        MTLRegionMake2D(0u, 0u, w.convert(), h.convert()), 0u, layer.convert(), data, (w * bytes).convert(), (w * h * bytes).convert(),
    )

    /** Devuelve ya la memoria, sin esperar a que Kotlin recoja el objeto. */
    private fun free() {
        val t = metal ?: return
        Now.settle()
        t.setPurgeableState(MTLPurgeableStateEmpty)
        metal = null
    }

    fun delete() {
        free()
        w = 0
        h = 0
        Now.live -= this
        for (i in Now.units.indices) if (Now.units[i] === this) Now.units[i] = null
    }
}

/** Pila de texturas cuadradas del mismo tamaño. */
class TexStack(side: Int, val count: Int, private val pixels: Pixels) {
    private val tex = Tex(count).apply { reserve(side, side, pixels.metal) }

    fun bind(unit: Int) = tex.bind(unit)
    fun set(layer: Int, data: Buffer) {
        Now.settle()
        tex.write(data.ptr, pixels.bytes, layer)
    }

    fun delete() = tex.delete()
}

object Screen : Surface {
    override fun bind(w: Int, h: Int) { Now.onto = checkNotNull(Now.screen).texture as MTLTextureProtocol }
}

/** Superficie de dibujo fuera de pantalla. */
class Target(private val pixels: Pixels) : Surface {
    val tex = Tex()

    override fun bind(w: Int, h: Int) {
        tex.reserve(w, h, pixels.metal)
        Now.onto = tex.metal
    }

    /** Metal siempre puede dibujar en los formatos de [Pixels]. */
    fun complete() = true

    /** Copia a [out] lo que se acaba de dibujar, en RGBA de 8 bits. */
    fun read(out: ByteBuffer) {
        Now.settle()
        check(pixels == Pixels.RGBA8 && out.capacity() >= tex.w * tex.h * 4)
        checkNotNull(tex.metal).getBytes(out.ptr, (tex.w * 4).convert(), MTLRegionMake2D(0u, 0u, tex.w.convert(), tex.h.convert()), 0u)
    }

    fun delete() = tex.delete()
}

/** Trabajo en la GPU para exportar sin tocar la pantalla. Úsese siempre desde un mismo hilo. */
class OffscreenContext : AutoCloseable {
    override fun close() = Now.clear()

    /** Lado de la textura más grande que admite la GPU. */
    fun maxTexture() = if (Gpu.device.supportsFamily(MTLGPUFamilyApple3)) 16384 else 8192
}
