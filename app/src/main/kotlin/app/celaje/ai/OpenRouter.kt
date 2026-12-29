package app.celaje.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import app.celaje.data.json
import app.celaje.model.Edit
import app.celaje.model.Params
import app.celaje.model.Pt
import app.celaje.model.Stroke
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.max

class AiException(message: String) : IOException(message)

/** Un modelo del catálogo y lo que acepta. Las listas vacías significan que no se conoce o no aplica. */
data class ModelInfo(
    val id: String, val name: String, val ratios: List<String> = emptyList(), val resolutions: List<String> = emptyList(),
    val references: Int = 2, val takesRatio: Boolean = true,
)

class Generated(val image: Bitmap, val cost: Double?)

/** Dónde hay que aplicar un pedido, según el modelo que lo interpretó. Coordenadas de 0 a 1. */
data class Target(
    val kind: Kind, val boxes: List<Box>, val label: String,
    /** El pedido, aclarado para el modelo que edita: qué cambia, dónde está y qué debe conservarse. */
    val instruction: String = "",
    /** El cambio es de otra cosa: la persona u objeto principal debe quedar igual. */
    val keepSubject: Boolean = false,
    /** El cambio altera la luz de la escena: lo demás tiene que acompañarlo. */
    val light: Boolean = false,
) {
    enum class Kind { Area, Subject, Background, Sky, All }
    data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
        /** La caja como trazo cerrado, con un margen: el suavizado del borde debe quedar fuera del objeto. */
        fun stroke(): Stroke {
            val mx = (r - l) * 0.1f + 0.012f
            val my = (b - t) * 0.1f + 0.012f
            val x0 = (l - mx).coerceAtLeast(0f)
            val x1 = (r + mx).coerceAtMost(1f)
            val y0 = (t - my).coerceAtLeast(0f)
            val y1 = (b + my).coerceAtMost(1f)
            return Stroke(listOf(Pt(x0, y0), Pt(x1, y0), Pt(x1, y1), Pt(x0, y1)), 0.001f, 1f, fill = true)
        }
    }
}

/** Qué seleccionar en la foto, según el modelo que interpretó lo escrito. */
data class Selection(val kind: Target.Kind, val hints: List<Hint>, val label: String)

/** Cliente de OpenRouter. Solo se usa cuando el usuario lo pide y con su propia clave. */
open class OpenRouter(private val key: String) {
    private val open = java.util.Collections.synchronizedSet(HashSet<HttpURLConnection>())
    @Volatile private var aborted = false

    /** Corta las solicitudes en curso. Se puede llamar desde cualquier hilo. */
    fun abort() {
        aborted = true
        val list = synchronized(open) { open.toList() }
        Thread { list.forEach { runCatching { it.disconnect() } } }.start()
    }

    /** Edita una imagen con el modelo indicado y devuelve el resultado con su costo. [extras] son las que caben: ver [RegionEdit.fitting]. */
    fun editImage(model: Recommended, prompt: String, frame: RegionEdit.Frame, extras: List<Extra> = emptyList()): Generated {
        val body = buildJsonObject {
            put("model", model.id)
            put("prompt", prompt)
            if (model.info.takesRatio) put("aspect_ratio", frame.ratio)
            for ((k, v) in model.params) put(k, v)
            resolution(model, max(frame.photo.width, frame.photo.height))?.let { put("resolution", it) }
            putJsonArray("input_references") {
                for (b in frame.sent + extras.map { it.image }) addJsonObject {
                    put("type", "image_url")
                    putJsonObject("image_url") { put("url", dataUrl(b)) }
                }
            }
            if (model.maskProvider != null && frame.mask != null) putJsonObject("provider") {
                putJsonObject("options") { putJsonObject(model.maskProvider) { put("mask", dataUrl(frame.mask, png = true)) } }
            }
        }
        val answer = request("images", body)
        val item = (answer["data"] as? JsonArray)?.firstOrNull() as? JsonObject
            ?: throw AiException("El modelo no devolvió ninguna imagen. Prueba con otra instrucción u otro modelo.")
        val b64 = item["b64_json"].text()
        val bytes = if (b64 != null) Base64.decode(b64, Base64.DEFAULT)
        else item["url"].text()?.let { URL(it).openStream().use { s -> s.readBytes() } }
        val image = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            ?: throw AiException("No se pudo leer la imagen que devolvió el modelo.")
        return Generated(image, ((answer["usage"] as? JsonObject)?.get("cost") as? JsonPrimitive)?.doubleOrNull)
    }

