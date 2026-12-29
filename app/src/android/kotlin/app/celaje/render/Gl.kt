package app.celaje.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES30
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** Formatos de textura que usa el motor: cómo la guarda la GPU y cómo se le entregan los datos. */
enum class Pixels(val internal: Int, val format: Int, val type: Int) {
    RGBA8(GLES30.GL_RGBA8, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE),
    RGBA16F(GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_FLOAT),
    RG8(GLES30.GL_RG8, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE),
}

/** Shader [name] de assets/shaders, con caché de uniforms. */
class Program(assets: AssetManager, name: String) {
    private val vertex = assets.read("quad.vert")
    private val fragment = HEAD + assets.read("common.glsl") + assets.read("$name.frag")
    private val id: Int = GLES30.glCreateProgram()
    private val locations = HashMap<String, Int>()

    init {
        val v = compile(GLES30.GL_VERTEX_SHADER, vertex)
        val f = compile(GLES30.GL_FRAGMENT_SHADER, fragment)
        GLES30.glAttachShader(id, v)
        GLES30.glAttachShader(id, f)
        GLES30.glLinkProgram(id)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] == GLES30.GL_TRUE) { "Error al enlazar: " + GLES30.glGetProgramInfoLog(id) }
        GLES30.glDeleteShader(v)
        GLES30.glDeleteShader(f)
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES30.glCreateShader(type)
        GLES30.glShaderSource(s, src)
        GLES30.glCompileShader(s)
        val ok = IntArray(1)
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
        check(ok[0] == GLES30.GL_TRUE) { "Error al compilar: " + GLES30.glGetShaderInfoLog(s) }
        return s
    }

    private fun loc(n: String) = locations.getOrPut(n) { GLES30.glGetUniformLocation(id, n) }
    fun use() = GLES30.glUseProgram(id)
    fun i(n: String, v: Int) = GLES30.glUniform1i(loc(n), v)
    fun f(n: String, v: Float) = GLES30.glUniform1f(loc(n), v)
    fun f2(n: String, a: Float, b: Float) = GLES30.glUniform2f(loc(n), a, b)
    fun f3(n: String, a: Float, b: Float, c: Float) = GLES30.glUniform3f(loc(n), a, b, c)
    fun f4(n: String, a: Float, b: Float, c: Float, d: Float) = GLES30.glUniform4f(loc(n), a, b, c, d)
    fun fv(n: String, v: FloatArray) = GLES30.glUniform1fv(loc(n), v.size, v, 0)
    fun iv(n: String, v: IntArray) = GLES30.glUniform1iv(loc(n), v.size, v, 0)
    fun v4(n: String, v: FloatArray) = GLES30.glUniform4fv(loc(n), v.size / 4, v, 0)
    fun m3(n: String, v: FloatArray) = GLES30.glUniformMatrix3fv(loc(n), 1, false, v, 0)

    private companion object {
        const val HEAD = "#version 300 es\nprecision highp float;\nprecision highp int;\nprecision highp sampler2D;\n"
        fun AssetManager.read(n: String) = open("shaders/$n").bufferedReader().use { it.readText() }
    }
}

/** Dibuja el programa en uso sobre toda la superficie enlazada. */
class Quad {
    private val vao = IntArray(1).also { GLES30.glGenVertexArrays(1, it, 0) }[0]

    fun draw() {
        GLES30.glBindVertexArray(vao)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }
}

/** Textura con filtrado lineal y bordes fijos. */
class Tex(private val target: Int = GLES30.GL_TEXTURE_2D) {
    internal val id: Int = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
    var w = 0
        private set
    var h = 0
        private set

    init {
        bind()
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    internal fun bind() = GLES30.glBindTexture(target, id)

    fun bind(unit: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        bind()
    }

    fun bitmap(b: Bitmap, mips: Boolean = false) {
        bind()
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        if (w == b.width && h == b.height) GLUtils.texSubImage2D(target, 0, 0, 0, b) else GLUtils.texImage2D(target, 0, b, 0)
        w = b.width
        h = b.height
        if (mips) mipmaps()
    }

    fun mipmaps() {
        bind()
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glGenerateMipmap(target)
    }

    fun image(nw: Int, nh: Int, p: Pixels, data: java.nio.Buffer?) {
        bind()
        w = nw
        h = nh
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexImage2D(target, 0, p.internal, nw, nh, 0, p.format, p.type, data)
    }

    fun delete() = GLES30.glDeleteTextures(1, intArrayOf(id), 0)
}

/** Pila de texturas cuadradas del mismo tamaño. */
class TexStack(private val side: Int, val count: Int, private val pixels: Pixels) {
    private val tex = Tex(GLES30.GL_TEXTURE_2D_ARRAY)

    init {
        GLES30.glTexStorage3D(GLES30.GL_TEXTURE_2D_ARRAY, 1, pixels.internal, side, side, count)
    }

    fun bind(unit: Int) = tex.bind(unit)

    fun set(layer: Int, data: java.nio.Buffer) {
        tex.bind()
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexSubImage3D(GLES30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, layer, side, side, 1, pixels.format, pixels.type, data)
    }

    fun delete() = tex.delete()
}

/** Donde se dibuja: una textura o la pantalla. */
interface Surface {
    fun bind(w: Int, h: Int)
}

object Screen : Surface {
    override fun bind(w: Int, h: Int) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, w, h)
    }
}

/** Superficie de dibujo fuera de pantalla. */
class Target(private val pixels: Pixels) : Surface {
    val tex = Tex()
    private val fbo = IntArray(1).also { GLES30.glGenFramebuffers(1, it, 0) }[0]

    override fun bind(w: Int, h: Int) {
        if (tex.w != w || tex.h != h) tex.image(w, h, pixels, null)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex.id, 0,
        )
        GLES30.glViewport(0, 0, w, h)
    }

    fun complete() = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE

    /** Copia a [out] lo que se acaba de dibujar, en RGBA de 8 bits. */
    fun read(out: ByteBuffer) {
        GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 1)
        GLES30.glReadPixels(0, 0, tex.w, tex.h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, out)
    }

    fun delete() {
        tex.delete()
        GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
    }
}

fun floatBuffer(a: FloatArray): FloatBuffer =
    ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(a).apply { position(0) }

/** Contexto GL propio, para exportar sin tocar la pantalla. Úsese siempre desde un mismo hilo. */
class OffscreenContext : AutoCloseable {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: android.opengl.EGLContext
    private val surface: android.opengl.EGLSurface

    init {
        val v = IntArray(2)
        check(EGL14.eglInitialize(display, v, 0, v, 1)) { "EGL no disponible" }
        val cfg = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(
            display,
            intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x40, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE,
            ),
            0, cfg, 0, 1, n, 0,
        )
        context = EGL14.eglCreateContext(
            display, cfg[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        surface = EGL14.eglCreatePbufferSurface(
            display, cfg[0], intArrayOf(EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE), 0,
        )
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "No se pudo activar el contexto GL" }
    }

    override fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
    }

    /** Lado de la textura más grande que admite la GPU. */
    fun maxTexture() = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
}
