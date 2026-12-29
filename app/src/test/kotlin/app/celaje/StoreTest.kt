package app.celaje

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import app.celaje.data.Store
import app.celaje.model.Edit
import app.celaje.model.Layer
import app.celaje.render.Plane
import app.celaje.render.Relight
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class StoreTest {
    private val store = Store(RuntimeEnvironment.getApplication())
    private val image = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
    private val light = Relight(
        FloatArray(12) { if (it % 5 == 0) 1f else 0f },
        Array(3) { n -> Plane(4, 3, FloatArray(12) { 1f + n / 4f }) }, Array(3) { Plane(4, 3, FloatArray(12) { it.toFloat() }) },
    )

    /** La limpieza conserva la luz de las capas en uso y borra la de las demás. */
    @Test
    fun lightFilesAreKeptWhileInUse() {
        val names = listOf(1L, 2L).map { id -> store.saveLayer(id, image, image) to store.saveLight(id, light) }
        val (files, luz) = names[0]
        val layer = Layer(1, "Luz", "modelo", files.first, files.second, 0f, 0f, 1f, 1f, light = luz)
        store.save(Uri.parse("content://foto/1"), Edit(layers = listOf(layer)), null)
        store.pruneLayers()
        assertEquals(setOf(files.first, files.second, luz), store.layers.list().orEmpty().toSet())
        val back = Relight.load(File(store.layers, store.load(Uri.parse("content://foto/1")).layers[0].light))!!
        for (n in 0..2) {
            assertArrayEquals(light.a[n].d, back.a[n].d, 0.01f)
            assertArrayEquals(light.b[n].d, back.b[n].d, 0.1f)
        }
    }
}
