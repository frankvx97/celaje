package app.celaje

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale
import platform.Foundation.NSLocale
import platform.Foundation.NSLocaleCountryCode
import platform.Foundation.currentLocale
import platform.Foundation.preferredLanguages

/**
 * Textos de la app en el idioma del teléfono o en el que se eligió en Ajustes. Salen de los mismos `res/values` y
 * `res/values-es` que usa Android, convertidos a Kotlin al compilar.
 */
object Texts {
    /** Idiomas que se pueden elegir, con su nombre en ese mismo idioma. */
    val LANGUAGES = listOf("en" to "English", "es" to "Español")

    private lateinit var app: Context
    private var shown by mutableStateOf("en")
    private val prefs get() = app.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context
        refresh()
    }

    /** Relee el idioma del teléfono, que pudo cambiar con la app abierta. */
    fun refresh() { shown = language ?: phone() }

    /** Región y formato de los números en el idioma de la app. */
    val locale: Locale
        get() = Locale(shown + (NSLocale.currentLocale.objectForKey(NSLocaleCountryCode) as? String)?.let { "_$it" }.orEmpty())

    /** Idioma elegido para la app, o null para seguir el del teléfono. */
    var language: String?
        get() = prefs.getString(LANGUAGE, null)
        set(v) {
            prefs.edit().putString(LANGUAGE, v).apply()
            shown = v ?: phone()
        }

    private fun phone() = if ((NSLocale.preferredLanguages.firstOrNull() as? String)?.startsWith("es") == true) "es" else "en"

    internal val spanish get() = shown == "es"

    private const val LANGUAGE = "language"
}

/** Texto [id] en el idioma de la app. */
fun str(id: Int, vararg args: Any?): String =
    (if (Texts.spanish) STRINGS_ES else STRINGS_EN)[id].let { if (args.isEmpty()) it else app.celaje.base.format(it, Texts.locale, args) }

/** Texto [id] en singular o plural según [count], que es también su primer dato. */
fun plural(id: Int, count: Int, vararg args: Any?): String =
    (if (Texts.spanish) PLURALS_ES else PLURALS_EN)[id].let { (one, other) -> app.celaje.base.format(if (count == 1) one else other, Texts.locale, arrayOf(count, *args)) }
