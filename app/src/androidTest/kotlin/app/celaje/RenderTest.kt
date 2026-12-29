package app.celaje

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.celaje.ai.SkyMatte
import app.celaje.data.ExportOptions
import app.celaje.data.Photos
import app.celaje.model.Crop
import app.celaje.model.Edit
import app.celaje.model.Heal
import app.celaje.model.Mask
import app.celaje.model.MaskKind
import app.celaje.model.MaskOp
import app.celaje.model.Params
import app.celaje.model.Presets
import app.celaje.model.Pt
import app.celaje.model.Stroke
import app.celaje.render.AiMaps
import app.celaje.render.Analysis
import app.celaje.render.AreaCodec
import app.celaje.render.Device
import app.celaje.render.Exporter
import app.celaje.render.OffscreenContext
import app.celaje.render.PhotoRenderer
import app.celaje.render.Plane
import app.celaje.ui.Export
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class RenderTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as ContraluzApp
    private val out = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }

    private fun photo(n: String): Bitmap = inst.context.assets.open(n).use { BitmapFactory.decodeStream(it) }
    private fun keep(n: String, b: Bitmap) = File(out, "$n.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }

    private fun difference(a: Bitmap, b: Bitmap): Float {
        var s = 0L
        var n = 0
        for (y in 0 until minOf(a.height, b.height) step 7) for (x in 0 until minOf(a.width, b.width) step 7) {
            val p = a.getPixel(x, y)
            val q = b.getPixel(x, y)
            for (k in intArrayOf(0, 8, 16)) s += abs((p shr k and 255) - (q shr k and 255))
            n += 3
        }
        return s / n.toFloat()
    }

    @Test
    fun withoutEditsThePhotoIsUntouched() {
        val p = photo("portrait.jpg")
        val r = Exporter.render(app.assets, p, Edit(), null, null)
        assertEquals(p.width, r.width)
        assertEquals(p.height, r.height)
        assertTrue("diferencia ${difference(p, r)}", difference(p, r) < 0.8f)
    }

    @Test
    fun cropAndSizeAreRespected() {
        val p = photo("landscape.jpg")
        val r = Exporter.render(app.assets, p, Edit(crop = Crop(0.25f, 0f, 0.75f, 1f, quarter = 1)), null, 500)
        assertEquals(500, maxOf(r.width, r.height))
        assertEquals(p.height * 0.5f / p.width, r.width / r.height.toFloat(), 0.01f)
    }

    /** Un encuadre guardado que se sale un poco de la foto no deja una línea negra al exportar. */
    @Test
    fun aCropPastTheEdgeLeavesNoLine() {
        val p = Bitmap.createBitmap(2000, 3000, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFB4B4B4.toInt()) }
        val r = Exporter.render(app.assets, p, Edit(crop = Crop(-0.0009f, 0.02f, 0.98f, 1.0009f)), null, null)
        for ((x, y) in listOf(r.width / 2 to r.height - 1, r.width / 2 to 0, 0 to r.height / 2, r.width - 1 to r.height / 2))
            assertTrue("en $x, $y", (r.getPixel(x, y) shr 8 and 255) > 170)
    }

    @Test
    fun sceneIsDetectedAndBackgroundBlurs() {
        val p = photo("portrait.jpg")
        val t = System.currentTimeMillis()
        val ai = app.scene.analyze(p)
        android.util.Log.i("ContraluzTest", "Análisis en ${System.currentTimeMillis() - t} ms")
        fun at(x: Float, y: Float) = ai.subject.d[(y * ai.h).toInt() * ai.w + (x * ai.w).toInt()]
        assertTrue("rostro ${at(0.44f, 0.2f)}", at(0.44f, 0.2f) > 0.8f)
        assertTrue("fondo ${at(0.62f, 0.1f)}", at(0.62f, 0.1f) < 0.2f)
        val r = Exporter.render(app.assets, p, Edit().set(Params.lensBlur, 80f), ai, null)
        keep("render_blur", r)
        assertTrue(difference(p, r) > 1f)
        val face = Bitmap.createBitmap(p, (p.width * 0.38f).toInt(), (p.height * 0.14f).toInt(), 200, 200)
        val same = Bitmap.createBitmap(r, (p.width * 0.38f).toInt(), (p.height * 0.14f).toInt(), 200, 200)
        assertTrue("el rostro cambió ${difference(face, same)}", difference(face, same) < 2.5f)
    }

    @Test
    fun masksAndHealsRender() {
        val p = photo("cat.jpg")
        val e = Edit(
            masks = listOf(
                Mask(1, MaskKind.Radial, "a", a = listOf(0.5f, 0.5f, 0.3f, 0.3f), b = listOf(0f, 0.5f, 0f, 0f), values = mapOf("exposure" to 1.5f)),
                Mask(2, MaskKind.Brush, "b", strokes = listOf(Stroke(listOf(Pt(0.1f, 0.1f), Pt(0.9f, 0.1f)), 0.05f, 0.5f)), values = mapOf("saturation" to -100f)),
            ),
            heals = listOf(Heal(0.2f, 0.8f, 0.4f, 0.8f, 0.04f)),
        )
        val r = Exporter.render(app.assets, p, e, null, null)
        keep("render_masks", r)
        val c = r.getPixel(r.width / 2, r.height / 10)
        assertTrue(abs((c shr 16 and 255) - (c and 255)) < 6)
    }

    /** El mismo círculo combinado con la mitad izquierda, que llega como contorno ya trazado. */
    @Test
    fun combinedMasksRender() {
        val p = photo("cat.jpg")
        var id = 10L
        val circle = Mask(1, MaskKind.Radial, "círculo", a = listOf(0.5f, 0.5f, 0.3f, 0.3f), b = listOf(0f, 0.05f, 0f, 0f), values = mapOf("exposure" to -4f))
        val left = Mask(2, MaskKind.Prompt, "mitad", area = AreaCodec.encode(Plane(64, 64, FloatArray(64 * 64) { if (it % 64 < 32) 1f else 0f })))
        fun light(b: Bitmap, x: Float) = Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width * x).toInt() - 20, b.height / 2 - 20, 40, 40), 1, 1, true)
            .getPixel(0, 0).let { (it shr 16 and 255) + (it shr 8 and 255) + (it and 255) }
        // Dentro del círculo a cada lado, y fuera de él a la izquierda.
        val spots = listOf(0.35f, 0.65f, 0.08f)
        fun darkened(m: Mask) = Exporter.render(app.assets, p, Edit(masks = listOf(m)), null, null).let { r -> spots.map { light(r, it) < light(p, it) * 0.7f } }
        assertEquals(listOf(true, true, false), darkened(circle))
        assertEquals(listOf(false, true, false), darkened(circle.combine(MaskOp.Subtract, left) { id++ }))
        assertEquals(listOf(true, true, true), darkened(circle.combine(MaskOp.Add, left) { id++ }))
        assertEquals(listOf(true, false, false), darkened(circle.combine(MaskOp.Intersect, left) { id++ }))
        assertEquals(listOf(true, false, true), darkened(circle.combine(MaskOp.Subtract, left) { id++ }.copy(invert = true)))
    }

    /** Oscurecer solo el cielo no toca una rama más fina que un píxel del mapa, y expandir mueve el borde. */
    @Test
    fun masksFollowThinBranchesAndCanGrow() {
        val w = 3072
        val photo = Bitmap.createBitmap(w, 1024, Bitmap.Config.ARGB_8888)
        val sky = 0xFF5AA0EB.toInt()
        val branch = 0xFF2C3320.toInt()
        val row = IntArray(w) { if (it % 60 in 30..31) branch else sky }
        for (y in 0 until 1024) photo.setPixels(row, 0, w, 0, y, w, 1)
        val mw = 1024
        val mh = 341
        val px = IntArray(mw * mh).also { Bitmap.createScaledBitmap(photo, mw, mh, true).getPixels(it, 0, mw, 0, 0, mw, mh) }
        val matte = SkyMatte(px, mw, mh)
        val found = matte.refine(Plane(mw, mh, FloatArray(mw * mh) { 1f }), Plane(mw, mh))
        val ai = AiMaps(mw, mh, Plane(mw, mh), Plane(mw, mh), found, 1f, SkyMatte.edge(matte.guide, found))
        val dark = mapOf("exposure" to -4f)
        val r = Exporter.render(app.assets, photo, Edit(masks = listOf(Mask(1, MaskKind.Sky, "Cielo", values = dark))), ai, null)
        keep("render_ramas", Bitmap.createBitmap(r, 1500, 400, 300, 200))
        // Se compara lo que baja cada uno respecto a su propio brillo.
        fun kept(x: Int) = (r.getPixel(x, 512) shr 8 and 255) / (row[x] shr 8 and 255).toFloat()
        assertTrue("cielo ${kept(1560)}", kept(1560) < 0.5f)
        assertTrue("rama ${kept(1530)} ${kept(1531)}", maxOf(kept(1530), kept(1531)) > 0.7f)

        val half = AreaCodec.encode(Plane(64, 64, FloatArray(64 * 64) { if (it % 64 < 32) 1f else 0f }))
        fun edge(grow: Float) = Exporter.render(app.assets, photo, Edit(masks = listOf(Mask(1, MaskKind.Prompt, "mitad", area = half, grow = grow, values = dark))), null, null)
            .let { b -> (0 until w).count { it % 60 == 0 && (b.getPixel(it, 512) shr 8 and 255) < 100 } * 60f / w }
        assertEquals(0.5f, edge(0f), 0.03f)
        assertEquals(0.6f, edge(0.1f), 0.03f)
        assertEquals(0.4f, edge(-0.1f), 0.03f)
    }

    /** Color dentro de una máscara: solo cambia lo que ella abarca, y su miniatura es blanco sobre negro. */
    @Test
    fun colorInsideAMaskStaysInside() {
        val p = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFB05050.toInt()) }
        fun circle(vararg v: Pair<String, Float>) = Edit(
            masks = listOf(Mask(7, MaskKind.Radial, "círculo", a = listOf(0.5f, 0.5f, 0.3f, 0.3f), b = listOf(0f, 0.05f, 0f, 0f), values = mapOf(*v))),
        )
        fun Bitmap.rgb(x: Int, y: Int) = getPixel(x, y).let { Triple(it shr 16 and 255, it shr 8 and 255, it and 255) }
        for ((name, e) in listOf("tono" to circle(Params.localHue.key to 120f), "tinte" to circle(Params.localTintHue.key to 240f, Params.localTint.key to 100f))) {
            val r = Exporter.render(app.assets, p, e, null, null)
            keep("render_$name", r)
            val (r0, _, b0) = r.rgb(5, 5)
            val (r1, _, b1) = r.rgb(300, 200)
            assertTrue("$name fuera: $r0 $b0", abs(r0 - 0xB0) < 5 && abs(b0 - 0x50) < 5)
            assertTrue("$name dentro: $r1 $b1", r1 < r0 - 15 || b1 > b0 + 15)
        }
        val mask = OffscreenContext().use { PhotoRenderer(app.assets).run { setPhoto(p, Analysis.of(p)); maskPreview(circle(), 7, 120) } }
        assertEquals(Triple(255, 255, 255), mask.rgb(mask.width / 2, mask.height / 2))
        assertEquals(Triple(0, 0, 0), mask.rgb(1, 1))
    }

    @Test
    fun presetsRenderAndExportWorks() {
        val p = photo("landscape.jpg")
        for (q in Presets.builtIn) keep("preset_" + q.name.replace(' ', '_'), Exporter.render(app.assets, p, q.applyTo(Edit(), 1f), null, 420))
        val f = File(app.filesDir, "t.jpg").apply { outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        val u = Export.run(app, Uri.fromFile(f), Presets.builtIn[5].applyTo(Edit(), 1f), ExportOptions())
        val back = Photos.decode(app, u, null)
        assertEquals(p.width, back.width)
        app.contentResolver.delete(u, null, null)
    }

    /** Una foto de 50 MP como las de la cámara, girada con EXIF, con todo lo que gasta memoria. */
    @Test
    fun hugePhotoOpensAndExports() {
        val f = File(app.cacheDir, "huge.jpg")
        val big = Bitmap.createScaledBitmap(photo("portrait.jpg"), 8160, 6120, true)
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
        keep("render_huge", back)
        app.contentResolver.delete(out, null, null)
        f.delete()
    }

    /** Cada análisis abre y cierra los modelos; la memoria debe volver a su sitio. */
    @Test
    fun analysisCanRepeatWithoutGrowing() {
        val p = photo("cat.jpg")
        repeat(3) { app.scene.analyze(p) }
        System.gc()
        val used = android.os.Debug.getNativeHeapAllocatedSize() shr 20
        android.util.Log.i("ContraluzTest", "Memoria nativa tras tres análisis: $used MB")
        assertTrue("$used MB", used < 700)
    }
}
