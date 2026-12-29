package app.celaje.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import app.celaje.Lock
import app.celaje.hold
import app.celaje.model.Edit
import app.celaje.model.Preset
import app.celaje.model.Step
import app.celaje.model.Timeline
import app.celaje.render.AiMaps
import app.celaje.render.PhotoRenderer
import app.celaje.render.Plane
import app.celaje.render.Relight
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
    /** Un archivo por foto con sus pasos y puntos de restauración, y una carpeta al lado con sus miniaturas. */
    private val history = File(context.filesDir, "history").apply { mkdirs() }
    private val maps = File(context.cacheDir, "maps-v4").apply {
        // Los mapas de versiones anteriores se detectaron peor: se recalculan.
        for (old in listOf("maps", "maps-v2", "maps-v3")) File(context.cacheDir, old).deleteRecursively()
        mkdirs()
    }
    private val lock = Lock()
    private val presets = File(context.filesDir, "presets.json")

    private fun id(uri: Uri) = MessageDigest.getInstance("SHA-256").digest(uri.toString().encodeToByteArray())
        .take(12).toByteArray().toHexString()

    fun load(uri: Uri): Edit = runCatching {
        json.decodeFromString(EditRecord.serializer(), File(edits, id(uri) + ".json").readText()).edit
    }.getOrDefault(Edit.EMPTY)

    fun save(uri: Uri, edit: Edit, thumb: Bitmap?): Unit = lock.hold {
        val f = File(edits, id(uri) + ".json")
        if (edit.isIdentity) {
            f.delete()
            File(thumbs, id(uri) + ".jpg").delete()
            return
        }
        val tmp = File(edits, id(uri) + ".tmp")
        tmp.writeText(json.encodeToString(EditRecord.serializer(), EditRecord(uri.toString(), System.currentTimeMillis(), edit)))
        tmp.renameTo(f)
        thumb?.let { saveThumb(uri, it) }
        Unit
    }

    fun saveThumb(uri: Uri, thumb: Bitmap): Unit = lock.hold {
        File(thumbs, id(uri) + ".jpg").outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        Unit
    }

    // --- Historial ---

    fun timeline(uri: Uri): Timeline = read(File(history, id(uri) + ".json")) ?: Timeline()

    private fun read(f: File) = runCatching { json.decodeFromString(Timeline.serializer(), f.readText()) }.getOrNull()

    fun saveTimeline(uri: Uri, t: Timeline): Unit = lock.hold {
        val f = File(history, id(uri) + ".json")
        val dir = File(history, id(uri))
        if (t.steps.size < 2 && t.points.isEmpty()) {
            f.delete()
            dir.deleteRecursively()
            return
        }
        val tmp = File(history, id(uri) + ".tmp")
        val small = t.trimmed()
        tmp.writeText(json.encodeToString(Timeline.serializer(), small))
        tmp.renameTo(f)
        val used = (small.steps + small.points).map { "${it.id}.jpg" }.toSet()
        dir.listFiles().orEmpty().filter { it.name !in used }.forEach { it.delete() }
    }

    fun stepThumb(uri: Uri, s: Step): Bitmap? = BitmapFactory.decodeFile(File(File(history, id(uri)), "${s.id}.jpg").path)

    fun saveStepThumb(uri: Uri, s: Step, b: Bitmap): Unit = lock.hold {
        val dir = File(history, id(uri)).apply { mkdirs() }
        File(dir, "${s.id}.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        Unit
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

    fun saveLight(id: Long, light: Relight) = "$id.luz".also { light.save(File(layers, it)) }

    /** Otra máscara para una capa ya guardada. Es un archivo nuevo, para poder deshacer el cambio. */
    fun saveMask(image: String, kind: String, mask: Bitmap): String {
        val name = "${image.removeSuffix(".jpg")}-$kind-${System.nanoTime()}.png"
        File(layers, name).outputStream().use { mask.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return name
    }

    /** La máscara con la que se creó una capa. */
    fun firstMask(image: String) = image.removeSuffix(".jpg") + ".png"

    /**
     * Borra las capas que ninguna edición ni historial usa, y los historiales abandonados: sin edición,
     * sin puntos guardados y sin tocar en un mes. Solo es seguro sin una foto abierta. Si algún historial
     * no se puede leer no borra nada, porque no se sabe qué capas necesita.
     */
    fun pruneLayers(now: Long = System.currentTimeMillis()) {
        val records = edited()
        val open = records.map { id(Uri.parse(it.uri)) }.toSet()
        val past = history.listFiles { f -> f.extension == "json" }.orEmpty().flatMap { f ->
            val t = read(f) ?: return
            if (t.points.isEmpty() && f.nameWithoutExtension !in open && now - f.lastModified() > ABANDONED) {
                f.delete()
                File(history, f.nameWithoutExtension).deleteRecursively()
                emptyList()
            } else t.edits
        }
        val used = (records.map { it.edit } + past).flatMap { it.layers }.flatMap { listOf(it.image, it.mask, firstMask(it.image), it.light) }.toSet()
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
            fun plane(): Plane {
                val raw = ByteArray(w * h)
                s.readFully(raw)
                return Plane(w, h, FloatArray(w * h) { (raw[it].toInt() and 255) / 255f })
            }
            AiMaps(w, h, plane(), plane(), plane(), plane().map { it * EDGE })
        }
    }.getOrNull()

    fun saveMaps(source: Uri, m: AiMaps) {
        val tmp = File(maps, id(source) + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { s ->
            s.writeInt(m.w)
            s.writeInt(m.h)
            for (p in listOf(m.depth, m.subject, m.sky, m.skyEdge.map { it / EDGE })) {
                s.write(ByteArray(p.d.size) { (p.d[it].coerceIn(0f, 1f) * 255f + 0.5f).toInt().toByte() })
            }
        }
        tmp.renameTo(File(maps, id(source)))
    }

    fun userPresets(): List<Preset> = runCatching {
        json.decodeFromString(ListSerializer(Preset.serializer()), presets.readText())
    }.getOrDefault(emptyList())

    fun saveUserPresets(list: List<Preset>) = presets.writeText(json.encodeToString(ListSerializer(Preset.serializer()), list))

    private companion object {
        /** Tope de skyEdge, que se guarda de 0 a 1. */
        const val EDGE = PhotoRenderer.EDGE_MAX
        const val ABANDONED = 30L * 24 * 60 * 60 * 1000
    }
}
