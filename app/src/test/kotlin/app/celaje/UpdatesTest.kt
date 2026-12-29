package app.celaje

import android.app.Application
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import app.celaje.data.Release
import app.celaje.data.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdatesTest {
    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun texts() = Texts.init(app)

    private fun release(v: String, page: String = "https://github.com/a/b/releases/tag/v$v") =
        """{"tag_name":"v$v","html_url":"$page","body":"## Novedades\n\n- Uno\n- Dos\n\n## Instalar\n\nTexto",
            "assets":[{"name":"contraluz.apk","size":181000000}]}"""

    @Test
    fun versionsCompareByNumber() {
        assertTrue(Release.newer("0.5.10", "0.5.9"))
        assertTrue(Release.newer("1.0.0", "0.99.99"))
        assertFalse(Release.newer("0.5.0", "0.5.0"))
        assertFalse(Release.newer("0.4.9", "0.5.0"))
    }

    @Test
    fun onlyInstallableReleasesAreRead() {
        val r = Release.parse(release("9.1.0"))!!
        assertEquals("9.1.0", r.version)
        assertEquals(listOf("Uno", "Dos"), r.notes)
        assertEquals(181_000_000L, r.bytes)
        assertNull(Release.parse("""{"tag_name":"v9.0.0","html_url":"https://github.com/a","assets":[]}"""))
        assertNull(Release.parse(release("9.0.0", "https://example.com/v9.0.0")))
        assertNull(Release.parse("<html>"))
    }

    @Test
    fun repeatedChecksAreSpacedAndTheResultIsRemembered() {
        var calls = 0
        val u = Updates(app).apply { fetch = { calls++; release("99.0.0") } }
        u.check()
        u.check()
        assertEquals(1, calls)
        u.check(force = true)
        assertEquals(2, calls)
        u.dismiss()
        assertEquals("99.0.0", Updates(app).available?.version)
        assertEquals("99.0.0", Updates(app).dismissed)
        u.fetch = { release("0.0.1") }
        u.check(force = true)
        assertNull(u.available)
    }

    /** La tarjeta se quedó en la 0.6.2 con la 0.7.0 ya publicada: el resultado guardado valía una hora, también al reabrir. */
    @Test
    fun theLatestReleaseReplacesTheKnownOne() {
        Updates(app).apply { fetch = { release("98.0.0") } }.check()
        val reopened = Updates(app)
        assertEquals("98.0.0", reopened.available?.version)
        reopened.fetch = { release("99.0.0") }
        reopened.check()
        assertEquals("99.0.0", reopened.available?.version)
        // Al volver a la app un rato después también se busca.
        reopened.fetch = { release("99.0.1") }
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 3 * 60_000)
        reopened.check()
        assertEquals("99.0.1", reopened.available?.version)
        // Sin conexión se conserva lo último que se supo.
        reopened.fetch = { throw IOException("sin conexión") }
        assertThrows(IOException::class.java) { reopened.check(force = true) }
        assertEquals("99.0.1", reopened.available?.version)
    }

    /** La 0.5.0 se cerraba al activar el aviso y después en cada inicio. */
    @Test
    fun aRejectedJobNeverStopsTheApp() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val strict = object : ContextWrapper(app) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.JOB_SCHEDULER_SERVICE) throw SecurityException("Sin permiso") else super.getSystemService(name)
        }
        val u = Updates(strict)
        u.notices = true
        assertFalse(u.notices)
        // Así quedó guardado en los teléfonos que lo activaron.
        app.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putBoolean("notices", true).commit()
        assertFalse(Updates(strict).schedule())
        assertTrue(Updates(app).schedule())
        assertEquals(1, app.getSystemService(JobScheduler::class.java).allPendingJobs.size)
    }

    @Test
    fun noticeIsShownOncePerVersion() {
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))
        val jobs = app.getSystemService(JobScheduler::class.java)
        val u = Updates(app).apply { fetch = { release("99.0.0") } }
        u.check()
        u.announce()
        assertEquals(0, shown.allNotifications.size)
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        u.notices = true
        assertEquals(1, jobs.allPendingJobs.size)
        u.announce()
        assertEquals(1, shown.allNotifications.size)
        app.getSystemService(NotificationManager::class.java).cancelAll()
        u.announce()
        assertEquals(0, shown.allNotifications.size)
        u.notices = false
        assertEquals(0, jobs.allPendingJobs.size)
    }
}
