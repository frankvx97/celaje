package app.celaje.data

import android.content.Context
import app.celaje.background
import kotlin.concurrent.Volatile
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.BackgroundTasks.BGAppRefreshTaskRequest
import platform.BackgroundTasks.BGTaskRequest
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSProcessInfo
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time

/** Avisos del sistema y la búsqueda diaria que los alimenta. */
class Notices(@Suppress("UNUSED_PARAMETER") context: Context) {
    fun allowed(): Boolean {
        var yes = false
        val done = dispatch_semaphore_create(0)
        UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { s ->
            yes = s?.authorizationStatus == UNAuthorizationStatusAuthorized || s?.authorizationStatus == UNAuthorizationStatusProvisional
            dispatch_semaphore_signal(done)
        }
        dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, 1_000_000_000))
        return yes
    }

    /** Pide a iOS que despierte la app más o menos cada día. Devuelve false si no lo permite. */
    fun schedule(on: Boolean): Boolean {
        val tasks = BGTaskScheduler.sharedScheduler
        if (!on) {
            tasks.cancelTaskRequestWithIdentifier(JOB)
            return true
        }
        if (!registered) return false
        if (waiting()) return true
        val request = BGAppRefreshTaskRequest(JOB).apply { earliestBeginDate = NSDate.dateWithTimeIntervalSinceNow(24 * 3600.0) }
        return memScoped {
            val e = alloc<ObjCObjectVar<NSError?>>()
            // El simulador no tiene tareas de fondo. Ahí el aviso sale al abrir la app, que también busca.
            tasks.submitTaskRequest(request, e.ptr) || (NSProcessInfo.processInfo.environment["SIMULATOR_UDID"] != null).also {
                if (!it) android.util.Log.w("Contraluz", "No se pudo programar la búsqueda: ${e.value?.localizedDescription}")
            }
        }
    }

    /** Ya hay una búsqueda pedida. Pedirla otra vez la dejaría para un día después. */
    private fun waiting(): Boolean {
        var yes = false
        val done = dispatch_semaphore_create(0)
        BGTaskScheduler.sharedScheduler.getPendingTaskRequestsWithCompletionHandler { all ->
            yes = all.orEmpty().any { (it as BGTaskRequest).identifier == JOB }
            dispatch_semaphore_signal(done)
        }
        dispatch_semaphore_wait(done, dispatch_time(DISPATCH_TIME_NOW, 1_000_000_000))
        return yes
    }

    /** Muestra un aviso que abre el detalle de la versión nueva. Devuelve false si no hay permiso. */
    fun show(title: String, text: String): Boolean {
        if (!allowed()) return false
        val c = UNMutableNotificationContent().apply {
            setTitle(title)
            setBody(text)
            setSound(UNNotificationSound.defaultSound)
        }
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(UNNotificationRequest.requestWithIdentifier(JOB, c, null), null)
        return true
    }

    companion object {
        /** El archivo instalable de cada versión publicada. */
        const val PACKAGE = "contraluz.ipa"
        private const val JOB = "app.celaje.versiones"
        @Volatile private var registered = false

        /** Dice a iOS qué hacer cuando despierte la app. Tiene que llamarse antes de que termine de abrir. */
        fun register(updates: () -> Updates) {
            registered = BGTaskScheduler.sharedScheduler.registerForTaskWithIdentifier(JOB, null) { task ->
                background {
                    val u = updates()
                    // Cada tarea vale una vez: se deja lista la del día siguiente.
                    u.schedule()
                    val ok = runCatching { u.check(force = true); u.announce() }.isSuccess
                    task?.setTaskCompletedWithSuccess(ok)
                }
            }
        }
    }
}
