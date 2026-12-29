package app.celaje

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
import app.celaje.render.Exporter
import app.celaje.render.OffscreenContext
import app.celaje.render.PhotoRenderer
import app.celaje.render.Plane
import app.celaje.ui.Export
import java.io.File
import java.io.InputStream
import kotlin.math.abs

/**
 * Lo que el motor tiene que cumplir en los dos sistemas. Android lo corre con RenderTest y iOS con Checks. Además deja
 * en [out] cada foto revelada, y tools/parity.py compara las de un sistema con las del otro.
 */
class RenderChecks(private val app: ContraluzApp, private val out: File, private val open: (String) -> InputStream) {
    fun photo(n: String): Bitmap = open(n).use { BitmapFactory.decodeStream(it)!! }
    fun keep(n: String, b: Bitmap) = File(out, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private fun assertTrue(what: String, ok: Boolean) { if (!ok) throw AssertionError(what) }
    private fun assertTrue(ok: Boolean) = assertTrue("no se cumple", ok)
    private fun assertEquals(want: Any?, got: Any?) = assertTrue("se esperaba $want y salió $got", want == got)
    private fun assertEquals(want: Float, got: Float, margin: Float) = assertTrue("se esperaba $want y salió $got", abs(want - got) <= margin)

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

    fun withoutEditsThePhotoIsUntouched() {
        val p = photo("portrait.jpg")
        val r = Exporter.render(app.assets, p, Edit(), null, null)
        assertEquals(p.width, r.width)
        assertEquals(p.height, r.height)
        assertTrue("diferencia ${difference(p, r)}", difference(p, r) < 0.8f)
    }

    fun cropAndSizeAreRespected() {
        val p = photo("landscape.jpg")
        val r = Exporter.render(app.assets, p, Edit(crop = Crop(0.25f, 0f, 0.75f, 1f, quarter = 1)), null, 500)
        assertEquals(500, maxOf(r.width, r.height))
        assertEquals(p.height * 0.5f / p.width, r.width / r.height.toFloat(), 0.01f)
    }

    /** Un encuadre guardado que se sale un poco de la foto no deja una línea negra al exportar. */
    fun aCropPastTheEdgeLeavesNoLine() {
        val p = Bitmap.createBitmap(2000, 3000, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFB4B4B4.toInt()) }
        val r = Exporter.render(app.assets, p, Edit(crop = Crop(-0.0009f, 0.02f, 0.98f, 1.0009f)), null, null)
        for ((x, y) in listOf(r.width / 2 to r.height - 1, r.width / 2 to 0, 0 to r.height / 2, r.width - 1 to r.height / 2))
            assertTrue("en $x, $y", (r.getPixel(x, y) shr 8 and 255) > 170)
    }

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
        val ai = AiMaps(mw, mh, Plane(mw, mh), Plane(mw, mh), found, matte.edge(found))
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

    fun presetsRenderAndExportWorks() {
        val p = photo("landscape.jpg")
        for (q in Presets.builtIn) keep("preset_" + q.name.replace(' ', '_'), Exporter.render(app.assets, p, q.applyTo(Edit(), 1f), null, 420))
        val f = File(app.filesDir, "t.jpg").apply { outputStream().use { p.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        val u = Export.run(app, Uri.fromFile(f), Presets.builtIn[5].applyTo(Edit(), 1f), ExportOptions())
        val back = Photos.decode(app, u, null)
        assertEquals(p.width, back.width)
    }

    /** Ajustes de todo tipo, solo para comparar lo que revela cada sistema. */
    fun everyAdjustmentRenders() {
        val p = photo("landscape.jpg")
        val globals = (Params.all.filter { it.key !in listOf(Params.lensBlur.key, Params.focus.key) && !it.key.startsWith("local") })
        // Cada control por su cuenta, a tres cuartos de su recorrido.
        for (q in globals) {
            val base = if (q.key.startsWith("grade.")) Edit(values = mapOf(q.key.dropLast(1) + "s" to 60f)) else if (q.key.startsWith("vig_")) Edit().set(Params.vignette, -60f)
            else if (q.key.startsWith("grain_")) Edit().set(Params.grain, 60f) else if (q.key.startsWith("sharp_")) Edit().set(Params.sharpen, 100f) else Edit()
            keep("ajuste_" + q.key.replace('.', '_'), Exporter.render(app.assets, p, base.set(q, q.min + (q.max - q.min) * 0.75f), null, 420))
        }
        keep("ajuste_girada", Exporter.render(app.assets, p, Edit(crop = Crop(0.1f, 0.1f, 0.9f, 0.8f, angle = 7f, quarter = 1)), null, 420))
    }

    /** La profundidad, el sujeto y el cielo que encuentran los modelos del teléfono. */
    fun mapsAreKept() {
        for (n in listOf("portrait", "landscape")) {
            val ai = app.scene.analyze(photo("$n.jpg"))
            for ((what, plane) in listOf("profundidad" to ai.depth, "sujeto" to ai.subject, "cielo" to ai.sky)) {
                val q = plane ?: continue
                val px = IntArray(q.w * q.h) { i -> (q.d[i].coerceIn(0f, 1f) * 255f + 0.5f).toInt() * 0x10101 or (255 shl 24) }
                keep("mapa_${n}_$what", Bitmap.createBitmap(px, q.w, q.h, Bitmap.Config.ARGB_8888))
            }
        }
    }

    /** Todas, con su nombre. */
    val all: List<Pair<String, () -> Unit>> = listOf(
        "withoutEditsThePhotoIsUntouched" to ::withoutEditsThePhotoIsUntouched,
        "cropAndSizeAreRespected" to ::cropAndSizeAreRespected,
        "aCropPastTheEdgeLeavesNoLine" to ::aCropPastTheEdgeLeavesNoLine,
        "sceneIsDetectedAndBackgroundBlurs" to ::sceneIsDetectedAndBackgroundBlurs,
        "masksAndHealsRender" to ::masksAndHealsRender,
        "combinedMasksRender" to ::combinedMasksRender,
        "masksFollowThinBranchesAndCanGrow" to ::masksFollowThinBranchesAndCanGrow,
        "colorInsideAMaskStaysInside" to ::colorInsideAMaskStaysInside,
        "presetsRenderAndExportWorks" to ::presetsRenderAndExportWorks,
        "everyAdjustmentRenders" to ::everyAdjustmentRenders,
        "mapsAreKept" to ::mapsAreKept,
    )
}
