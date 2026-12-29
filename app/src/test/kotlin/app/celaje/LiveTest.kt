package app.celaje

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.RectF
import app.celaje.ai.Extra
import app.celaje.ai.Mark
import app.celaje.ai.ModelInfo
import app.celaje.ai.OpenRouter
import app.celaje.ai.Recommended
import app.celaje.ai.RegionEdit
import app.celaje.ai.SceneAnalyzer
import app.celaje.ai.Sketch
import app.celaje.ai.Target
import app.celaje.data.Diary
import app.celaje.data.Settings
import app.celaje.data.json
import app.celaje.model.Edit
import app.celaje.model.Layer
import app.celaje.model.Pt
import app.celaje.model.Stroke
import app.celaje.render.Layers
import app.celaje.render.Plane
import app.celaje.render.downscale
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Prueba el recorrido completo con modelos reales. Gasta crédito, así que solo corre si se define
 * CONTRALUZ_LIVE con la ruta de una foto (ya derecha y en sRGB):
 *
 *     CONTRALUZ_LIVE=foto.jpg CONTRALUZ_WISH="quita el poste" CONTRALUZ_MODELS=google/gemini-nano-banana-3 \
 *     CONTRALUZ_OUT=/tmp/salida OPENROUTER_API_KEY=… ./gradlew testDebugUnitTest --tests '*LiveTest'
 *
 * CONTRALUZ_BOX="x0,y0,x1,y1;…" (de 0 a 1) imita lo pintado a mano; con CONTRALUZ_EXACT=1 es un borde exacto.
 * CONTRALUZ_REFS="a.jpg,b.jpg" adjunta imágenes de referencia y CONTRALUZ_SKETCH="Arrow:x0,y0,x1,y1;Circle:…" dibuja sobre la foto.
 * CONTRALUZ_ANSWERS=carpeta reutiliza las respuestas de otra corrida con la misma ventana: solo paga la búsqueda de la zona.
 * Con CONTRALUZ_ORT (ver SceneTest) reconoce el sujeto, el fondo y el cielo como en el teléfono.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class LiveTest {
    private fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }

    private fun Plane.alpha(inverse: Boolean) = Bitmap.createBitmap(
        IntArray(d.size) { (((if (inverse) 1f - d[it] else d[it]).coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24) or 0xFFFFFF }, w, h, Bitmap.Config.ARGB_8888,
    )

    @Test
    fun editWithRealModels() {
        assumeTrue(env("CONTRALUZ_LIVE") != null)
        val out = File(env("CONTRALUZ_OUT") ?: "build/live").apply { mkdirs() }
        val photo = BitmapFactory.decodeFile(env("CONTRALUZ_LIVE")!!).copy(Bitmap.Config.ARGB_8888, false)
        val wish = env("CONTRALUZ_WISH") ?: if (env("CONTRALUZ_SKETCH") != null) "" else "quita a las personas del fondo"
        val api = OpenRouter(env("OPENROUTER_API_KEY") ?: "red")
        val catalog: Map<String, ModelInfo> = api.imageModels().associateBy { it.id }
        val short = json.parseToJsonElement(File("src/main/assets/models.json").readText()).jsonObject["modelos"]!!
        val known = json.decodeFromJsonElement(ListSerializer(Recommended.serializer()), short)
        val models = (env("CONTRALUZ_MODELS") ?: known.first().id).split(',').map { id ->
            (known.find { it.id == id } ?: Recommended(id, id)).apply { info = catalog.getValue(id) }
        }
        val exact = env("CONTRALUZ_EXACT") != null
        fun zone(strokes: List<Stroke>, onto: Bitmap? = null): Bitmap {
            val k = 1024f / max(photo.width, photo.height)
            val z = Bitmap.createBitmap((photo.width * k).toInt(), (photo.height * k).toInt(), Bitmap.Config.ARGB_8888)
            val c = Canvas(z)
            if (onto != null) c.drawBitmap(onto, null, RectF(0f, 0f, z.width.toFloat(), z.height.toFloat()), null)
            Layers.paint(c, strokes, RectF(0f, 0f, 1f, 1f), z.width.toFloat(), z.height.toFloat(), photo.width / photo.height.toFloat())
            return z
        }
        val hand = env("CONTRALUZ_BOX")?.split(';').orEmpty().map { b ->
            val v = b.split(',').map(String::toFloat)
            Stroke(listOf(Pt(v[0], v[1]), Pt(v[2], v[1]), Pt(v[2], v[3]), Pt(v[0], v[3])), 0.001f, 1f, fill = true)
        }
        fun fit(b: Bitmap, side: Int) = min(1f, side.toFloat() / max(b.width, b.height)).let { k -> b.downscale((b.width * k).toInt(), (b.height * k).toInt()) }
        val refs = env("CONTRALUZ_REFS")?.split(',').orEmpty().map { Extra(fit(BitmapFactory.decodeFile(it), RegionEdit.SEND), Extra.Role.Reference) }
        val marks = env("CONTRALUZ_SKETCH")?.split(';').orEmpty().map { mark ->
            val v = mark.substringAfter(':').split(',').map(String::toFloat)
            Mark(Mark.Tool.valueOf(mark.substringBefore(':')), Sketch.COLORS.first(), v.chunked(2).map { Pt(it[0], it[1]) })
        }
        val notes = if (marks.isEmpty()) emptyList() else listOf(Extra(Sketch.over(fit(photo, RegionEdit.SEND), marks), Extra.Role.Notes))
        notes.forEach { n -> File(out, "boceto.jpg").outputStream().use { n.image.compress(Bitmap.CompressFormat.JPEG, 93, it) } }
        val extras = notes + refs
        val maps = env("CONTRALUZ_ORT")?.let { path ->
            System.setProperty("onnxruntime.native.path", path)
            val app = RuntimeEnvironment.getApplication()
            SceneAnalyzer(app, Diary(app)).analyze(photo)
        }
        var strokes = hand
        var detail = ""
        var spare = false
        var light = false
        var map: Bitmap? = null
        var kind = Target.Kind.Area
        var all = false
        if (!exact || extras.isNotEmpty()) {
            val k = min(1f, 1280f / max(photo.width, photo.height))
            val small = photo.downscale((photo.width * k).toInt(), (photo.height * k).toInt())
            val t = api.locate(Settings.DEFAULT_TEXT_MODEL, wish, if (hand.isEmpty()) small else RegionEdit.tint(small, zone(hand)), hand.isNotEmpty(), extras)
            println("Zona: $t")
            detail = t.instruction
            spare = t.keepSubject
            light = t.light && hand.isEmpty() && !exact
            if (!exact) {
                kind = t.kind
                strokes = t.boxes.map { it.stroke() } + hand
                all = kind == Target.Kind.All && hand.isEmpty()
                if (kind != Target.Kind.Area && !all) map = maps?.let { (if (kind == Target.Kind.Sky) it.sky else it.subject).alpha(inverse = kind == Target.Kind.Background) }
            }
        }
        val zone = if (all) null else zone(strokes, map)
        val reach = when {
            exact -> RegionEdit.Reach.Exact
            strokes.isEmpty() && (kind == Target.Kind.Subject || kind == Target.Kind.Background) -> RegionEdit.Reach.Near
            else -> RegionEdit.Reach.Guide
        }
        val subject = maps?.subject
        val untouched = when {
            exact || subject == null -> null
            kind == Target.Kind.Sky || kind == Target.Kind.Background -> subject
            !spare -> null
            kind == Target.Kind.Area && zone != null -> subject.takeIf { RegionEdit.apart(zone, it) }
            else -> subject.takeIf { light }
        }
        println("Protege al sujeto: ${untouched != null}")
        for (m in models) {
            val name = m.id.substringAfter('/')
            fun keep(n: String, b: Bitmap) = File(out, "$name-$n").outputStream().use { b.compress(if (n.endsWith("png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it) }
            runCatching {
                val f = RegionEdit.frame(photo, zone, m, reach, light)
                keep("enviada.jpg", f.photo)
                val t = System.currentTimeMillis()
                val sent = RegionEdit.fitting(m, f, extras)
                val ready = env("CONTRALUZ_ANSWERS")?.let { BitmapFactory.decodeFile("$it/$name-respuesta.jpg") }
                val answer = ready ?: api.editImage(m, RegionEdit.prompt(RegionEdit.wish(wish, extras), f, reach, detail, sent), f, sent).let { g ->
                    println("$name: ${g.image.width}x${g.image.height}, ${g.cost} USD, ${(System.currentTimeMillis() - t) / 1000} s, ventana ${f.window}, ${f.ratio}")
                    g.image
                }
                keep("respuesta.jpg", answer)
                val p = RegionEdit.patch(zone, reach, f, answer, untouched, subject)
                keep("capa.jpg", p.image)
                keep("mascara.png", p.mask)
                keep(
                    "final.jpg",
                    Layers.apply(photo, Edit(layers = listOf(Layer(1, "", "", "$name-capa.jpg", "$name-mascara.png", p.window.left, p.window.top, p.window.right, p.window.bottom, light = p.light?.let { l -> "$name.luz".also { l.save(File(out, it)) } }.orEmpty()))), out),
                )
            }.onFailure { println("$name falló: ${it.message}") }
        }
    }
}
