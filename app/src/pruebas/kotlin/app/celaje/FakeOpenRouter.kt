package app.celaje

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import app.celaje.ai.AiException
import app.celaje.ai.OpenRouter
import app.celaje.data.json
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Responde como OpenRouter sin usar la red: ubica el casco del retrato, encuentra una caja y pinta un disco en el centro de la imagen. */
class FakeOpenRouter : OpenRouter("prueba") {
    override fun request(path: String, body: JsonObject?): JsonObject = json.parseToJsonElement(
        when (path) {
            "images/models" -> json.encodeToString(
                JsonObject.serializer(),
                buildJsonObject {
                    putJsonArray("data") {
                        // FLUX se queda con pocas para ver el aviso de que no caben todas.
                        for (id in listOf("google/gemini-nano-banana-3", "openai/gpt-image-2.6-sunburst", "microsoft/mai-image-2.7")) addJsonObject {
                            put("id", id)
                            putJsonObject("supported_parameters") { putJsonObject("input_references") { put("max", 14) } }
                        }
                    }
                },
            )
            "chat/completions" -> {
                val target = if ("Select: " in body.toString())
                    """{\"target\":\"area\",\"items\":[{\"box\":[670,540,1000,995],\"inside\":[[850,800],[740,860]],\"outside\":[]}],\"label\":\"casco\"}"""
                else """{\"target\":\"area\",\"boxes\":[[350,350,600,650]],\"label\":\"Agregar un globo\"}"""
                """{"choices":[{"message":{"content":"$target"}}]}"""
            }
            else -> {
                val model = body!!["model"].toString()
                runBlocking { delay(if ("google" in model) 1500 else 4000) }
                if ("microsoft" in model) throw AiException("El modelo rechazó este pedido por sus normas de contenido.")
                val url = body["input_references"]!!.jsonArray[0].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
                val raw = Base64.decode(url.substringAfter(','), Base64.DEFAULT)
                val b = BitmapFactory.decodeByteArray(raw, 0, raw.size)!!.copy(Bitmap.Config.ARGB_8888, true)
                Canvas(b).drawCircle(b.width / 2f, b.height / 2f, b.width * 0.09f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if ("openai" in model) Color.BLUE else Color.RED })
                val out = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                """{"data":[{"b64_json":"${Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)}"}],"usage":{"cost":0.034}}"""
            }
        },
    ).jsonObject
}
