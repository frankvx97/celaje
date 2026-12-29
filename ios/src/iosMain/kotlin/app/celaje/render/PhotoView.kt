package app.celaje.render

import android.content.Context
import app.celaje.Lock
import app.celaje.hold
import app.celaje.model.Edit
import kotlin.concurrent.Volatile
import kotlin.native.concurrent.ObsoleteWorkersApi
import kotlin.native.concurrent.Worker
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectZero
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Metal.MTLClearColorMake
import platform.Metal.MTLLoadActionClear
import platform.Metal.MTLPixelFormatBGRA8Unorm
import platform.Metal.MTLRenderPassDescriptor
import platform.Metal.MTLStoreActionStore
import platform.Metal.MTLTextureProtocol
import platform.QuartzCore.CAMetalLayer
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIColor
import platform.UIKit.UIScreen
import platform.UIKit.UIView
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/** La vista donde se dibuja la foto. Todo lo que toca Metal corre en su propio hilo. */
class PhotoView(
    context: Context,
    private val onContext: () -> Unit,
    private val onHistogram: (Histogram) -> Unit,
    private val onError: (Throwable) -> Unit,
) {
    private val layer = CAMetalLayer().apply {
        device = Gpu.device as objcnames.protocols.MTLDeviceProtocol?
        pixelFormat = MTLPixelFormatBGRA8Unorm
        framebufferOnly = true
        opaque = true
    }

    /** Lo que se coloca en la pantalla. Los toques los atiende Compose. */
    val view: UIView = Host(layer) { width, height ->
        loop.post {
            w = width
            h = height
            draw()
        }
    }

    private val loop = Loop()
    private var renderer: PhotoRenderer? = null
    private var w = 0
    private var h = 0
    private var histogramFor: Edit? = null
    private var histogramAt = 0L
    private var failed = false

    @Volatile private var histogramPending = false
    @Volatile private var frame: Frame? = null
    @Volatile private var asked = false

    init {
        loop.post {
            try {
                renderer = PhotoRenderer(context.assets)
                post(onContext)
            } catch (e: Throwable) {
                onError(e)
            }
        }
    }

    fun show(f: Frame) {
        if (f == frame) return
        frame = f
        requestRender()
    }

    /** Ejecuta trabajo en el hilo de Metal y luego redibuja. */
    fun withRenderer(block: (PhotoRenderer) -> Unit) {
        loop.post {
            val r = renderer ?: return@post
            try {
                block(r)
            } catch (e: Throwable) {
                onError(e)
            }
        }
        requestRender()
    }

    /** Ejecuta [work] en el hilo de la interfaz. */
    fun post(work: () -> Unit) = dispatch_async(dispatch_get_main_queue(), work)

    /** Al volver a la pantalla se dibuja de nuevo; mientras no se ve, [Loop] se detiene solo. */
    fun onResume() = requestRender()
    fun onPause() {}

    /** La vista salió de la pantalla: suelta su memoria. */
    fun release() = loop.end {
        renderer = null
        Now.clear()
    }

    private fun requestRender() {
        if (asked) return
        asked = true
        loop.post {
            asked = false
            draw()
        }
    }

    private fun draw() = try {
        drawFrame()
        failed = false
    } catch (e: Throwable) {
        // Un cuadro que falla no debe cerrar la app; se avisa una sola vez.
        if (!failed) onError(e)
        failed = true
    }

    private fun drawFrame() {
        if (w <= 0 || h <= 0) return
        val screen = layer.nextDrawable() ?: return
        Now.screen = screen
        val r = renderer
        val f = frame
        val shows = r != null && f != null && r.ready && f.width > 0f
        if (shows) {
            r.draft = f.draft
            r.draw(f.edit, View(-f.left / f.width, -f.top / f.height, w / f.width, h / f.height), f.width, f.height, w, h, Screen, f.showMask, f.original, BACK)
        }
        Now.send { c ->
            if (!shows) {
                val pass = MTLRenderPassDescriptor()
                pass.colorAttachments.objectAtIndexedSubscript(0u).apply {
                    texture = screen.texture as MTLTextureProtocol
                    loadAction = MTLLoadActionClear
                    storeAction = MTLStoreActionStore
                    clearColor = MTLClearColorMake(BACK[0].toDouble(), BACK[1].toDouble(), BACK[2].toDouble(), 1.0)
                }
                c.renderCommandEncoderWithDescriptor(pass)?.endEncoding()
            }
            c.presentDrawable(screen)
        }
        Now.onto = null
        Now.screen = null
        if (!shows) return

        val now = android.os.SystemClock.elapsedRealtime()
        if (histogramFor != f.edit) {
            if (now - histogramAt < HISTOGRAM_MS) {
                if (!histogramPending) {
                    histogramPending = true
                    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, HISTOGRAM_MS * 1_000_000), dispatch_get_main_queue()) {
                        histogramPending = false
                        requestRender()
                    }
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

/** Mantiene la capa de Metal del tamaño de la vista. */
private class Host(private val metal: CAMetalLayer, private val resized: (Int, Int) -> Unit) : UIView(CGRectZero.readValue()) {
    init {
        userInteractionEnabled = false
        backgroundColor = UIColor(red = 0x0D / 255.0, green = 0x0D / 255.0, blue = 0x10 / 255.0, alpha = 1.0)
        layer.addSublayer(metal)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val scale = window?.screen?.scale ?: UIScreen.mainScreen.scale
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        metal.frame = bounds
        metal.contentsScale = scale
        CATransaction.commit()
        bounds.useContents {
            metal.drawableSize = CGSizeMake(size.width * scale, size.height * scale)
            resized((size.width * scale).toInt(), (size.height * scale).toInt())
        }
    }
}

/** Hilo con su lista de tareas. Se detiene mientras la app no está a la vista: ahí iOS no deja usar la GPU. */
@OptIn(ObsoleteWorkersApi::class)
private class Loop {
    private val worker = Worker.start(name = "Contraluz Metal")
    private val lock = Lock()
    private val held = ArrayList<() -> Unit>()
    private var paused = false
    private var ended = false
    private val watching = listOf(
        watch(UIApplicationDidEnterBackgroundNotification) { lock.hold { paused = true } },
        watch(UIApplicationWillEnterForegroundNotification) {
            lock.hold {
                paused = false
                held.forEach(::run)
                held.clear()
            }
        },
    )

    private fun watch(name: String?, work: () -> Unit) =
        NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) { work() }

    private fun run(work: () -> Unit) = worker.executeAfter(0L) { autoreleasepool { work() } }

    fun post(work: () -> Unit) = lock.hold {
        if (ended) return@hold
        if (paused) held += work else run(work)
    }

    fun end(last: () -> Unit) = lock.hold {
        if (ended) return@hold
        ended = true
        held.clear()
        watching.forEach { NSNotificationCenter.defaultCenter.removeObserver(it) }
        run(last)
        worker.requestTermination(processScheduledJobs = true)
        Unit
    }
}
