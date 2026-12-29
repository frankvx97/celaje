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
import kotlin.random.Random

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

    private fun layer(p: RegionEdit.Patch, dir: File = tmp.root): Layer {
        File(dir, "a.png").outputStream().use { p.image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(dir, "m.png").outputStream().use { p.mask.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Layer(1, "a", "m", "a.png", "m.png", p.window.left, p.window.top, p.window.right, p.window.bottom, light = p.light?.let { l -> "l.luz".also { l.save(File(dir, it)) } }.orEmpty())
    }

    /** En una carpeta aparte, porque las capas leídas se recuerdan por su ruta. */
    private fun placed(on: Bitmap, p: RegionEdit.Patch) = tmp.newFolder().let { Layers.apply(on, Edit(layers = listOf(layer(p, it))), it) }
    private fun image(color: (Int, Int) -> Int) = Bitmap.createBitmap(IntArray(w * h) { color(it % w, it / w) }, w, h, Bitmap.Config.ARGB_8888)

    /** Una foto con trama fina y colores. */
    private val fine = image { x, y ->
        val k = if ((x / 3 + y / 3) % 2 == 0) 26 else -26
        val v = 120 + (40 * sin(x * 0.01f)).toInt() + k
        if (x in 500..700 && y in 300..600) Color.rgb((v + 60).coerceAtMost(255), v / 2, v / 2) else Color.rgb(v, v, (v * 0.8f).toInt())
    }

    /** Lo que hace un modelo con la foto entera: la devuelve más chica y sin la trama. */
    private fun redrawn(b: Bitmap, color: (Int) -> Int): Bitmap {
        val small = Bitmap.createScaledBitmap(b, w / 8, h / 8, true)
        return Bitmap.createScaledBitmap(Bitmap.createBitmap(IntArray(small.width * small.height) { color(small.getPixel(it % small.width, it / small.width)) }, small.width, small.height, Bitmap.Config.ARGB_8888), w, h, true)
    }

    private fun whole(b: Bitmap, answer: Bitmap, subject: Plane? = null, keep: Plane? = null) =
        RegionEdit.patch(null, RegionEdit.Reach.Guide, RegionEdit.frame(b, null, Recommended("a", "A"), light = true), answer, keep, subject)

    /** Con poca presión el trazo es más fino, no más tenue, y su opacidad no se acumula en los tramos encimados. */
    @Test
    fun lightPressureIsThinNotFaint() {
        fun row(vararg s: Stroke) = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).let { b ->
            Layers.paint(Canvas(b), s.toList(), RectF(0f, 0f, 1f, 1f), 400f, 400f, 1f)
            (0 until 400).map { (b.getPixel(200, it) ushr 24) / 255f }
        }
        val pts = (0..20).map { Pt(0.2f + it * 0.03f, 0.5f) }
        fun line(press: Float, opacity: Float = 1f, erase: Boolean = false) = Stroke(pts, 0.1f, 0.3f, erase, opacity = opacity, press = pts.map { press })
        val light = row(line(0.2f))
        val firm = row(line(1f))
        assertEquals(1f, light[200], 0.02f)
        assertEquals(1f, firm[200], 0.02f)
        assertEquals(0.2f, light.sum() / firm.sum(), 0.04f)
        // La caída es la del trazo parejo.
        val even = row(Stroke(pts, 0.1f, 0.3f))
        assertTrue(even.indices.all { kotlin.math.abs(even[it] - firm[it]) < 0.12f })
        assertEquals(0.5f, row(line(1f, 0.5f))[200], 0.02f)
        assertEquals(0.5f, row(line(1f), line(1f, 0.5f, erase = true))[200], 0.02f)
    }

    /** Si solo cambia la luz, nada se reemplaza por la imagen del modelo, y a tamaño completo se conserva el detalle. */
    @Test
    fun aPureLightChangeKeepsAllTheDetail() {
        val warm = { c: Int -> Color.rgb((Color.red(c) * 1.1f + 8).toInt().coerceAtMost(255), Color.green(c), (Color.blue(c) * 0.8f).toInt()) }
        val p = whole(fine, redrawn(fine, warm))
        val big = Bitmap.createScaledBitmap(fine, w * 2, h * 2, false)
        val out = placed(big, p)
        for ((x, y) in listOf(100 to 100, 900 to 700, 300 to 450)) {
            val (got, want) = Color.green(out.getPixel(x * 2, y * 2)) to Color.green(big.getPixel(x * 2, y * 2))
            assertTrue("detalle en $x, $y: $got, $want", abs(got - want) <= 9)
            assertTrue("luz en $x, $y", abs(Color.blue(out.getPixel(x * 2, y * 2)) - Color.blue(warm(big.getPixel(x * 2, y * 2)))) <= 9)
        }
    }

    /** El blanco y negro mezcla canales: no debe quedar rastro del color. */
    @Test
    fun blackAndWhiteLeavesNoColor() {
        val gray = { c: Int -> (Color.red(c) * 0.3f + Color.green(c) * 0.59f + Color.blue(c) * 0.11f).toInt().let { Color.rgb(it, it, it) } }
        val all = Plane(100, 75, FloatArray(7500) { if (it % 100 in 35..65 && it / 100 in 25..60) 1f else 0f })
        val out = placed(fine, whole(fine, redrawn(fine, gray), all, all))
        for ((x, y) in listOf(100 to 100, 600 to 450, 530 to 330, 900 to 700)) {
            val c = out.getPixel(x, y)
            assertTrue("en $x, $y: ${Integer.toHexString(c)}", maxOf(Color.red(c), Color.green(c), Color.blue(c)) - minOf(Color.red(c), Color.green(c), Color.blue(c)) <= 10)
        }
    }

    /** Aunque la foto se oscurezca mucho, se corrige el corrimiento del modelo y no quedan contornos dobles. */
    @Test
    fun aDarkResultIsStillAligned() {
        val scene = image { x, y -> if ((x / 150 + y / 150) % 2 == 0) Color.rgb(190, 180, 170) else Color.rgb(90, 95, 100) }
        val night = { c: Int -> Color.rgb((Color.red(c) * 0.4f).toInt(), (Color.green(c) * 0.42f).toInt(), (Color.blue(c) * 0.55f).toInt()) }
        val answer = image { x, y -> night(scene.getPixel((x - 12).coerceIn(0, w - 1), (y - 9).coerceIn(0, h - 1))) }
        val out = placed(scene, whole(scene, answer))
        var wrong = 0
        var n = 0
        for (y in 60 until h - 60 step 7) for (x in 60 until w - 60 step 7) { n++; if (abs(Color.green(out.getPixel(x, y)) - Color.green(night(scene.getPixel(x, y)))) > 14) wrong++ }
        assertTrue("$wrong de $n", wrong < n / 50)
    }

    /** Los modelos recortan unos píxeles de la foto: al alinearla, la original no asoma como un marco. */
    @Test
    fun aShiftedResultLeavesNoFrame() {
        val pale = image { x, y -> if (y < 300) Color.rgb(215, 235, 240) else photo.getPixel(x, y) }
        val sky = { x: Int, y: Int -> if (y < 300) Color.rgb(60, 130, 225) else photo.getPixel(x, y) }
        for (d in listOf(3, 6, 14)) {
            val answer = image { x, y -> sky((x + d).coerceAtMost(w - 1), (y + d).coerceAtMost(h - 1)) }
            for (light in listOf(true, false)) {
                val z = if (light) null else zone(Stroke(listOf(Pt(0f, 0f), Pt(1f, 0f), Pt(1f, 0.25f), Pt(0f, 0.25f)), 0.001f, 1f, fill = true))
                val f = RegionEdit.frame(pale, z, Recommended("a", "A"), RegionEdit.Reach.Guide, light)
                val part = Bitmap.createBitmap(answer, f.window.left, f.window.top, f.window.width(), f.window.height())
                val p = RegionEdit.patch(z, RegionEdit.Reach.Guide, f, part)
                val out = placed(pale, p)
                for (i in 0 until w step 40) for (y in 0..20) assertEquals("arriba $d $light en $i, $y", 60f, Color.red(out.getPixel(i, y)).toFloat(), 14f)
                for (y in 0 until 240 step 20) for (x in 0..20) assertEquals("izquierda $d $light en $x, $y", 60f, Color.red(out.getPixel(x, y)).toFloat(), 14f)
            }
        }
    }

    /** Donde no cambió nada, el borde sigue siendo el de la foto y no la franja en espejo. */
    @Test
    fun aShiftedResultKeepsTheUntouchedEdges() {
        // Ruido a varias escalas, como un follaje: no se repite, así que solo hay una forma de alinearlo.
        val random = Random(7)
        val noise = listOf(9 to 60f, 24 to 50f, 60 to 45f).map { (n, k) -> Plane(n, n, FloatArray(n * n) { (random.nextFloat() - 0.5f) * 2 * k }).resize(w, h) }
        val busy = image { x, y -> (125 + noise.sumOf { it.d[y * w + x].toDouble() }).toInt().coerceIn(0, 255).let { Color.rgb(it, it, it) } }
        val red = { x: Int, y: Int -> if (x in 450..750 && y < 250) Color.rgb(220, 30, 30) else busy.getPixel(x, y) }
        val d = 18
        val answer = image { x, y -> red((x + d).coerceAtMost(w - 1), (y + d).coerceAtMost(h - 1)) }
        for (light in listOf(true, false)) {
            val z = if (light) null else zone(Stroke(listOf(Pt(0.37f, 0f), Pt(0.63f, 0f), Pt(0.63f, 0.28f), Pt(0.37f, 0.28f)), 0.001f, 1f, fill = true))
            val f = RegionEdit.frame(busy, z, Recommended("a", "A"), RegionEdit.Reach.Guide, light)
            val part = Bitmap.createBitmap(answer, f.window.left, f.window.top, f.window.width(), f.window.height())
            val out = placed(busy, RegionEdit.patch(z, RegionEdit.Reach.Guide, f, part))
            assertTrue("el cambio llega al borde", Color.red(out.getPixel(600, 2)) - Color.green(out.getPixel(600, 2)) > 120)
            var wrong = 0
            var n = 0
            for (i in 0 until 14) {
                for (x in (0 until 330 step 5) + (870 until w step 5)) { n++; if (off(out, busy, x, i) > 30) wrong++ }
                for (y in 0 until h step 5) { n++; if (off(out, busy, i, y) > 30) wrong++ }
            }
            assertTrue("con luz $light: $wrong de $n", wrong < n / 50)
        }
    }

    /** Al retocar a la persona y cambiar la luz a la vez, el retoque se ve. */
    @Test
    fun aRetouchedSubjectIsNotRestored() {
        val face = Plane(100, 75, FloatArray(7500) { if (it % 100 in 35..65 && it / 100 in 25..60) 1f else 0f })
        val lined = image { x, y -> val v = if (x / 12 % 3 == 0) 100 else 160; if (x in 430..770 && y in 310..710) Color.rgb(v, v - 10, v - 20) else fine.getPixel(x, y) }
        val z = zone(Stroke(listOf(Pt(0.35f, 0.33f), Pt(0.65f, 0.33f), Pt(0.65f, 0.8f), Pt(0.35f, 0.8f)), 0.001f, 1f, fill = true))
        val smooth = image { x, y -> if (x in 430..770 && y in 310..710) Color.rgb(165, 155, 145) else lined.getPixel(x, y) }
        val f = RegionEdit.frame(lined, z, Recommended("a", "A"), RegionEdit.Reach.Guide, light = true)
        val out = placed(lined, RegionEdit.patch(z, RegionEdit.Reach.Guide, f, smooth, null, face))
        val row = (500..700).map { Color.green(out.getPixel(it, 500)) }
        assertTrue("${row.min()}..${row.max()}", row.max() - row.min() <= 30)
    }

    /** La luz no cabe en una máscara: el modelo que la exige recibe la foto sola. */
    @Test
    fun aLightChangeSendsNoStrictMask() {
        val strict = Recommended("a", "A", maskProvider = "x")
        assertTrue(RegionEdit.frame(photo, zone(box), strict, RegionEdit.Reach.Guide).mask != null)
        val f = RegionEdit.frame(photo, zone(box), strict, RegionEdit.Reach.Guide, light = true)
        assertTrue(f.mask == null && f.marked == null)
        assertFalse("masked area" in RegionEdit.prompt("cielo azul", f, RegionEdit.Reach.Guide))
    }

    /** La capa de luz no se come a las de abajo: al ocultar la primera, su cambio desaparece. */
    @Test
    fun layersBelowTheLightStayEditable() {
        val p = whole(photo, image { x, y -> photo.getPixel(x, y).let { Color.rgb(Color.red(it) / 2, Color.green(it) / 2, Color.blue(it) / 2) } })
        File(tmp.root, "rojo.png").outputStream().use { image { _, _ -> Color.rgb(200, 0, 0) }.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val red = Layer(2, "r", "m", "rojo.png", "rojo.png", 0f, 0f, 1f, 1f)
        val light = layer(p)
        val with = Layers.apply(photo, Edit(layers = listOf(red, light)), tmp.root)
        val without = Layers.apply(photo, Edit(layers = listOf(red.copy(visible = false), light)), tmp.root)
        assertTrue(abs(Color.red(with.getPixel(300, 300)) - 100) <= 8 && Color.green(with.getPixel(300, 300)) <= 8)
        assertTrue(abs(Color.green(without.getPixel(300, 300)) - Color.green(photo.getPixel(300, 300)) / 2) <= 8)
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
        val out = Layers.apply(photo, Edit(layers = listOf(layer(RegionEdit.patch(z, RegionEdit.Reach.Guide, f, answer, keep, keep)))), tmp.root)
        assertTrue(Color.blue(out.getPixel(150, 100)) - Color.red(out.getPixel(150, 100)) > 150)
        // Lo que sí cambió en la persona se respeta.
        val dressed = answer.copy(Bitmap.Config.ARGB_8888, true).also { Canvas(it).drawCircle(w / 2f, 500f, 90f, Paint().apply { color = Color.RED }) }
        val worn = RegionEdit.patch(null, RegionEdit.Reach.Guide, f, dressed, null, keep)
        assertTrue(Color.alpha(worn.mask.getPixel(worn.mask.width / 2, worn.mask.height * 500 / h)) > 250)
        val seen = worn.image.getPixel(worn.image.width / 2, worn.image.height * 500 / h)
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