    /**
     * Encuentra la zona de la foto a la que se refiere un pedido. Con [guided], [photo] trae en rojo
     * lo que el usuario pintó a mano, como pista de dónde hacer el cambio. [extras] son las imágenes que
     * acompañan al pedido.
     */
    fun locate(model: String, wish: String, photo: Bitmap, guided: Boolean = false, extras: List<Extra> = emptyList()): Target {
        val system = """
            You are a senior photo retoucher. You get one photo and what its owner asks for, often in a few casual words. Study this
            particular photo, work out what the owner wants to see, and write the brief that will get the best result out of an image
            editing model. You also say which part of the photo changes, so that the rest is left alone.
            Reply with a single JSON object and nothing else, with its keys in this order:
            {"scene": "...", "contacts": ["..."], "target": "area" | "subject" | "background" | "sky" | "all", "boxes": [[ymin, xmin, ymax, xmax], ...], "label": "...", "instruction": "...", "keep_subject": true | false, "relight": true | false}
            - "scene": think here, in at most 120 words, about what matters for this request in this photo: what is in it and at what
              depth, where the light comes from and how it falls on each thing, exposure problems and where they are, sharpness and
              blur, and how what will change relates to its surroundings: what touches it, holds it, hangs from it, rests on it, hides
              it, is reflected in it or shaded by it. Follow each of those to where it ends, and decide what must become of it so that
              the finished photo is believable to someone who never saw the original.
            - "contacts": one short sentence per thing that touches or rests on what will change, hands and feet first: what holds it
              now, and what will visibly hold it afterwards. A foot or hand that rested on something needs a real surface under it in
              the result: either that thing stays, finished believably, or something natural to the place takes its position and
              height. Empty when nothing does.
            - "target": "subject" when the edit changes the main subject as a whole, "background" for everything behind it, "sky" for
              only the sky, "all" when it truly affects the entire photo, and "area" for anything else.
              Prefer the smallest target that satisfies the request.
            - "boxes": only for "area", empty otherwise. One box per affected object, normalized to 0-1000, at most 12. Each contains the
              whole object with its shadow and reflection. When the request names a group, look over the entire photo and list every
              instance, including tiny, distant, blurred or partly hidden ones; use one box for those that touch. When something is
              added, give the box it will occupy. Add boxes for whatever must change as a consequence.
            - "label": names the change in Spanish, in at most four words.
            - "instruction": the brief, in English, in at most 150 words, written for this photo and not in general terms. Say what to
              change, where it is (in words, never coordinates) and how it should look when done: light, color, texture, sharpness.
              Name every instance, even partly hidden ones, and what becomes of the things that depended on them, including each new
              support decided in "contacts", described so that it can be drawn. Name what is
              nearby and must stay as it is. When something is lost, such as burnt or black areas, distinguish what is really missing
              from what is still visible, which stays in place. If the request is vague, choose what a good retoucher would do and
              keep it natural. Never add anything else the owner did not ask for.
            - "keep_subject": true when the main subject keeps its own shapes, textures and identity, because the edit is about
              something else or only changes the light that falls on it, even if a box overlaps it. False when the edit retouches,
              changes, removes, adds to or uncovers any part of it.
            - "relight": true when the edit changes the light, exposure or color of the scene, or recovers areas lost to them, so that
              everything else must be lit to match while its shapes and textures stay; also when that is only one part of the request.
              False when it only adds, removes or alters
              objects, and when it changes the texture of everything, as with rain, snow or a painted style.
        """.trimIndent() + if (!guided) "" else "\n" + """
            The user painted a rough hint over the photo, shown as a red tint. It was drawn by finger on a small screen: it tells you
            what they mean, not the exact border. Work out which object or area they are pointing at, and return the boxes (or the
            target) that cover it completely, even where the paint falls short. Leave out other things the paint covers by accident.
            Never mention the red tint in "instruction".
        """.trimIndent() + if (extras.isEmpty()) "" else "\n" + """
            The first image is the photo to edit: "boxes" always refer to it. ${Extra.explain(extras, 1)}
            Work out what the notes mean and put it in words in "instruction", as well as what to take from each reference image and
            what it looks like there, because the image editor may not receive them all.
        """.trimIndent()
        return parseTarget(chat(model, system, "Edit request: " + RegionEdit.wish(wish, extras), listOf(photo) + extras.map { it.image }, 0.0))
    }

