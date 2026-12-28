package app.celaje

import android.app.Application
import android.app.NotificationManager
import android.app.job.JobScheduler
import app.celaje.data.Release
import app.celaje.data.Updates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdatesTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun release(v: String, apk: String = "https://github.com/a/b/releases/download/v$v/contraluz.apk") =
        """{"tag_name":"v$v","html_url":"https://github.com/a/b/releases/tag/v$v","body":"## Novedades\n\n- Uno\n- Dos\n\n## Instalar\n\nTexto",
            "assets":[{"name":"contraluz.apk","size":181000000,"browser_download_url":"$apk"}]}"""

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
        assertNull(Release.parse(release("9.0.0", "https://example.com/contraluz.apk")))
        assertNull(Release.parse("<html>"))
    }

    @Test
    fun checksAtMostOncePerHourAndRemembersTheResult() {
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
