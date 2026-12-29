@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER")
package android.opengl

import android.graphics.Bitmap
import java.nio.Buffer
import kotlinx.cinterop.*
import platform.gles3.*

/** Las 50 funciones de OpenGL ES 3 que usa el motor, conectadas a las de iOS. */
object GLES30 {
    val GL_BLEND = platform.gles3.GL_BLEND.toInt()
    val GL_CLAMP_TO_EDGE = platform.gles3.GL_CLAMP_TO_EDGE.toInt()
    val GL_COLOR_ATTACHMENT0 = platform.gles3.GL_COLOR_ATTACHMENT0.toInt()
    val GL_COMPILE_STATUS = platform.gles3.GL_COMPILE_STATUS.toInt()
    val GL_DEPTH_TEST = platform.gles3.GL_DEPTH_TEST.toInt()
    val GL_FLOAT = platform.gles3.GL_FLOAT.toInt()
    val GL_FRAGMENT_SHADER = platform.gles3.GL_FRAGMENT_SHADER.toInt()
    val GL_FRAMEBUFFER = platform.gles3.GL_FRAMEBUFFER.toInt()
    val GL_FRAMEBUFFER_BINDING = platform.gles3.GL_FRAMEBUFFER_BINDING.toInt()
    val GL_FRAMEBUFFER_COMPLETE = platform.gles3.GL_FRAMEBUFFER_COMPLETE.toInt()
    val GL_HALF_FLOAT = platform.gles3.GL_HALF_FLOAT.toInt()
    val GL_LINEAR = platform.gles3.GL_LINEAR.toInt()
    val GL_LINEAR_MIPMAP_LINEAR = platform.gles3.GL_LINEAR_MIPMAP_LINEAR.toInt()
    val GL_LINK_STATUS = platform.gles3.GL_LINK_STATUS.toInt()
    val GL_PACK_ALIGNMENT = platform.gles3.GL_PACK_ALIGNMENT.toInt()
    val GL_RG = platform.gles3.GL_RG.toInt()
    val GL_RG8 = platform.gles3.GL_RG8.toInt()
    val GL_RGBA = platform.gles3.GL_RGBA.toInt()
    val GL_RGBA16F = platform.gles3.GL_RGBA16F.toInt()
    val GL_RGBA8 = platform.gles3.GL_RGBA8.toInt()
    val GL_TEXTURE0 = platform.gles3.GL_TEXTURE0.toInt()
    val GL_TEXTURE_2D = platform.gles3.GL_TEXTURE_2D.toInt()
    val GL_TEXTURE_2D_ARRAY = platform.gles3.GL_TEXTURE_2D_ARRAY.toInt()
    val GL_TEXTURE_MAG_FILTER = platform.gles3.GL_TEXTURE_MAG_FILTER.toInt()
    val GL_TEXTURE_MIN_FILTER = platform.gles3.GL_TEXTURE_MIN_FILTER.toInt()
    val GL_TEXTURE_WRAP_S = platform.gles3.GL_TEXTURE_WRAP_S.toInt()
    val GL_TEXTURE_WRAP_T = platform.gles3.GL_TEXTURE_WRAP_T.toInt()
    val GL_TRIANGLES = platform.gles3.GL_TRIANGLES.toInt()
    val GL_TRUE = platform.gles3.GL_TRUE.toInt()
    val GL_UNPACK_ALIGNMENT = platform.gles3.GL_UNPACK_ALIGNMENT.toInt()
    val GL_UNSIGNED_BYTE = platform.gles3.GL_UNSIGNED_BYTE.toInt()
    val GL_VERTEX_SHADER = platform.gles3.GL_VERTEX_SHADER.toInt()
    val GL_RENDERER = platform.gles3.GL_RENDERER.toInt()
    val GL_VERSION = platform.gles3.GL_VERSION.toInt()

