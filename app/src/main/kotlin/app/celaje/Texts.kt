package app.celaje

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import android.util.Log
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * Textos de la app en el idioma del teléfono o en el que se eligió en Ajustes. Están en `res/values` (inglés, para
 * cualquier idioma que no tenga traducción) y `res/values-es`. Sirven igual dentro y fuera de Compose: al cambiar
 * de idioma, lo que está a la vista se vuelve a escribir.
 */
object Texts {
    /** Idiomas que se pueden elegir, con su nombre en ese mismo idioma. */
    val LANGUAGES = listOf("en" to "English", "es" to "Español")

    private lateinit var app: Context
    private var resources by mutableStateOf<Resources?>(null)
    private val prefs get() = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val system get() = if (Build.VERSION.SDK_INT >= 33) app.getSystemService(LocaleManager::class.java) else null

    fun init(context: Context) {
        app = context.applicationContext ?: context
        resources = app.resources
        // Lo que se eligió en Android 12 o anterior se conserva al pasar a uno más nuevo.
        runCatching {
            val old = prefs.getString(LANGUAGE, null)
            if (old != null && system != null) {
                if (language == null) language = old
                prefs.edit().remove(LANGUAGE).apply()
            }
        }
        refresh()
    }

    /** Relee la configuración. Android la entrega de nuevo cuando cambia el idioma del teléfono. Si algo falla, sigue la que había. */
    fun refresh() {
        runCatching { resources = load(language) }.onFailure { Log.w("Contraluz", "Idioma", it) }
    }

    /** Región y formato de los números en el idioma de la app. */
    val locale: Locale get() = current().configuration.locales[0]

    /** Idioma elegido para la app, o null para seguir el del teléfono. Desde Android 13 es el mismo que muestran los ajustes del sistema. */
    var language: String?
        get() {
            val m = system ?: return prefs.getString(LANGUAGE, null)
            return m.applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language
        }
        set(v) {
            val m = system
            if (m != null) m.applicationLocales = if (v == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(v)
            else prefs.edit().putString(LANGUAGE, v).apply()
            resources = load(v)
        }

    /** Lo que hay que imponerle a una pantalla para que siga el idioma elegido. Desde Android 13 lo hace el sistema. */
    fun override(): Configuration? = if (system != null) null else language?.let { l -> Configuration().apply { setLocale(Locale.forLanguageTag(l)) } }

    private fun load(language: String?): Resources {
        val c = Configuration(app.resources.configuration)
        c.setLocales(if (language != null) LocaleList.forLanguageTags(language) else phone())
        return app.createConfigurationContext(c).resources
    }

    /** Los idiomas del teléfono, sin contar el que se eligió para la app. */
    private fun phone(): LocaleList = system?.systemLocales ?: app.resources.configuration.locales

    internal fun current(): Resources = checkNotNull(resources) { "Falta Texts.init" }

    private const val LANGUAGE = "language"
}

/** Texto [id] en el idioma de la app. */
fun str(@StringRes id: Int, vararg args: Any?): String = Texts.current().let { if (args.isEmpty()) it.getString(id) else it.getString(id, *args) }

/** Texto [id] en singular o plural según [count], que es también su primer dato. */
fun plural(@PluralsRes id: Int, count: Int, vararg args: Any?): String = Texts.current().getQuantityString(id, count, count, *args)
