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
        // Se abre desde un archivo para no cargar el modelo entero en la memoria de Java.
        val file = File(context.noBackupFilesDir, "models-v1/$name")
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            context.assets.open("models/$name").use { i -> tmp.outputStream().use { i.copyTo(it) } }
            tmp.renameTo(file)
        }
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(if (safe) 1 else Device.limits.threads)
            setOptimizationLevel(if (safe) OrtSession.SessionOptions.OptLevel.BASIC_OPT else OrtSession.SessionOptions.OptLevel.ALL_OPT)
            // Estas rutinas usan SME2 y algunos procesadores solo tienen SME: la app se cerraba con SIGILL.
            addConfigEntry("mlas.disable_kleidiai", "1")
            // Sin arena el pico de memoria baja unos 250 MB y el tiempo no cambia.
            setCPUArenaAllocator(false)
        }
        return options.use { env.createSession(file.path, it) }
    }
}
