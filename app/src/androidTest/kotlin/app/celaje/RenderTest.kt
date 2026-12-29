package app.celaje

import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.celaje.data.ExportOptions
import app.celaje.data.Photos
import app.celaje.model.Edit
import app.celaje.model.Heal
import app.celaje.model.Params
import app.celaje.render.Device
import app.celaje.ui.Export
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Las pruebas del motor en Android. Las que también valen para iOS están en RenderChecks. */
@RunWith(AndroidJUnit4::class)
class RenderTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as ContraluzApp
    private val out = File(app.getExternalFilesDir(null), "shots/motor").apply { mkdirs() }
    private val checks = RenderChecks(app, out) { inst.context.assets.open(it) }

    @Test fun withoutEditsThePhotoIsUntouched() = checks.withoutEditsThePhotoIsUntouched()
    @Test fun cropAndSizeAreRespected() = checks.cropAndSizeAreRespected()
    @Test fun aCropPastTheEdgeLeavesNoLine() = checks.aCropPastTheEdgeLeavesNoLine()
    @Test fun sceneIsDetectedAndBackgroundBlurs() = checks.sceneIsDetectedAndBackgroundBlurs()
    @Test fun masksAndHealsRender() = checks.masksAndHealsRender()
    @Test fun combinedMasksRender() = checks.combinedMasksRender()
    @Test fun masksFollowThinBranchesAndCanGrow() = checks.masksFollowThinBranchesAndCanGrow()
    @Test fun colorInsideAMaskStaysInside() = checks.colorInsideAMaskStaysInside()
    @Test fun presetsRenderAndExportWorks() = checks.presetsRenderAndExportWorks()
    @Test fun everyAdjustmentRenders() = checks.everyAdjustmentRenders()
    @Test fun mapsAreKept() = checks.mapsAreKept()

    /** Una foto de 50 MP como las de la cámara, girada con EXIF, con todo lo que gasta memoria. */
    @Test
    fun hugePhotoOpensAndExports() {
        val f = File(app.cacheDir, "huge.jpg")
        val big = Bitmap.createScaledBitmap(checks.photo("portrait.jpg"), 8160, 6120, true)
        f.outputStream().use { big.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        big.recycle()
        androidx.exifinterface.media.ExifInterface(f).apply {
            setAttribute("Orientation", "6")
            saveAttributes()
        }
        val u = Uri.fromFile(f)
        val p = Photos.decode(app, u, Device.limits.previewSide)
        assertEquals(Device.limits.previewSide, p.height)
        val e = Edit(heals = listOf(Heal(0.2f, 0.8f, 0.4f, 0.8f, 0.04f))).set(Params.lensBlur, 60f)
        val out = Export.run(app, u, e, ExportOptions(maxSide = 2048))
        val back = Photos.decode(app, out, null)
        assertEquals(2048, back.height)
        checks.keep("render_huge", back)
        app.contentResolver.delete(out, null, null)
        f.delete()
    }

    /** Cada análisis abre y cierra los modelos; la memoria debe volver a su sitio. */
    @Test
    fun analysisCanRepeatWithoutGrowing() {
        val p = checks.photo("cat.jpg")
        repeat(3) { app.scene.analyze(p) }
        System.gc()
        val used = android.os.Debug.getNativeHeapAllocatedSize() shr 20
        android.util.Log.i("ContraluzTest", "Memoria nativa tras tres análisis: $used MB")
        assertTrue("$used MB", used < 700)
    }
}
