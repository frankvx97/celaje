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
 * CELAJE_LIVE con la ruta de una foto (ya derecha y en sRGB):
 *
 *     CELAJE_LIVE=foto.jpg CELAJE_WISH="quita el poste" CELAJE_MODELS=google/gemini-nano-banana-3 \
 *     CELAJE_OUT=/tmp/salida OPENROUTER_API_KEY=… ./gradlew testDebugUnitTest --tests '*LiveTest'
 *
 * CELAJE_BOX="x0,y0,x1,y1" (de 0 a 1) marca la zona a mano en vez de buscarla.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class LiveTest {
    private fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }

    @Test
    fun editWithRealModels() {
        assumeTrue(env("CELAJE_LIVE") != null)
        val out = File(env("CELAJE_OUT") ?: "build/live").apply { mkdirs() }
        val photo = BitmapFactory.decodeFile(env("CELAJE_LIVE")!!).copy(Bitmap.Config.ARGB_8888, false)
        val wish = env("CELAJE_WISH") ?: "quita a las personas del fondo"
        val api = OpenRouter(env("OPENROUTER_API_KEY") ?: "red")
        val catalog: Map<String, ModelInfo> = api.imageModels().associateBy { it.id }
        val short = json.parseToJsonElement(File("src/main/assets/models.json").readText()).jsonObject["modelos"]!!
        val known = json.decodeFromJsonElement(ListSerializer(Recommended.serializer()), short)
        val models = (env("CELAJE_MODELS") ?: known.first().id).split(',').map { id ->
            (known.find { it.id == id } ?: Recommended(id, id)).apply { info = catalog.getValue(id) }
        }
        val hand = env("CELAJE_BOX")?.split(',')?.map(String::toFloat)
        val boxes = if (hand != null) listOf(Target.Box(hand[0], hand[1], hand[2], hand[3])) else {
            val k = min(1f, 1280f / max(photo.width, photo.height))
            val t = api.locate(Settings.DEFAULT_TEXT_MODEL, wish, photo.downscale((photo.width * k).toInt(), (photo.height * k).toInt()))
            println("Zona: $t")
            t.boxes
        }
        val zone = if (boxes.isEmpty()) null else Bitmap.createBitmap(1024 * photo.width / max(photo.width, photo.height), 1024 * photo.height / max(photo.width, photo.height), Bitmap.Config.ARGB_8888).also { z ->
            Layers.paint(
                Canvas(z), boxes.map { b ->
                    if (hand == null) b.stroke() else Stroke(listOf(Pt(b.l, b.t), Pt(b.r, b.t), Pt(b.r, b.b), Pt(b.l, b.b)), 0.001f, 1f, fill = true)
                },
                RectF(0f, 0f, 1f, 1f), z.width.toFloat(), z.height.toFloat(), photo.width / photo.height.toFloat(),
            )
        }
        for (m in models) {
            val name = m.id.substringAfter('/')
            fun keep(n: String, b: Bitmap) = File(out, "$name-$n").outputStream().use { b.compress(if (n.endsWith("png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it) }
            runCatching {
                val f = RegionEdit.frame(photo, zone, m)
                keep("enviada.jpg", f.photo)
                val t = System.currentTimeMillis()
                val g = api.editImage(m, RegionEdit.prompt(wish, f), f)
                println("$name: ${g.image.width}x${g.image.height}, ${g.cost} USD, ${(System.currentTimeMillis() - t) / 1000} s, ventana ${f.window}, ${f.ratio}")
                keep("respuesta.jpg", g.image)
                val p = RegionEdit.patch(zone, hand == null, f, g.image)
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
