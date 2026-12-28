package app.celaje

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.RectF
import app.celaje.ai.ModelInfo
import app.celaje.ai.OpenRouter
import app.celaje.ai.Recommended
import app.celaje.ai.RegionEdit
import app.celaje.ai.Target
import app.celaje.data.Settings
import app.celaje.data.json
import app.celaje.model.Edit
import app.celaje.model.Layer
import app.celaje.model.Pt
import app.celaje.model.Stroke
import app.celaje.render.Layers
import app.celaje.render.downscale
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.jsonObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
 * Aquí no hay mapas de la escena: CONTRALUZ_MAP es un PNG cuyo canal alfa hace de cielo, fondo o sujeto.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class LiveTest {
    private fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }

    @Test
    fun editWithRealModels() {
        assumeTrue(env("CONTRALUZ_LIVE") != null)
        val out = File(env("CONTRALUZ_OUT") ?: "build/live").apply { mkdirs() }
        val photo = BitmapFactory.decodeFile(env("CONTRALUZ_LIVE")!!).copy(Bitmap.Config.ARGB_8888, false)
        val wish = env("CONTRALUZ_WISH") ?: "quita a las personas del fondo"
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
        var strokes = hand
        var detail = ""
        var map: Bitmap? = null
        var all = false
        if (!exact) {
            val k = min(1f, 1280f / max(photo.width, photo.height))
            val small = photo.downscale((photo.width * k).toInt(), (photo.height * k).toInt())
            val t = api.locate(Settings.DEFAULT_TEXT_MODEL, wish, if (hand.isEmpty()) small else RegionEdit.tint(small, zone(hand)), hand.isNotEmpty())
            println("Zona: $t")
            strokes = t.boxes.map { it.stroke() } + hand
            detail = t.instruction
            all = t.kind == Target.Kind.All && hand.isEmpty()
            if (t.kind != Target.Kind.Area && t.kind != Target.Kind.All) map = env("CONTRALUZ_MAP")?.let(BitmapFactory::decodeFile)
        }
        val zone = if (all) null else zone(strokes, map)
        val reach = if (exact) RegionEdit.Reach.Exact else RegionEdit.Reach.Guide
        for (m in models) {
            val name = m.id.substringAfter('/')
            fun keep(n: String, b: Bitmap) = File(out, "$name-$n").outputStream().use { b.compress(if (n.endsWith("png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it) }
            runCatching {
                val f = RegionEdit.frame(photo, zone, m, reach)
                keep("enviada.jpg", f.photo)
                val t = System.currentTimeMillis()
                val g = api.editImage(m, RegionEdit.prompt(wish, f, reach, detail), f)
                println("$name: ${g.image.width}x${g.image.height}, ${g.cost} USD, ${(System.currentTimeMillis() - t) / 1000} s, ventana ${f.window}, ${f.ratio}")
                keep("respuesta.jpg", g.image)
                val p = RegionEdit.patch(zone, reach, f, g.image)
                keep("capa.jpg", p.image)
                keep("mascara.png", p.mask)
                keep(
                    "final.jpg",
                    Layers.apply(photo, Edit(layers = listOf(Layer(1, "", "", "$name-capa.jpg", "$name-mascara.png", p.window.left, p.window.top, p.window.right, p.window.bottom))), out),
                )
            }.onFailure { println("$name falló: ${it.message}") }
        }
    }
}
