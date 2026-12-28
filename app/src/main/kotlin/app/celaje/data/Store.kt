package app.celaje.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import app.celaje.model.Edit
import app.celaje.model.Preset
import app.celaje.render.AiMaps
import app.celaje.render.Plane
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

@Serializable
data class EditRecord(val uri: String, val updated: Long, val edit: Edit)

/** Ediciones, miniaturas y presets propios, guardados en el almacenamiento privado de la app. */
class Store(private val context: Context) {
    private val edits = File(context.filesDir, "edits").apply { mkdirs() }
    private val thumbs = File(context.filesDir, "thumbs").apply { mkdirs() }
    val layers = File(context.filesDir, "layers").apply { mkdirs() }
    private val maps = File(context.cacheDir, "maps-v2").apply {
        // Los mapas de versiones anteriores se detectaron peor: se recalculan.
        File(context.cacheDir, "maps").deleteRecursively()
        mkdirs()
    }
    private val presets = File(context.filesDir, "presets.json")

    private fun id(uri: Uri) = MessageDigest.getInstance("SHA-256").digest(uri.toString().toByteArray())
        .take(12).joinToString("") { "%02x".format(it) }

    fun load(uri: Uri): Edit = runCatching {
        json.decodeFromString(EditRecord.serializer(), File(edits, id(uri) + ".json").readText()).edit
    }.getOrDefault(Edit.EMPTY)

    @Synchronized
    fun save(uri: Uri, edit: Edit, thumb: Bitmap?) {
        val f = File(edits, id(uri) + ".json")
        if (edit.isIdentity) {
            f.delete()
            File(thumbs, id(uri) + ".jpg").delete()
            return
        }
        val tmp = File(edits, id(uri) + ".tmp")
        tmp.writeText(json.encodeToString(EditRecord.serializer(), EditRecord(uri.toString(), System.currentTimeMillis(), edit)))
        tmp.renameTo(f)
        thumb?.let { t -> File(thumbs, id(uri) + ".jpg").outputStream().use { t.compress(Bitmap.CompressFormat.JPEG, 88, it) } }
    }

    /** Fotos editadas, de la más reciente a la más antigua. */
    fun edited(): List<EditRecord> = edits.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { f -> runCatching { json.decodeFromString(EditRecord.serializer(), f.readText()) }.getOrNull() }
        .sortedByDescending { it.updated }

    fun thumb(uri: Uri): Bitmap? = File(thumbs, id(uri) + ".jpg").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    /** Guarda la imagen y la máscara de una capa. Devuelve los nombres de los dos archivos. */
    fun saveLayer(id: Long, image: Bitmap, mask: Bitmap): Pair<String, String> {
        File(layers, "$id.jpg").outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 96, it) }
        File(layers, "$id.png").outputStream().use { mask.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return "$id.jpg" to "$id.png"
    }

    /** Otra máscara para una capa ya guardada. Es un archivo nuevo, para poder deshacer el cambio. */
    fun saveMask(image: String, kind: String, mask: Bitmap): String {
        val name = "${image.removeSuffix(".jpg")}-$kind-${System.nanoTime()}.png"
        File(layers, name).outputStream().use { mask.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return name
    }

    /** La máscara con la que se creó una capa. */
    fun firstMask(image: String) = image.removeSuffix(".jpg") + ".png"

    /** Borra las capas que ninguna edición usa. Solo es seguro sin una foto abierta, porque deshacer las necesita. */
    fun pruneLayers() {
        val used = edited().flatMap { it.edit.layers }.flatMap { listOf(it.image, it.mask, firstMask(it.image)) }.toSet()
        layers.listFiles().orEmpty().filter { it.name !in used }.forEach { it.delete() }
    }

    fun source(uri: Uri, edit: Edit): Uri = edit.baseFile?.let(::File)?.takeIf { it.exists() }?.let { Uri.fromFile(it) } ?: uri

    /** Los mapas de la escena dependen de lo que se ve, así que las capas visibles forman parte de su clave. */
    fun mapsKey(uri: Uri, edit: Edit): Uri {
        val ids = edit.layers.filter { it.visible }.joinToString("-") { it.id.toString() }
        val s = source(uri, edit)
        return if (ids.isEmpty()) s else s.buildUpon().fragment("capas-$ids").build()
    }

    fun loadMaps(source: Uri): AiMaps? = runCatching {
        DataInputStream(File(maps, id(source)).inputStream().buffered()).use { s ->
            val w = s.readInt()
            val h = s.readInt()
            val focus = s.readFloat()
            fun plane(): Plane {
                val raw = ByteArray(w * h)
                s.readFully(raw)
                return Plane(w, h, FloatArray(w * h) { (raw[it].toInt() and 255) / 255f })
            }
            AiMaps(w, h, plane(), plane(), plane(), focus)
        }
    }.getOrNull()

    fun saveMaps(source: Uri, m: AiMaps) {
        val tmp = File(maps, id(source) + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { s ->
            s.writeInt(m.w)
            s.writeInt(m.h)
            s.writeFloat(m.focus)
            for (p in listOf(m.depth, m.subject, m.sky)) {
                s.write(ByteArray(p.d.size) { (p.d[it].coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte() })
            }
        }
        tmp.renameTo(File(maps, id(source)))
    }

    fun userPresets(): List<Preset> = runCatching {
        json.decodeFromString(ListSerializer(Preset.serializer()), presets.readText())
    }.getOrDefault(emptyList())

    fun saveUserPresets(list: List<Preset>) = presets.writeText(json.encodeToString(ListSerializer(Preset.serializer()), list))
}