    private fun Int.u() = toUInt()
    fun glCreateProgram() = platform.gles3.glCreateProgram().toInt()
    fun glCreateShader(t: Int) = platform.gles3.glCreateShader(t.u()).toInt()
    fun glShaderSource(s: Int, src: String) = memScoped {
        platform.gles3.glShaderSource(s.u(), 1, cValuesOf(src.cstr.ptr), null)
    }
    fun glCompileShader(s: Int) = platform.gles3.glCompileShader(s.u())
    fun glGetShaderiv(s: Int, k: Int, out: IntArray, o: Int) = out.usePinned { platform.gles3.glGetShaderiv(s.u(), k.u(), it.addressOf(o)) }
    fun glGetProgramiv(s: Int, k: Int, out: IntArray, o: Int) = out.usePinned { platform.gles3.glGetProgramiv(s.u(), k.u(), it.addressOf(o)) }
    fun glGetShaderInfoLog(s: Int) = memScoped { val b = allocArray<ByteVar>(8192); platform.gles3.glGetShaderInfoLog(s.u(), 8192, null, b); b.toKString() }
    fun glGetProgramInfoLog(s: Int) = memScoped { val b = allocArray<ByteVar>(8192); platform.gles3.glGetProgramInfoLog(s.u(), 8192, null, b); b.toKString() }
    fun glAttachShader(p: Int, s: Int) = platform.gles3.glAttachShader(p.u(), s.u())
    fun glLinkProgram(p: Int) = platform.gles3.glLinkProgram(p.u())
    fun glDeleteShader(s: Int) = platform.gles3.glDeleteShader(s.u())
    fun glUseProgram(p: Int) = platform.gles3.glUseProgram(p.u())
    fun glGetUniformLocation(p: Int, n: String) = platform.gles3.glGetUniformLocation(p.u(), n)
    fun glUniform1i(l: Int, v: Int) = platform.gles3.glUniform1i(l, v)
    fun glUniform1f(l: Int, v: Float) = platform.gles3.glUniform1f(l, v)
    fun glUniform2f(l: Int, a: Float, b: Float) = platform.gles3.glUniform2f(l, a, b)
    fun glUniform3f(l: Int, a: Float, b: Float, c: Float) = platform.gles3.glUniform3f(l, a, b, c)
    fun glUniform4f(l: Int, a: Float, b: Float, c: Float, d: Float) = platform.gles3.glUniform4f(l, a, b, c, d)
    fun glUniform1fv(l: Int, n: Int, v: FloatArray, o: Int) = v.usePinned { platform.gles3.glUniform1fv(l, n, it.addressOf(o)) }
    fun glUniform1iv(l: Int, n: Int, v: IntArray, o: Int) = v.usePinned { platform.gles3.glUniform1iv(l, n, it.addressOf(o)) }
    fun glUniform4fv(l: Int, n: Int, v: FloatArray, o: Int) = v.usePinned { platform.gles3.glUniform4fv(l, n, it.addressOf(o)) }
    fun glUniformMatrix3fv(l: Int, n: Int, t: Boolean, v: FloatArray, o: Int) =
        v.usePinned { platform.gles3.glUniformMatrix3fv(l, n, (if (t) 1 else 0).toUByte(), it.addressOf(o)) }

    private inline fun gen(n: Int, out: IntArray, o: Int, f: (CPointer<UIntVar>) -> Unit) = memScoped {
        val a = allocArray<UIntVar>(n)
        f(a)
        for (i in 0 until n) out[o + i] = a[i].toInt()
    }
    private inline fun del(n: Int, ids: IntArray, o: Int, f: (CPointer<UIntVar>) -> Unit) = memScoped {
        val a = allocArray<UIntVar>(n)
        for (i in 0 until n) a[i] = ids[o + i].toUInt()
        f(a)
    }
    fun glGenTextures(n: Int, out: IntArray, o: Int) = gen(n, out, o) { platform.gles3.glGenTextures(n, it) }
    fun glGenFramebuffers(n: Int, out: IntArray, o: Int) = gen(n, out, o) { platform.gles3.glGenFramebuffers(n, it) }
    fun glGenVertexArrays(n: Int, out: IntArray, o: Int) = gen(n, out, o) { platform.gles3.glGenVertexArrays(n, it) }
    fun glDeleteTextures(n: Int, ids: IntArray, o: Int) = del(n, ids, o) { platform.gles3.glDeleteTextures(n, it) }
    fun glDeleteFramebuffers(n: Int, ids: IntArray, o: Int) = del(n, ids, o) { platform.gles3.glDeleteFramebuffers(n, it) }
    fun glBindTexture(t: Int, id: Int) = platform.gles3.glBindTexture(t.u(), id.u())
    fun glActiveTexture(t: Int) = platform.gles3.glActiveTexture(t.u())
    fun glTexParameteri(t: Int, k: Int, v: Int) = platform.gles3.glTexParameteri(t.u(), k.u(), v)
    fun glPixelStorei(k: Int, v: Int) = platform.gles3.glPixelStorei(k.u(), v)
    fun glGenerateMipmap(t: Int) = platform.gles3.glGenerateMipmap(t.u())
    fun glTexImage2D(t: Int, lv: Int, i: Int, w: Int, h: Int, b: Int, f: Int, ty: Int, d: Buffer?) =
        platform.gles3.glTexImage2D(t.u(), lv, i, w, h, b, f.u(), ty.u(), d?.ptr)
    fun glTexStorage3D(t: Int, n: Int, i: Int, w: Int, h: Int, d: Int) = platform.gles3.glTexStorage3D(t.u(), n, i.u(), w, h, d)
    fun glTexSubImage3D(t: Int, lv: Int, x: Int, y: Int, z: Int, w: Int, h: Int, d: Int, f: Int, ty: Int, b: Buffer) =
        platform.gles3.glTexSubImage3D(t.u(), lv, x, y, z, w, h, d, f.u(), ty.u(), b.ptr)
    fun glBindFramebuffer(t: Int, id: Int) = platform.gles3.glBindFramebuffer(t.u(), id.u())
    fun glFramebufferTexture2D(t: Int, a: Int, tt: Int, id: Int, lv: Int) = platform.gles3.glFramebufferTexture2D(t.u(), a.u(), tt.u(), id.u(), lv)
    fun glCheckFramebufferStatus(t: Int) = platform.gles3.glCheckFramebufferStatus(t.u()).toInt()
    fun glViewport(x: Int, y: Int, w: Int, h: Int) = platform.gles3.glViewport(x, y, w, h)
    fun glBindVertexArray(id: Int) = platform.gles3.glBindVertexArray(id.u())
    fun glDisable(k: Int) = platform.gles3.glDisable(k.u())
    fun glDrawArrays(m: Int, a: Int, n: Int) = platform.gles3.glDrawArrays(m.u(), a, n)
    fun glGetIntegerv(k: Int, out: IntArray, o: Int) = out.usePinned { platform.gles3.glGetIntegerv(k.u(), it.addressOf(o)) }
    fun glReadPixels(x: Int, y: Int, w: Int, h: Int, f: Int, ty: Int, b: Buffer) = platform.gles3.glReadPixels(x, y, w, h, f.u(), ty.u(), b.ptr)
    fun text(k: Int) = platform.gles3.glGetString(k.u())?.reinterpret<ByteVar>()?.toKString().orEmpty()
}

