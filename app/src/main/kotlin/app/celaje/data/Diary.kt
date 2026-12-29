package app.celaje.data

import android.content.Context
import app.celaje.BuildConfig
import app.celaje.Lock
import app.celaje.hold
import app.celaje.render.Device
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Una vez que la app terminó. [unexpected] distingue un fallo de un cierre normal. */
class Exit(val at: Long, val unexpected: Boolean, val text: String)

/**
 * Bitácora local de tiempos y fallos. No sale del teléfono: solo se comparte si la persona lo pide.
 * No guarda fotos, nombres de archivo ni claves.
 */
class Diary(private val context: Context) {
    private val lock = Lock()
    private val log = File(context.filesDir, "diary.txt")
    private val crash = File(context.filesDir, "crash.txt")
    private val prefs = context.getSharedPreferences("diary", Context.MODE_PRIVATE)

    /** Motivo del último cierre inesperado que aún no se ha mostrado. */
    val lastCrash: String? = findCrash()

    fun install() = Phone.onCrash { who, e -> runCatching { crash.writeText("${stamp()} $who\n${e.stackTraceToString().take(12_000)}") } }

    fun note(text: String) = lock.hold {
        runCatching {
            if (log.length() > 40_000) log.writeText(log.readText().takeLast(20_000))
            log.appendText("${stamp()} $text\n")
        }
        Unit
    }

    inline fun <T> time(label: String, work: () -> T): T {
        val t = System.nanoTime()
        return work().also { note("$label: ${(System.nanoTime() - t) / 1_000_000} ms") }
    }

    fun report(): String = buildString {
        appendLine("Contraluz ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine(Phone.describe(context))
        appendLine("Trabajo: vista ${Device.limits.previewSide} px, hasta ${(Device.limits.maxPixels / 1e6).toInt()} MP, textura ${Device.maxTexture}")
        appendLine("\nCierres recientes")
        for (e in Phone.exits(context).orEmpty()) appendLine("${stamp(e.at)} ${e.text}")
        if (crash.exists()) appendLine("\nÚltimo error\n${crash.readText()}")
        if (log.exists()) appendLine("\nBitácora\n${log.readText().takeLast(8_000)}")
    }

    /** Marca el inicio de un trabajo nativo; si el proceso muere, la próxima vez se sabrá cuál era. */
    fun enter(job: String) = prefs.edit().putString("job", job).commit()
    fun leave() = prefs.edit().remove("job").commit()

    /** Cuántas veces seguidas esta versión se cerró durante [job]. */
    fun failures(job: String) = if (prefs.getInt("version", 0) == BuildConfig.VERSION_CODE) prefs.getInt("fail_$job", 0) else 0
    fun forgive(job: String) = prefs.edit().remove("fail_$job").apply()

    private fun findCrash(): String? {
        val job = prefs.getString("job", null)
        val exits = Phone.exits(context)
        val last = exits?.firstOrNull()
        // Si el sistema no cuenta cómo terminó la app, un trabajo a medias es la única señal.
        val bad = if (exits != null) last?.unexpected == true else job != null
        val fresh = last == null || last.at > prefs.getLong("seen", 0)
        val edit = prefs.edit().remove("job").putLong("seen", last?.at ?: 0)
        if (prefs.getInt("version", 0) != BuildConfig.VERSION_CODE) {
            // Versión nueva: los fallos de la anterior ya no cuentan.
            for (k in prefs.all.keys) if (k.startsWith("fail_")) edit.remove(k)
            edit.putInt("version", BuildConfig.VERSION_CODE).commit()
            return null
        } else if (bad && fresh && job != null) edit.putInt("fail_$job", prefs.getInt("fail_$job", 0) + 1)
        edit.commit()
        if (!bad || !fresh) return null
        note("La app se cerró: ${last?.text ?: "sin detalle"}, durante ${job ?: "uso normal"}")
        return job ?: "uso"
    }

    private fun stamp(t: Long = System.currentTimeMillis()) = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(t))
}
