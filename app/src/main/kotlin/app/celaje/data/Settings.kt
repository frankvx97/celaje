package app.celaje.data

import android.content.Context

/** Preferencias. La clave de OpenRouter va aparte, en [Vault]. */
class Settings(context: Context) {
    private val vault = Vault(context)
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Modelos de imagen elegidos la última vez; vacío si aún no se eligió ninguno. */
    var imageModels: List<String>
        get() = prefs.getString("image_models", null)?.split('\n')?.filter(String::isNotBlank).orEmpty()
        set(v) = prefs.edit().putString("image_models", v.joinToString("\n")).apply()

    /** Al pintar con un lápiz, presionar más hace el trazo más grueso. */
    var penPressure: Boolean
        get() = prefs.getBoolean("pen_pressure", true)
        set(v) = prefs.edit().putBoolean("pen_pressure", v).apply()

    var textModel: String
        get() = prefs.getString("text_model", null) ?: DEFAULT_TEXT_MODEL
        set(v) = prefs.edit().putString("text_model", v).apply()

    /** La guía ya se mostró sola una vez. */
    var guideSeen: Boolean
        get() = prefs.getBoolean("guide_seen", false)
        set(v) = prefs.edit().putBoolean("guide_seen", v).apply()

    var apiKey: String?
        get() = vault.secret
        set(v) { vault.secret = v?.trim()?.ifEmpty { null } }

    companion object {
        const val DEFAULT_TEXT_MODEL = "~google/gemini-flash-latest"
    }
}
