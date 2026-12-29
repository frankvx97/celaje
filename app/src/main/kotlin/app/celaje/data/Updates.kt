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
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.celaje.BuildConfig
import app.celaje.ContraluzApp
import app.celaje.MainActivity
import app.celaje.R
import app.celaje.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Una versión publicada en GitHub. */
data class Release(val version: String, val notes: List<String>, val page: String, val bytes: Long) {
    companion object {
        /** Lee la respuesta de GitHub. Devuelve null si no es una versión instalable. */
        fun parse(text: String): Release? = runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            val version = o["tag_name"].text()?.removePrefix("v")?.takeIf { numbers(it) != null } ?: return null
            val apk = (o["assets"] as? JsonArray)?.map { it.jsonObject }?.firstOrNull { it["name"].text()?.endsWith(".apk") == true } ?: return null
            val page = o["html_url"].text()?.takeIf(::trusted) ?: return null
            // Cada novedad es un punto de la lista; ver tools/release.py.
            val notes = o["body"].text().orEmpty().lines().map(String::trim).filter { it.startsWith("- ") }.map { it.drop(2) }
            Release(version, notes, page, (apk["size"] as? JsonPrimitive)?.longOrNull ?: 0)
        }.getOrNull()

        fun newer(a: String, b: String): Boolean {
            val x = numbers(a) ?: return false
            val y = numbers(b) ?: return true
            return x.indices.firstOrNull { x[it] != y[it] }?.let { x[it] > y[it] } ?: false
        }

        private fun numbers(v: String) = v.split('.').map { it.toIntOrNull() ?: return null }.takeIf { it.size == 3 }
        private fun trusted(url: String) = url.startsWith("https://github.com/")
        private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull
    }
}

/** Busca versiones nuevas en GitHub. Solo pregunta cuál es la última: no envía nada del teléfono ni de las fotos. */
class Updates(private val context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** Las pruebas lo cambian para no usar la red. */
    var fetch: () -> String? = ::latest

    /** Versión más reciente que la instalada, si se conoce alguna. */
    var available by mutableStateOf(prefs.getString("latest", null)?.let(::fresh))
        private set

    /** Versión cuyo aviso se cerró en la galería. Sigue visible en Ajustes. */
    var dismissed by mutableStateOf(prefs.getString("dismissed", null))
        private set

    /** Detalle de la versión nueva, abierto en pantalla. */
    var showing by mutableStateOf(false)

    fun dismiss() {
        dismissed = available?.version
        prefs.edit().putString("dismissed", dismissed).apply()
    }

    /** Última consulta que salió bien. No se guarda: cada vez que la app arranca vuelve a preguntar. */
    private var checked: Long? = null

    /**
     * Consulta GitHub y deja en [available] la última versión publicada. Sin [force] espera un par de minutos entre
     * consultas, porque GitHub admite 60 por hora desde una misma conexión. Lanza [IOException] si falla.
     */
    @Synchronized
    fun check(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && checked?.let { now - it < TimeUnit.MINUTES.toMillis(2) } == true) return
        val text = fetch()
        checked = now
        prefs.edit().putString("latest", text).apply()
        available = text?.let(::fresh)
    }

    private fun fresh(text: String) = Release.parse(text)?.takeIf { Release.newer(it.version, BuildConfig.VERSION_NAME) }

    private fun latest(): String? {
        val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "Contraluz")
            return when (val code = c.responseCode) {
                200 -> c.inputStream.use { it.readBytes().decodeToString() }
                404 -> null
                else -> throw IOException("GitHub respondió $code")
            }
        } finally {
            c.disconnect()
        }
    }

    // Aviso diario

    /** Se activa en Ajustes; Android 13 y posteriores piden además un permiso. Si no se puede programar, queda apagado. */
    var notices: Boolean
        get() = prefs.getBoolean("notices", false) && allowed()
        set(on) {
            prefs.edit().putBoolean("notices", on).apply()
            if (!schedule() && on) prefs.edit().putBoolean("notices", false).apply()
        }

    fun allowed() = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /**
     * Deja programada la búsqueda diaria, o la quita si los avisos están apagados. Corre en cada inicio,
     * así que un rechazo de Android nunca debe cerrar la app: devuelve false.
     */
    fun schedule(): Boolean = try {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!notices) {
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

    /** Avisa una sola vez por versión. */
    fun announce() {
        val r = available ?: return
        if (!notices || prefs.getString("announced", null) == r.version) return
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, str(R.string.notices_channel), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).setAction(MainActivity.SHOW_UPDATE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = r.notes.joinToString("\n").ifEmpty { str(R.string.notices_tap) }
        try {
            manager.notify(
                1,
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_notice)
                    .setContentTitle(str(R.string.update_ready, r.version))
                    .setContentText(text.lineSequence().first())
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build(),
            )
            prefs.edit().putString("announced", r.version).apply()
        } catch (e: SecurityException) {
            Log.w("Contraluz", "Sin permiso para avisar", e)
        }
    }

    companion object {
        /** Siempre baja la última versión, aunque la app aún no la conozca. */
        const val DOWNLOAD = "https://github.com/frankvx97/contraluz-app/releases/latest/download/contraluz.apk"

        /** Si el repositorio cambia de nombre, GitHub redirige desde el anterior. */
        private const val REPO = "frankvx97/contraluz-app"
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