    /** Interpreta qué parte de la foto se quiere seleccionar y da pistas para trazar su contorno. */
    fun select(model: String, wish: String, photo: Bitmap): Selection {
        val system = """
            You turn a request into a selection mask for a photo editor. A segmentation tool will trace the exact outline from your hints.
            Reply with a single JSON object and nothing else:
            {"target": "items" | "subject" | "background" | "sky" | "none", "items": [{"box": [ymin, xmin, ymax, xmax], "inside": [[y, x], ...], "outside": [[y, x], ...]}], "label": "..."}
            - "subject": exactly the main subject as a whole. "background": everything except the main subject. "sky": exactly the visible sky.
            - "items": anything else, including one part of the subject (hair, shirt, face). One item per separate object or region, at most 12.
              When the request names a group (people, flowers, cars...), look over the entire photo and list every instance, including small, distant or partly hidden ones.
            - "none": what is asked for is not in the photo.
            All coordinates are integers from 0 to 1000. "box" fits the visible region tightly. "inside" has 1 to 4 points spread over the region, clearly on it
            and away from its edges, at least one in each part that differs in color or lighting. "outside" has 0 to 3 points inside the box that belong to something else that could be confused with the region.
            "label" names the selection in Spanish, in at most three words, in lowercase and without an article.
        """.trimIndent()
        return parseSelection(chat(model, system, "Select: $wish", listOf(photo), 0.0, effort = "low"))
    }

    /** Pide ajustes de revelado para lograr el estilo descrito. No modifica píxeles. */
    fun suggest(model: String, wish: String, photo: Bitmap, edit: Edit, extras: List<Extra> = emptyList()): Edit {
        val keys = SUGGESTABLE.joinToString("\n") { "- ${it.key}: ${it.min.toInt()}..${it.max.toInt()} (${it.label})" }
        val system = """
            Eres un colorista experto. Recibes una foto y un deseo, y respondes con los ajustes de revelado que lo logran.
            Responde únicamente un objeto JSON plano: {"clave": número, ...}. Incluye solo claves de esta lista y solo las que cambien:
            $keys
            Las claves grade.*.h son tonos en grados (0 rojo, 60 amarillo, 120 verde, 180 cian, 240 azul, 300 magenta).
            Usa valores moderados y naturales: casi siempre entre -45 y 45, y exposure entre -1 y 1. Cuida los tonos de piel.
        """.trimIndent() + if (extras.isEmpty()) "" else "\n" + """
            La primera imagen es la foto que hay que revelar. Las demás las adjuntó la persona, en este orden:
            ${extras.mapIndexed { i, e -> "${i + 2}) " + STYLE_ROLES.getValue(e.role) }.joinToString(" ")}
            Los dibujos o notas a mano que haya en cualquiera son indicaciones sobre qué corregir.
        """.trimIndent()
        val text = chat(model, system, "Deseo: " + wish.ifBlank { "que la foto se vea lo mejor posible, con un acabado natural" }, listOf(photo) + extras.map { it.image }, 0.4)
        return parseSuggestion(text, edit)
    }

