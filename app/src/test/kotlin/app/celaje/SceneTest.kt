package app.celaje

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.celaje.ai.OpenRouter
import app.celaje.ai.SceneAnalyzer
import app.celaje.ai.Target
import app.celaje.data.Diary
import app.celaje.data.Settings
import app.celaje.render.Plane
import app.celaje.render.downscale
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.max

/**
 * Corre los modelos del teléfono en el equipo, para ver las máscaras de una foto cualquiera. Necesita las
 * bibliotecas de escritorio de ONNX Runtime (están en el jar com.microsoft.onnxruntime:onnxruntime):
 *
 *     CONTRALUZ_ORT=carpeta-con-las-so CONTRALUZ_PHOTOS=a.png,b.png CONTRALUZ_OUT=/tmp/salida ./gradlew testDebugUnitTest --tests '*SceneTest'
 *
 * Con CONTRALUZ_SELECT="la blusa|el poste" también selecciona con palabras: usa OpenRouter y gasta crédito.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class SceneTest {
    private fun env(k: String) = System.getenv(k)?.takeIf { it.isNotBlank() }

    @Test
    fun masksOfRealPhotos() {
        assumeTrue(env("CONTRALUZ_ORT") != null && env("CONTRALUZ_PHOTOS") != null)
        System.setProperty("onnxruntime.native.path", env("CONTRALUZ_ORT")!!)
        val app = RuntimeEnvironment.getApplication()
        val scene = SceneAnalyzer(app, Diary(app))
        val out = File(env("CONTRALUZ_OUT") ?: "build/scene").apply { mkdirs() }
        for (path in env("CONTRALUZ_PHOTOS")!!.split(',')) {
            val photo = BitmapFactory.decodeFile(path).copy(Bitmap.Config.ARGB_8888, false)
            val name = File(path).nameWithoutExtension
            fun keep(n: String, p: Plane) = File(out, "$name-$n.png").outputStream().use { o ->
                val px = IntArray(p.d.size) { val v = (p.d[it].coerceIn(0f, 1f) * 255f + 0.5f).toInt(); (255 shl 24) or (v * 0x010101) }
                Bitmap.createBitmap(px, p.w, p.h, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, o)
            }
            var t = System.currentTimeMillis()
            fun lap(what: String) { println("$name $what: ${System.currentTimeMillis() - t} ms"); t = System.currentTimeMillis() }
            val maps = scene.analyze(photo)
            lap("análisis")
            keep("sujeto", maps.subject)
            keep("cielo", maps.sky)
            keep("profundidad", maps.depth)
            println("$name zona nítida: ${maps.zone}")
            for (wish in env("CONTRALUZ_SELECT")?.split('|').orEmpty()) {
                val k = 1280f / max(photo.width, photo.height)
                val small = photo.downscale((photo.width * k).toInt(), (photo.height * k).toInt())
                val s = OpenRouter(env("OPENROUTER_API_KEY") ?: "red").select(Settings.DEFAULT_TEXT_MODEL, wish, small)
                lap("$wish: ${s.kind} ${s.label}, ${s.hints.size} pistas")
                if (s.kind != Target.Kind.Area) continue
                scene.select(scene.read(small), s.hints)?.let { keep(wish.replace(' ', '_'), it) }
                lap("trazado")
            }
        }
    }
}
