package app.celaje.render

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import app.celaje.model.Edit
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Lo que se dibuja en pantalla en un momento dado. */
data class Frame(
    val edit: Edit,
    /** Posición y tamaño en píxeles del encuadre completo dentro de la vista. */
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val showMask: Long? = null,
    val original: Boolean = false,
    /** Se está moviendo algo que cambia el desenfoque: mientras tanto se calcula con menos detalle. */
    val draft: Boolean = false,
)

@SuppressLint("ViewConstructor")
class PhotoView(
    context: Context,
    private val onContext: () -> Unit,
    private val onHistogram: (Histogram) -> Unit,
    private val onError: (String) -> Unit,
) : GLSurfaceView(context), GLSurfaceView.Renderer {
    private var renderer: PhotoRenderer? = null
    private var w = 1
    private var h = 1
    private var histogramFor: Edit? = null
    private var histogramAt = 0L

    @Volatile
    private var histogramPending = false

    @Volatile
    private var frame: Frame? = null

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 0, 0, 0)
        preserveEGLContextOnPause = true
        setRenderer(this)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun show(f: Frame) {
        if (f == frame) return
        frame = f
        requestRender()
    }

    /** Ejecuta trabajo en el hilo GL y luego redibuja. */
    fun withRenderer(block: (PhotoRenderer) -> Unit) {
        queueEvent {
            val r = renderer ?: return@queueEvent
            try {
                block(r)
            } catch (e: Throwable) {
                onError(e.message ?: "Error de render")
            }
        }
        requestRender()
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            renderer = PhotoRenderer(context.assets)
        } catch (e: Throwable) {
            onError(e.message ?: "No se pudo iniciar el motor gráfico")
            return
        }
        post(onContext)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        w = width
        h = height
    }

    private var failed = false

    override fun onDrawFrame(gl: GL10?) = try {
        drawFrame()
        failed = false
    } catch (e: Throwable) {
        // Un cuadro que falla no debe cerrar la app; se avisa una sola vez.
        if (!failed) onError(e.message ?: e.javaClass.simpleName)
        failed = true
    }

    private fun drawFrame() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glClearColor(BACK[0], BACK[1], BACK[2], 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val r = renderer ?: return
        val f = frame ?: return
        if (!r.ready || f.width <= 0f) return
        r.draft = f.draft
        val v = View(-f.left / f.width, (h - f.top) / f.height, w / f.width, -h / f.height)
        r.draw(f.edit, v, f.width, f.height, w, h, 0, f.showMask, f.original, BACK)

        val now = android.os.SystemClock.uptimeMillis()
        if (histogramFor != f.edit) {
            if (now - histogramAt < HISTOGRAM_MS) {
                if (!histogramPending) {
                    histogramPending = true
                    postDelayed({ histogramPending = false; requestRender() }, HISTOGRAM_MS)
                }
                return
            }
            histogramFor = f.edit
            histogramAt = now
            onHistogram(Histogram.of(r.preview(f.edit, 160)))
        }
    }

    companion object {
        /** Leer píxeles detiene la GPU, así que el histograma se refresca unas cinco veces por segundo. */
        private const val HISTOGRAM_MS = 200L
        val BACK = floatArrayOf(0x0D / 255f, 0x0D / 255f, 0x10 / 255f)
    }
}

class Histogram(val r: FloatArray, val g: FloatArray, val b: FloatArray) {
    companion object {
        const val BINS = 64

        fun of(bmp: Bitmap): Histogram {
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val out = Array(3) { FloatArray(BINS) }
            for (c in px) for (k in 0..2) out[k][(c shr (16 - 8 * k) and 255) * BINS / 256]++
            // Se recorta el pico para que un cielo liso no aplaste el resto.
            val peak = out.maxOf { ch -> ch.sortedDescending()[3] }.coerceAtLeast(1f)
            for (ch in out) for (i in ch.indices) ch[i] = (ch[i] / peak).coerceAtMost(1f)
            return Histogram(out[0], out[1], out[2])
        }
    }
}