    private fun chat(model: String, system: String, ask: String, images: List<Bitmap>, temperature: Double, effort: String? = null): String {
        val body = buildJsonObject {
            put("model", model)
            put("temperature", temperature)
            if (effort != null) putJsonObject("reasoning") { put("effort", effort) }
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
                            put("text", ask)
                        }
                        for (b in images) addJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") { put("url", dataUrl(b)) }
                        }
                    }
                }
            }
        }
        val choice = (request("chat/completions", body)["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
        return (choice?.get("message") as? JsonObject)?.get("content").text() ?: throw AiException("El modelo no devolvió una respuesta.")
    }

    /** Modelos que pueden editar una foto de referencia. */
    fun imageModels(): List<ModelInfo> = models("images/models").mapNotNull(::imageModel)

    /** Modelos de texto que entienden imágenes. */
    fun visionModels(): List<ModelInfo> = models("models?input_modalities=image&output_modalities=text").filter {
        val a = it["architecture"] as? JsonObject
        (a?.get("input_modalities") as? JsonArray)?.any { m -> m.text() == "image" } ?: true
    }.mapNotNull { m -> m["id"].text()?.let { ModelInfo(it, m["name"].text() ?: it) } }

    private fun models(path: String) = (request(path, null)["data"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    /** Comprueba la clave consultando su propia ficha. */
    fun checkKey() { request("key", null) }

    protected open fun request(path: String, body: JsonObject?): JsonObject {
        val c = URL("$BASE/$path").openConnection() as HttpURLConnection
        open += c
        try {
            if (aborted) throw AiException("Cancelado")
            c.connectTimeout = 20_000
            c.readTimeout = 300_000
            c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("X-Title", "Contraluz")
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
            if (code !in 200..299 || error != null) throw AiException(explain(code, error))
            return parsed ?: throw AiException("OpenRouter envió una respuesta que no se pudo leer.")
        } catch (e: AiException) {
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            throw AiException("El modelo tardó demasiado en responder. Inténtalo de nuevo.")
        } catch (e: IOException) {
            throw AiException("No hay conexión con OpenRouter. Revisa tu internet.")
        } finally {
            open -= c
            c.disconnect()
        }
    }

    private fun explain(code: Int, error: JsonObject?): String {
        val detail = error?.get("message").text()
        val limit = (error?.get("metadata") as? JsonObject)?.get("limit_source").text()
        return when {
            code == 401 -> "La clave de OpenRouter no es válida. Revísala en Ajustes."
            limit == "openrouter_in_flight_budget" -> "OpenRouter aún está cobrando otras imágenes. Espera un momento."
            limit == "openrouter_key_limit" -> "Tu clave llegó a su límite de gasto en OpenRouter."
            code == 402 -> "Tu cuenta de OpenRouter no tiene saldo suficiente."
            detail?.contains(REFUSED) == true -> "El modelo rechazó este pedido por sus normas de contenido."
            code == 404 -> "Ese modelo no está disponible para tu cuenta. Elige otro."
            code == 413 -> "La foto es demasiado grande para este modelo."
            code == 429 -> "Demasiadas solicitudes seguidas. Espera un momento."
            else -> "OpenRouter respondió con un error" + (detail?.let { ": ${it.take(160)}" } ?: " ($code).")
        }
    }

    companion object {
        private const val BASE = "https://openrouter.ai/api/v1"
        private val SUGGESTABLE = Params.light + Params.color + Params.effects + Params.vignette + Params.grain +
            Params.mixHue + Params.mixSat + Params.mixLum + Params.zones.flatMap { listOf(it.hue, it.sat) }

        /** Qué aporta cada imagen adjunta cuando solo se mueven ajustes de revelado. */
        private val STYLE_ROLES = mapOf(
            Extra.Role.Notes to "la misma foto con notas sobre qué corregir; no es un estilo que imitar.",
            Extra.Role.Original to "la misma foto sin ningún ajuste, solo para comparar; no es el resultado que se busca.",
            Extra.Role.Reference to "una referencia: toma de ella la luz, el contraste y el color.",
        )

        private val REFUSED = Regex("moderat|safety|content.?policy|content.?filter|prohibited", RegexOption.IGNORE_CASE)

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

        /** Lee la ficha de un modelo de imagen; null si no sirve para editar fotos. */
        fun imageModel(m: JsonObject): ModelInfo? {
            val id = m["id"].text() ?: return null
            val p = m["supported_parameters"] as? JsonObject ?: return null
            fun values(k: String) = ((p[k] as? JsonObject)?.get("values") as? JsonArray)?.mapNotNull { it.text() }.orEmpty()
            val refs = ((p["input_references"] as? JsonObject)?.get("max") as? JsonPrimitive)?.intOrNull ?: 0
            if (refs < 1 || values("output_format") == listOf("svg") || id.endsWith("remove-background")) return null
            return ModelInfo(id, m["name"].text() ?: id, values("aspect_ratio").filter { ratio(it) != null }, values("resolution"), refs, "aspect_ratio" in p)
        }

        fun parseTarget(text: String): Target {
            val o = runCatching { json.parseToJsonElement(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)).jsonObject }.getOrNull()
                ?: throw AiException("No se pudo ubicar la zona. Píntala sobre la foto.")
            val kind = when (o["target"].text()) {
                "subject" -> Target.Kind.Subject
                "background" -> Target.Kind.Background
                "sky" -> Target.Kind.Sky
                "all" -> Target.Kind.All
                else -> Target.Kind.Area
            }
            val boxes = (o["boxes"] as? JsonArray).orEmpty().mapNotNull { b ->
                val v = (b as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.floatOrNull?.div(1000f)?.coerceIn(0f, 1f) }
                if (v == null || v.size != 4 || v[2] - v[0] < 0.004f || v[3] - v[1] < 0.004f) null else Target.Box(v[1], v[0], v[3], v[2])
            }
            if (kind == Target.Kind.Area && boxes.isEmpty()) throw AiException("No encontré esa zona en la foto. Píntala sobre la foto.")
            return Target(kind, boxes, o["label"].text().orEmpty().take(40), o["instruction"].text().orEmpty().trim().take(1400),
                keepSubject = (o["keep_subject"] as? JsonPrimitive)?.booleanOrNull ?: false, light = (o["relight"] as? JsonPrimitive)?.booleanOrNull ?: false)
        }

        fun parseSelection(text: String): Selection {
            val o = runCatching { json.parseToJsonElement(text.substring(text.indexOf('{'), text.lastIndexOf('}') + 1)).jsonObject }.getOrNull()
                ?: throw AiException("No se entendió la respuesta del modelo. Inténtalo de nuevo.")
            val label = o["label"].text().orEmpty().take(30)
            fun numbers(e: JsonElement?) = (e as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.floatOrNull?.div(1000f)?.coerceIn(0f, 1f) }.orEmpty()
            fun points(e: JsonElement?) = (e as? JsonArray).orEmpty().map(::numbers).filter { it.size == 2 }.map { Pt(it[1], it[0]) }
            val hints = (o["items"] as? JsonArray).orEmpty().take(12).mapNotNull { e ->
                val item = e as? JsonObject ?: return@mapNotNull null
                val b = numbers(item["box"]).takeIf { it.size == 4 && it[2] > it[0] && it[3] > it[1] }?.let { Target.Box(it[1], it[0], it[3], it[2]) }
                val inside = points(item["inside"]).take(4)
                if (b == null && inside.isEmpty()) null else Hint(b, inside, points(item["outside"]).take(4))
            }
            val kind = when (o["target"].text()) {
                "subject" -> Target.Kind.Subject
                "background" -> Target.Kind.Background
                "sky" -> Target.Kind.Sky
                else -> Target.Kind.Area
            }
            if (kind == Target.Kind.Area && hints.isEmpty()) throw AiException("No encontré eso en la foto. Descríbelo de otra forma.")
            return Selection(kind, hints, label)
        }

        fun ratio(s: String): Float? {
            val v = s.split(':').mapNotNull(String::toFloatOrNull)
            return if (v.size == 2 && v[1] > 0f) v[0] / v[1] else null
        }

        /** Nivel de resolución suficiente para una zona de [side] píxeles, sin pagar de más. */
        fun resolution(model: Recommended, side: Int): String? {
            val all = model.info.resolutions
            if (all.isEmpty()) return model.params["resolution"]
            val want = listOf("1K" to 1100, "1.5K" to 1600, "2K" to Int.MAX_VALUE).filter { it.first in all }
            return (want.firstOrNull { side <= it.second } ?: want.lastOrNull())?.first
        }

        private fun dataUrl(b: Bitmap, png: Boolean = false): String {
            val out = ByteArrayOutputStream()
            b.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 93, out)
            return "data:image/${if (png) "png" else "jpeg"};base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    }
}
