package app.celaje.ai

import android.content.Context
import app.celaje.Lock
import app.celaje.R
import app.celaje.data.json
import app.celaje.hold
import app.celaje.str
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.concurrent.Volatile

/** Modelo de la lista corta. Los datos están en assets/models.json, para poder actualizarla sin tocar código. */
@Serializable
data class Recommended(
    val id: String,
    @SerialName("nombre") val name: String,
    @SerialName("marca") val maker: String = "",
    /** Por idioma. */
    @SerialName("descripcion") private val notes: Map<String, String> = emptyMap(),
    @SerialName("usd_aprox") val price: List<Double> = emptyList(),
    @SerialName("marcado_por_defecto") val featured: Boolean = false,
    @SerialName("modelo_unico_por_defecto") val first: Boolean = false,
    @SerialName("parametros") val params: Map<String, String> = emptyMap(),
    /** Proveedor que admite una máscara exacta, si lo hay. */
    @SerialName("mascara") val maskProvider: String? = null,
) {
    val note get() = (notes[str(R.string.language_code)] ?: notes["en"]).orEmpty()

    @kotlinx.serialization.Transient var info: ModelInfo = ModelInfo(id, name)
}

@Serializable
private class ModelList(@SerialName("modelos") val models: List<Recommended>)

/** Modelos de imagen disponibles: los recomendados y, si se piden, todos los de OpenRouter. */
class ModelCatalog(context: Context) {
    val recommended: List<Recommended> =
        json.decodeFromString(ModelList.serializer(), context.assets.open("models.json").bufferedReader().use { it.readText() }).models

    private val lock = Lock()
    @Volatile private var all: List<ModelInfo>? = null

    /** Consulta el catálogo una vez por sesión. Hace red: no llamar desde el hilo principal. */
    fun load(api: OpenRouter): List<ModelInfo> = lock.hold {
        all ?: api.imageModels().also { list ->
            all = list
            for (r in recommended) list.find { it.id == r.id }?.let { r.info = it }
        }
    }

    fun find(id: String): Recommended =
        recommended.find { it.id == id } ?: (all?.find { it.id == id } ?: ModelInfo(id, id.substringAfter('/'))).let(::wrap)

    fun wrap(m: ModelInfo) = recommended.find { it.id == m.id }
        ?: Recommended(m.id, m.name.substringAfter(": "), m.name.substringBefore(": ", "")).apply { info = m }

    companion object {
        const val MAX = 4
    }
}
