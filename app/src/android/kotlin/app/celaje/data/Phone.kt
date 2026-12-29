package app.celaje.data

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build

/** Una vez que la app terminó. [unexpected] distingue un fallo de un cierre normal. */
class Exit(val at: Long, val unexpected: Boolean, val text: String)

/** Lo que la bitácora pregunta al sistema. */
object Phone {
    fun describe(context: Context): String {
        val m = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        return "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${Build.HARDWARE}\n" +
            "Memoria libre ${m.availMem shr 20} de ${m.totalMem shr 20} MB"
    }

    /** Avisa de un error que va a cerrar la app, con el hilo en el que ocurrió. */
    fun onCrash(report: (String, Throwable) -> Unit) {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            report("hilo ${t.name}", e)
            next?.uncaughtException(t, e)
        }
    }

    /** Los últimos cierres, del más reciente al más antiguo. Null si este teléfono no los cuenta. */
    fun exits(context: Context): List<Exit>? = if (Build.VERSION.SDK_INT < 30) null else runCatching {
        context.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 6).map {
            Exit(it.timestamp, unexpected(it), "motivo ${it.reason}, estado ${it.status}, ${it.pss shr 10} MB, ${it.description.orEmpty()}")
        }
    }.getOrDefault(emptyList())

    /** Que Android cierre la app en segundo plano para liberar memoria es normal. */
    private fun unexpected(e: ApplicationExitInfo) = e.reason in BAD || e.reason == ApplicationExitInfo.REASON_LOW_MEMORY &&
        e.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE

    private val BAD = setOf(
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
    )
}
