package app.celaje.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import app.celaje.data.json
import app.celaje.model.Edit
import app.celaje.model.Params
import app.celaje.render.downscale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.max

class AiException(message: String) : IOException(message)

data class ModelInfo(val id: String, val name: String)

/** Cliente de OpenRouter. Solo se usa cuando el usuario lo pide y con su propia clave. */
class OpenRouter(private val key: String) {

    /** Edita la foto con un modelo de imagen y devuelve el resultado. */
    fun editImage(model: String, prompt: String, photo: Bitmap, extra: Bitmap? = null): Bitmap {
        val body = buildJsonObject {
            put("model", model)
            put("prompt", prompt)
            put("aspect_ratio", nearestRatio(photo.width.toFloat() / photo.height))
            putJsonArray("input_references") {
                for (b in listOfNotNull(photo, extra)) addJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") { put("url", dataUrl(b)) }
                }
            }
        }
        val item = ((request("images", body)["data"] as? JsonArray)?.firstOrNull() as? JsonObject)
            ?: throw AiException("El modelo no devolvió ninguna imagen. Prueba con otra instrucción u otro modelo.")
        val b64 = item["b64_json"].text()
        val bytes = if (b64 != null) Base64.decode(b64, Base64.DEFAULT)
        else item["url"].text()?.let { URL(it).openStream().use { s -> s.readBytes() } }
        return bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            ?: throw AiException("No se pudo leer la imagen que devolvió el modelo.")
    }

    /** Pide ajustes de revelado para lograr el estilo descrito. No modifica píxeles. */
    fun suggest(model: String, wish: String, photo: Bitmap, edit: Edit): Edit {
        val keys = SUGGESTABLE.joinToString("\n") { "- ${it.key}: ${it.min.toInt()}..${it.max.toInt()} (${it.label})" }
        val system = """
            Eres un colorista experto. Recibes una foto y un deseo, y respondes con los ajustes de revelado que lo logran.
            Responde únicamente un objeto JSON plano: {"clave": número, ...}. Incluye solo claves de esta lista y solo las que cambien:
            $keys
            Las claves grade.*.h son tonos en grados (0 rojo, 60 amarillo, 120 verde, 180 cian, 240 azul, 300 magenta).
            Usa valores moderados y naturales: casi siempre entre -45 y 45, y exposure entre -1 y 1. Cuida los tonos de piel.
        """.trimIndent()
        val body = buildJsonObject {
            put("model", model)
            put("temperature", 0.4)
            putJsonObject("response_format") { put("type", "json_object") }
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", system)
                }
                addJsonObject {
                    put("role", "user")
                    putJsonArray("content") {
                        addJsonObject {
                            put("type", "text")
                            put("text", "Deseo: " + wish.ifBlank { "que la foto se vea lo mejor posible, con un acabado natural" })
                        }
                        addJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", dataUrl(photo)) }
                        }
                    }
                }
            }
        }
        val choice = (request("chat/completions", body)["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
        val text = (choice?.get("message") as? JsonObject)?.get("content").text()
            ?: throw AiException("El modelo no devolvió una respuesta.")
        return parseSuggestion(text, edit)
    }

    /** Modelos que pueden editar una foto de referencia. */
    fun imageModels(): List<ModelInfo> = models("images/models") {
        val p = it["supported_parameters"] as? JsonObject
        val refs = p?.get("input_references")
        refs != null && refs !is kotlinx.serialization.json.JsonNull
    }

    /** Modelos de texto que entienden imágenes. */
    fun visionModels(): List<ModelInfo> = models("models?input_modalities=image&output_modalities=text") {
        val a = it["architecture"] as? JsonObject
        (a?.get("input_modalities") as? JsonArray)?.any { m -> m.text() == "image" } ?: true
    }

    private fun models(path: String, keep: (JsonObject) -> Boolean): List<ModelInfo> =
        (request(path, null)["data"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter(keep)
            .mapNotNull { m -> m["id"].text()?.let { ModelInfo(it, m["name"].text() ?: it) } }

    /** Comprueba la clave consultando su propia ficha. */
    fun checkKey() { request("key", null) }

    private fun request(path: String, body: JsonObject?): JsonObject {
        val c = URL("$BASE/$path").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 20_000
            c.readTimeout = 240_000
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("X-Title", "Celaje")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            val parsed = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            val error = parsed?.get("error") as? JsonObject
            if (code !in 200..299 || error != null) throw AiException(explain(code, error?.get("message").text()))
            return parsed ?: throw AiException("OpenRouter envió una respuesta que no se pudo leer.")
        } catch (e: AiException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            throw AiException("El modelo tardó demasiado en responder. Inténtalo de nuevo.")
        } catch (e: IOException) {
            throw AiException("No hay conexión con OpenRouter. Revisa tu internet.")
        } finally {
            c.disconnect()
        }
    }

    private fun explain(code: Int, detail: String?) = when (code) {
        401 -> "La clave de OpenRouter no es válida. Revísala en Ajustes."
        402 -> "Tu cuenta de OpenRouter no tiene saldo suficiente."
        404 -> "Ese modelo ya no está disponible. Elige otro en Ajustes."
        413 -> "La foto es demasiado grande para este modelo."
        429 -> "Demasiadas solicitudes seguidas. Espera un momento."
        else -> "OpenRouter respondió con un error" + (detail?.let { ": $it" } ?: " ($code).")
    }

    companion object {
        private const val BASE = "https://openrouter.ai/api/v1"
        private val SUGGESTABLE = Params.light + Params.color + Params.effects + Params.vignette + Params.grain +
            Params.mixHue + Params.mixSat + Params.mixLum + Params.zones.flatMap { listOf(it.hue, it.sat) }

        private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull

        fun parseSuggestion(text: String, edit: Edit): Edit {
            val start = text.indexOf('{')
            val end = text.lastIndexOf('}')
            val o = runCatching { json.parseToJsonElement(text.substring(start, end + 1)).jsonObject }.getOrNull()
                ?: throw AiException("El modelo no devolvió ajustes válidos. Inténtalo de nuevo.")
            // Algunos modelos envuelven la respuesta en otro objeto.
            val flat = if (o.values.any { it is JsonPrimitive }) o else o.values.filterIsInstance<JsonObject>().firstOrNull() ?: o
            val allowed = SUGGESTABLE.associateBy { it.key }
            var look = Edit()
            for ((k, v) in flat) {
                val p = allowed[k] ?: continue
                val n = (v as? JsonPrimitive)?.floatOrNull ?: continue
                look = look.set(p, n.coerceIn(p.min, p.max))
            }
            if (look.values.isEmpty()) throw AiException("El modelo no propuso ningún cambio.")
            return edit.withLook(look)
        }

        private val RATIOS = listOf("1:1", "3:2", "2:3", "4:3", "3:4", "4:5", "5:4", "9:16", "16:9")

        fun nearestRatio(r: Float) = RATIOS.minBy {
            val (a, b) = it.split(':').map(String::toFloat)
            abs(kotlin.math.ln(a / b / r))
        }

        private fun dataUrl(b: Bitmap): String {
            val k = 1536f / max(b.width, b.height)
            val s = if (k < 1f) b.downscale((b.width * k).toInt(), (b.height * k).toInt()) else b
            val out = ByteArrayOutputStream()
            s.compress(Bitmap.CompressFormat.JPEG, 92, out)
            return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    }
}
