package app.celaje.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.celaje.ContraluzApp
import app.celaje.MainActivity
import app.celaje.R
import app.celaje.str
import java.util.concurrent.TimeUnit

/** Avisos del sistema y la búsqueda diaria que los alimenta. */
class Notices(private val context: Context) {
    fun allowed() = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /** Corre en cada inicio, así que un rechazo de Android nunca debe cerrar la app: devuelve false. */
    fun schedule(on: Boolean): Boolean = try {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!on) {
            jobs.cancel(JOB)
            true
        } else jobs.getPendingJob(JOB) != null || jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(context, UpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(TimeUnit.DAYS.toMillis(1))
                .setPersisted(true)
                .build(),
        ) == JobScheduler.RESULT_SUCCESS
    } catch (e: RuntimeException) {
        Log.w("Contraluz", "No se pudo programar la búsqueda de versiones", e)
        false
    }

    /** Muestra un aviso que abre el detalle de la versión nueva. Devuelve false si no hay permiso. */
    fun show(title: String, text: String): Boolean {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, str(R.string.notices_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).setAction(MainActivity.SHOW_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return try {
            manager.notify(
                1,
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notice)
                    .setContentTitle(title)
                    .setContentText(text.lineSequence().first())
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
            true
        } catch (e: SecurityException) {
            Log.w("Contraluz", "Sin permiso para avisar", e)
            false
        }
    }

    companion object {
        /** El archivo instalable de cada versión publicada. */
        const val PACKAGE = "contraluz.apk"
        private const val CHANNEL = "updates"
        private const val JOB = 1
    }
}

/** Búsqueda diaria de versiones nuevas con la app cerrada. */
class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val updates = (application as ContraluzApp).updates
        Thread {
            val ok = runCatching { updates.check(force = true); updates.announce() }.isSuccess
            jobFinished(params, !ok)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
