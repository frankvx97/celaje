package app.celaje.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Preferencias. La clave de OpenRouter se cifra con una llave que nunca sale del teléfono. */
class Settings(context: Context) {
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
        get() = prefs.getString("api_key", null)?.let { runCatching { decrypt(it) }.getOrNull() }
        set(v) {
            if (v.isNullOrBlank()) prefs.edit().remove("api_key").apply()
            else prefs.edit().putString("api_key", encrypt(v.trim())).apply()
        }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private fun encrypt(s: String): String {
        val c = Cipher.getInstance(ALGO).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(c.iv + c.doFinal(s.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(s: String): String {
        val raw = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance(ALGO).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12)) }
        return String(c.doFinal(raw, 12, raw.size - 12))
    }

    companion object {
        const val DEFAULT_TEXT_MODEL = "~google/gemini-flash-latest"
        // No cambiar: con otro alias se perdería la clave ya guardada en el teléfono.
        private const val ALIAS = "celaje_api_key"
        private const val ALGO = "AES/GCM/NoPadding"
    }
}
