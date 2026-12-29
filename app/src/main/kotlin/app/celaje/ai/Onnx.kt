package app.celaje.ai

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import app.celaje.render.Device
import java.io.File

/** Abre los modelos que corren en el teléfono. */
class Onnx(private val context: Context) {
    val env: OrtEnvironment = OrtEnvironment.getEnvironment()

    /** Con [safe] se usa la configuración más conservadora, para reintentar tras un fallo. */
    fun open(name: String, safe: Boolean): OrtSession {
        // Los modelos van comprimidos dentro de la app. Se descomprimen en un archivo de paso, para no cargarlos
        // enteros en la memoria de Java, y se borra al abrirlos: dejar una copia duplicaría lo que ocupa la app.
        val file = File(context.cacheDir, "modelo.onnx")
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(if (safe) 1 else Device.limits.threads)
            setOptimizationLevel(if (safe) OrtSession.SessionOptions.OptLevel.BASIC_OPT else OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Estas rutinas usan SME2 y algunos procesadores solo tienen SME: la app se cerraba con SIGILL.
            addConfigEntry("mlas.disable_kleidiai", "1")
            // Sin arena el pico de memoria baja unos 250 MB y el tiempo no cambia.
            setCPUArenaAllocator(false)
        }
        return options.use {
            try {
                context.assets.open("models/$name").use { i -> file.outputStream().use { o -> i.copyTo(o, 1 shl 18) } }
                env.createSession(file.path, it)
            } finally {
                file.delete()
            }
        }
    }
}