object GLUtils {
    fun texImage2D(t: Int, lv: Int, b: Bitmap, border: Int) = b.rgba().usePinned {
        platform.gles3.glTexImage2D(t.toUInt(), lv, GLES30.GL_RGBA8, b.width, b.height, 0, GLES30.GL_RGBA.toUInt(), GLES30.GL_UNSIGNED_BYTE.toUInt(), it.addressOf(0))
    }
    fun texSubImage2D(t: Int, lv: Int, x: Int, y: Int, b: Bitmap) = b.rgba().usePinned {
        platform.gles3.glTexSubImage2D(t.toUInt(), lv, x, y, b.width, b.height, GLES30.GL_RGBA.toUInt(), GLES30.GL_UNSIGNED_BYTE.toUInt(), it.addressOf(0))
    }
}

/** EGL no existe en iOS: el contexto es un EAGLContext. */
class EGLConfig
class EGLDisplay
class EGLSurface
class EGLContext(val gl: platform.EAGL.EAGLContext?)
object EGL14 {
    val EGL_DEFAULT_DISPLAY = 0; val EGL_RENDERABLE_TYPE = 0; val EGL_SURFACE_TYPE = 0; val EGL_PBUFFER_BIT = 0
    val EGL_RED_SIZE = 0; val EGL_GREEN_SIZE = 0; val EGL_BLUE_SIZE = 0; val EGL_NONE = 0; val EGL_CONTEXT_CLIENT_VERSION = 0
    val EGL_WIDTH = 0; val EGL_HEIGHT = 0
    val EGL_NO_CONTEXT = EGLContext(null)
    val EGL_NO_SURFACE = EGLSurface()
    fun eglGetDisplay(d: Int) = EGLDisplay()
    fun eglInitialize(d: EGLDisplay, a: IntArray, i: Int, b: IntArray, j: Int) = true
    fun eglChooseConfig(d: EGLDisplay, a: IntArray, i: Int, c: Array<EGLConfig?>, j: Int, n: Int, m: IntArray, k: Int) = true
    fun eglCreateContext(d: EGLDisplay, c: EGLConfig?, s: EGLContext, a: IntArray, i: Int) =
        EGLContext(platform.EAGL.EAGLContext(platform.EAGL.kEAGLRenderingAPIOpenGLES3))
    fun eglCreatePbufferSurface(d: EGLDisplay, c: EGLConfig?, a: IntArray, i: Int) = EGLSurface()
    fun eglMakeCurrent(d: EGLDisplay, a: EGLSurface, b: EGLSurface, c: EGLContext) = platform.EAGL.EAGLContext.setCurrentContext(c.gl)
    fun eglDestroySurface(d: EGLDisplay, s: EGLSurface) = true
    fun eglDestroyContext(d: EGLDisplay, c: EGLContext) = true
}
