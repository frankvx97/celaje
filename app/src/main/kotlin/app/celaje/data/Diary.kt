package app.celaje.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import app.celaje.BuildConfig
import app.celaje.render.Device
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bitácora local de tiempos y fallos. No sale del teléfono: solo se comparte si la persona lo pide.
 * No guarda fotos, nombres de archivo ni claves.
 */
class Diary(private val context: Context) {
    private val log = File(context.filesDir, "diary.txt")
    private val crash = File(context.filesDir, "crash.txt")
    private val prefs = context.getSharedPreferences("diary", Context.MODE_PRIVATE)

    /** Motivo del último cierre inesperado que aún no se ha mostrado. */
    val lastCrash: String? = findCrash()

    fun install() {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { crash.writeText("${stamp()} hilo ${t.name}\n${e.stackTraceToString().take(12_000)}") }
            next?.uncaughtException(t, e)
        }
    }

    @Synchronized
    fun note(text: String) {
        runCatching {
            if (log.length() > 40_000) log.writeText(log.readText().takeLast(20_000))
            log.appendText("${stamp()} $text\n")
        }
    }

    inline fun <T> time(label: String, work: () -> T): T {
        val t = System.nanoTime()
        return work().also { note("$label: ${(System.nanoTime() - t) / 1_000_000} ms") }
    }

    fun report(): String = buildString {
        appendLine("Contraluz ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.HARDWARE}")
        val m = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        appendLine("Memoria libre ${m.availMem shr 20} de ${m.totalMem shr 20} MB")
        appendLine("Trabajo: vista ${Device.limits.previewSide} px, hasta ${(Device.limits.maxPixels / 1e6).toInt()} MP, textura ${Device.maxTexture}")
        appendLine("\nCierres recientes")
        for (e in exits()) appendLine("${stamp(e.timestamp)} motivo ${e.reason}, estado ${e.status}, ${e.pss shr 10} MB, ${e.description.orEmpty()}")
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
        val last = exits().firstOrNull()
        val bad = if (Build.VERSION.SDK_INT >= 30) last != null && unexpected(last) else job != null
        val fresh = last == null || last.timestamp > prefs.getLong("seen", 0)
        val edit = prefs.edit().remove("job").putLong("seen", last?.timestamp ?: 0)
        if (prefs.getInt("version", 0) != BuildConfig.VERSION_CODE) {
            // Versión nueva: los fallos de la anterior ya no cuentan.
            for (k in prefs.all.keys) if (k.startsWith("fail_")) edit.remove(k)
            edit.putInt("version", BuildConfig.VERSION_CODE).commit()
            return null
        } else if (bad && fresh && job != null) edit.putInt("fail_$job", prefs.getInt("fail_$job", 0) + 1)
        edit.commit()
        if (!bad || !fresh) return null
        note("La app se cerró: motivo ${last?.reason}, durante ${job ?: "uso normal"}")
        return job ?: "uso"
    }

    /** Que Android cierre la app en segundo plano para liberar memoria es normal. */
    private fun unexpected(e: ApplicationExitInfo) = e.reason in BAD || e.reason == ApplicationExitInfo.REASON_LOW_MEMORY &&
        e.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE

    private fun exits(): List<ApplicationExitInfo> = if (Build.VERSION.SDK_INT < 30) emptyList() else runCatching {
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 6)
    }.getOrDefault(emptyList())

    private fun stamp(t: Long = System.currentTimeMillis()) = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date(t))

    private companion object {
        val BAD = setOf(
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        )
    }
}
