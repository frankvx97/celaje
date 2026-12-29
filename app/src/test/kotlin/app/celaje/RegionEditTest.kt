package app.celaje

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import app.celaje.ai.ModelInfo
import app.celaje.ai.Recommended
import app.celaje.ai.RegionEdit
import app.celaje.ai.Target
import app.celaje.model.Edit
import app.celaje.model.Heal
import app.celaje.model.Layer
import app.celaje.model.Pt
import app.celaje.model.Stroke
import app.celaje.render.Layers
import app.celaje.render.Plane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class RegionEditTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val w = 1200
    private val h = 900
    private val photo = Bitmap.createBitmap(
        IntArray(w * h) {
            val x = it % w
            val y = it / w
            val v = (125 + 45 * sin(x * 0.02f) + 35 * sin(y * 0.03f + x * 0.006f)).toInt()
            Color.rgb(v, v, v)
        },
        w, h, Bitmap.Config.ARGB_8888,
    )

    private fun zone(vararg s: Stroke) = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888).also {
        Layers.paint(Canvas(it), s.toList(), RectF(0f, 0f, 1f, 1f), 1024f, 768f, w / h.toFloat())
    }

    private val box = Stroke(listOf(Pt(0.4f, 0.4f), Pt(0.6f, 0.4f), Pt(0.6f, 0.6f), Pt(0.4f, 0.6f)), 0.001f, 1f, fill = true)

    /** Imita a un modelo: devuelve la imagen a otro tamaño, algo más clara y con un disco rojo en el centro. */
    private fun fakeModel(b: Bitmap): Bitmap {
        val out = Bitmap.createBitmap((b.width * 1.3f).toInt(), (b.height * 1.3f).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(b, null, Rect(0, 0, out.width, out.height), Paint(Paint.FILTER_BITMAP_FLAG))
        c.drawColor(Color.argb(20, 255, 255, 255))
        c.drawCircle(out.width / 2f, out.height / 2f, out.width * 0.05f, Paint().apply { color = Color.RED })
        return out
    }

    private fun layer(p: RegionEdit.Patch): Layer {
        File(tmp.root, "a.png").outputStream().use { p.image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(tmp.root, "m.png").outputStream().use { p.mask.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Layer(1, "a", "m", "a.png", "m.png", p.window.left, p.window.top, p.window.right, p.window.bottom)
    }

    private fun off(a: Bitmap, b: Bitmap, x: Int, y: Int) = abs(Color.green(a.getPixel(x, y)) - Color.green(b.getPixel(x, y)))

    @Test
    fun onlyTheZoneChanges() {
        val z = zone(box)
        val f = RegionEdit.frame(photo, z, Recommended("a", "A"))
        assertEquals(f.photo.width, f.marked!!.width)
        assertTrue(Color.red(f.marked!!.getPixel(f.photo.width / 2, f.photo.height / 2)) > 240)
        val p = RegionEdit.patch(z, RegionEdit.Reach.Guide, f, fakeModel(f.photo))
        val out = Layers.apply(photo, Edit(layers = listOf(layer(p))), tmp.root)
        assertTrue(Color.red(out.getPixel(w / 2, h / 2)) > 200 && Color.green(out.getPixel(w / 2, h / 2)) < 60)
        for (y in 0 until h step 17) for (x in 0 until w step 17) {
            if (x in 460..740 && y in 340..560) continue
            assertEquals("en $x, $y", photo.getPixel(x, y), out.getPixel(x, y))
        }
        // Dentro de la zona, lo que el modelo no cambió debe quedar igual pese a su cambio de brillo.
        assertTrue("borde ${off(photo, out, 495, 375)}", off(photo, out, 495, 375) < 6)
    }

    /** Un objeto claro sobre fondo oscuro, ubicado con una caja que lo toca: al quitarlo no debe quedar su borde. */
    @Test
    fun removingAnObjectLeavesNoOutline() {
        val dark = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(28, 28, 34)) }
        val post = dark.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(post).drawRect(Rect(540, 360, 660, 600), Paint().apply { color = Color.rgb(215, 215, 220) })
        val z = zone(Target.Box(540f / w, 360f / h, 660f / w, 600f / h).stroke())
        val f = RegionEdit.frame(post, z, Recommended("a", "A"))
        val clean = Bitmap.createBitmap(f.photo.width, f.photo.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(28, 28, 34)) }
        val out = Layers.apply(post, Edit(layers = listOf(layer(RegionEdit.patch(z, RegionEdit.Reach.Guide, f, clean)))), tmp.root)
        for (y in 340..620) for (x in 520..680) assertTrue("en $x, $y: ${off(out, dark, x, y)}", off(out, dark, x, y) <= 4)
    }

    /** Se pinta apenas una parte del cielo: el cambio debe llegar completo hasta el cerro, sin cortes ni tocarlo. */
    @Test
    fun paintIsOnlyAGuide() {
        val edge = { x: Int -> 420 + (60 * sin(x * 0.01f)).toInt() }
        fun view(sky: Int) = Bitmap.createBitmap(IntArray(w * h) { if (it / w < edge(it % w)) sky else photo.getPixel(it % w, it / w) }, w, h, Bitmap.Config.ARGB_8888)
        val burnt = view(Color.rgb(250, 250, 250))
        val blue = view(Color.rgb(90, 140, 220))
        val z = zone(Stroke(listOf(Pt(0.2f, 0.2f), Pt(0.8f, 0.2f)), 0.08f, 0.8f))
        val f = RegionEdit.frame(burnt, z, Recommended("a", "A"), RegionEdit.Reach.Guide)
        val answer = Bitmap.createBitmap(blue, f.window.left, f.window.top, f.window.width(), f.window.height())
        val out = Layers.apply(burnt, Edit(layers = listOf(layer(RegionEdit.patch(z, RegionEdit.Reach.Guide, f, answer)))), tmp.root)
        val margin = 70
        for (y in 0 until h step 7) for (x in f.window.left + margin until f.window.right - margin step 7) {
            if (y >= f.window.bottom - margin || abs(y - edge(x)) < 4) continue
            assertTrue("en $x, $y: ${off(out, blue, x, y)}", off(out, blue, x, y) <= 8)
        }
    }

    /** Aunque el modelo retoque a la persona, solo cambia lo demás. */
    @Test
    fun theSubjectIsKept() {
        val z = zone(Stroke(listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 1f), Pt(0f, 1f)), 0.001f, 1f, fill = true))
        val f = RegionEdit.frame(photo, z, Recommended("a", "A"), RegionEdit.Reach.Guide)
        val red = Bitmap.createBitmap(f.photo.width, f.photo.height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val keep = Plane(100, 75, FloatArray(7500) { if (it % 100 in 35..65 && it / 100 in 20..60) 1f else 0f })
        val out = Layers.apply(photo, Edit(layers = listOf(layer(RegionEdit.patch(z, RegionEdit.Reach.Guide, f, red, keep)))), tmp.root)
        assertTrue(off(out, photo, w / 2, h / 2) <= 2)
        assertTrue(Color.red(out.getPixel(100, 100)) - Color.green(out.getPixel(100, 100)) > 150)
    }

    /** Con un cambio de luz, lo que no cambió de contenido toma la luz nueva y conserva su detalle. */
    @Test
    fun theLightChangesEvenly() {
        val z = zone(Stroke(listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 0.4f), Pt(0f, 0.4f)), 0.001f, 1f, fill = true))
        val keep = Plane(100, 75, FloatArray(7500) { if (it % 100 in 40..60 && it / 100 in 20..70) 1f else 0f })
        val f = RegionEdit.frame(photo, z, Recommended("a", "A"), RegionEdit.Reach.Guide, light = true)
        assertEquals(Rect(0, 0, w, h), f.window)
        fun dim(v: Int) = (v * 0.8f - 10).toInt().coerceIn(0, 255)
        val person = { x: Int, y: Int -> x in w * 40 / 100..w * 60 / 100 && y >= h * 20 / 75 }
        // El modelo pone un cielo azul, oscurece el resto y desdibuja a la persona.
        val answer = Bitmap.createBitmap(
            IntArray(w * h) {
                val x = it % w
                val y = it / w
                val v = dim(Color.red(photo.getPixel(x, y)))
                if (y < h * 0.4f && !person(x, y)) Color.rgb(40, 90, 220) else if (person(x, y)) Color.rgb(v + (x / 4 % 2) * 12, v, v) else Color.rgb(v, v, v)
            },
            w, h, Bitmap.Config.ARGB_8888,
        )
        val out = Layers.apply(photo, Edit(layers = listOf(layer(RegionEdit.patch(z, RegionEdit.Reach.Guide, f, answer, keep, photo, keep)))), tmp.root)
        assertTrue(Color.blue(out.getPixel(150, 100)) - Color.red(out.getPixel(150, 100)) > 150)
        // Lo que sí cambió en la persona se respeta.
        val dressed = answer.copy(Bitmap.Config.ARGB_8888, true).also { Canvas(it).drawCircle(w / 2f, 500f, 90f, Paint().apply { color = Color.RED }) }
        val worn = RegionEdit.patch(null, RegionEdit.Reach.Guide, f, dressed, null, photo, keep).image
        val seen = worn.getPixel(w / 2, 500)
        assertTrue("r ${Color.red(seen)} g ${Color.green(seen)}", Color.red(seen) - Color.green(seen) > 150)
        for (p in listOf(100 to 800, 1100 to 600, w / 2 to 450, w / 2 to 800)) {
            val want = dim(Color.red(photo.getPixel(p.first, p.second)))
            assertTrue("en $p", abs(Color.green(out.getPixel(p.first, p.second)) - want) <= 8)
        }
    }

    /** Se protege a la persona que la zona roza, pero no a lo que la zona señala. */
    @Test
    fun onlyABystanderIsSpared() {
        val person = Plane(100, 75, FloatArray(7500) { if (it % 100 in 40..60 && it / 100 in 25..74) 1f else 0f })
        fun box(l: Float, t: Float, r: Float, b: Float) = zone(Stroke(listOf(Pt(l, t), Pt(r, t), Pt(r, b), Pt(l, b)), 0.001f, 1f, fill = true))
        assertTrue(RegionEdit.apart(box(0f, 0f, 0.8f, 0.5f), person))
        assertFalse(RegionEdit.apart(box(0.35f, 0.3f, 0.65f, 1f), person))
        assertFalse(RegionEdit.apart(box(0.42f, 0.4f, 0.58f, 0.6f), person))
    }

    /** Los puntos de partida para refinar: todo el resultado, o sin la persona. */
    @Test
    fun aLayerMaskCanStartOver() {
        val win = RectF(0.25f, 0f, 0.75f, 0.5f)
        val keep = Plane(100, 75, FloatArray(7500) { if (it % 100 < 50) 1f else 0f })
        fun shown(b: Bitmap): Bitmap {
            File(tmp.root, "z${b.hashCode()}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return Layers.mask(Layer(1, "a", "m", "", "z${b.hashCode()}.png", win.left, win.top, win.right, win.bottom), tmp.root, 400, 300)!!
        }
        val all = shown(RegionEdit.layerMask(win, null, null, false))
        assertEquals(255, Color.alpha(all.getPixel(150, 60)))
        assertEquals("el lado que toca el borde de la foto no se desvanece", 255, Color.alpha(all.getPixel(200, 1)))
        assertTrue(Color.alpha(all.getPixel(200, 148)) < 60)
        assertEquals(0, Color.alpha(all.getPixel(50, 60)))
        val some = shown(RegionEdit.layerMask(win, null, keep, true))
        assertEquals(0, Color.alpha(some.getPixel(150, 60)))
        assertEquals(255, Color.alpha(some.getPixel(250, 60)))
    }

    @Test
    fun strictModelsGetAMask() {
        val m = Recommended("a", "A", maskProvider = "x")
        val f = RegionEdit.frame(photo, zone(box), m)
        assertEquals(null, f.marked)
        assertEquals(Color.WHITE, f.mask!!.getPixel(f.mask!!.width / 2, f.mask!!.height / 2))
        assertEquals(Color.BLACK, f.mask!!.getPixel(3, 3))
    }

    @Test
    fun windowGrowsInsideThePhoto() {
        val (ratio, r) = RegionEdit.fit(Rect(0, 100, 300, 360), 1000, 800, listOf("1:1", "16:9"))
        assertEquals("1:1", ratio)
        assertEquals(Rect(0, 80, 300, 380), r)
        // Una tira demasiado larga no cabe en ninguna proporción: se rellena.
        assertEquals("16:9", RegionEdit.fit(Rect(0, 0, 1000, 100), 1000, 500, listOf("1:1", "16:9")).first)
    }

    @Test
    fun wholePhotoWithOddRatioKeepsItsShape() {
        val pano = Bitmap.createScaledBitmap(photo, 1500, 500, true)
        val f = RegionEdit.frame(pano, null, Recommended("a", "A").apply { info = ModelInfo(id, name, ratios = listOf("1:1", "16:9")) })
        assertEquals("16:9", f.ratio)
        assertEquals(16f / 9, f.photo.width / f.photo.height.toFloat(), 0.01f)
        val p = RegionEdit.patch(null, RegionEdit.Reach.Exact, f, f.photo)
        assertEquals(3f, p.image.width / p.image.height.toFloat(), 0.02f)
        assertEquals(RectF(0f, 0f, 1f, 1f), p.window)
    }

    @Test
    fun retouchOpacityAndOrder() {
        val z = zone(box)
        val f = RegionEdit.frame(photo, z, Recommended("a", "A"))
        val l = layer(RegionEdit.patch(z, RegionEdit.Reach.Exact, f, fakeModel(f.photo)))
        fun center(e: Edit) = Color.red(Layers.apply(photo, e, tmp.root).getPixel(w / 2, h / 2)) - Color.green(Layers.apply(photo, e, tmp.root).getPixel(w / 2, h / 2))
        val full = center(Edit(layers = listOf(l)))
        assertTrue(full > 180)
        assertTrue(center(Edit(layers = listOf(l.copy(opacity = 0.5f)))) in full / 2 - 25..full / 2 + 25)
        assertEquals(0, center(Edit(layers = listOf(l.copy(strokes = listOf(Stroke(listOf(Pt(0.5f, 0.5f)), 0.08f, 0.9f, erase = true)))))))
        val heal = Heal(0.5f, 0.5f, 0.1f, 0.1f, 0.05f, clone = true)
        assertTrue("el parche anterior queda debajo", center(Edit(heals = listOf(heal), layers = listOf(l.copy(heals = 1)))) > 180)
        assertTrue("el posterior, encima", center(Edit(heals = listOf(heal), layers = listOf(l))) < 10)
        assertSame(photo, Layers.apply(photo, Edit(layers = listOf(l.copy(visible = false))), tmp.root))
    }
}
