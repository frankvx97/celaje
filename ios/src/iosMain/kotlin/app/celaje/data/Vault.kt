package app.celaje.data

import android.content.Context
import app.celaje.base.toBytes
import app.celaje.base.toData
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.UIKit.UIApplication

/** Guarda la clave de OpenRouter en el llavero del teléfono, sin copias en otros equipos. */
class Vault(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var secret: String?
        get() = query { q ->
            CFDictionaryAddValue(q, kSecReturnData, kCFBooleanTrue)
            memScoped {
                val out = alloc<CFTypeRefVar>()
                if (SecItemCopyMatching(q, out.ptr) == errSecSuccess) (CFBridgingRelease(out.value) as? NSData)?.toBytes()?.decodeToString() else null
            }
        }
        set(v) {
            query { SecItemDelete(it) }
            prefs.edit().putBoolean(KNOWN, true).apply()
            if (v == null) return
            val status = query { q ->
                val data = CFBridgingRetain(v.encodeToByteArray().toData())
                CFDictionaryAddValue(q, kSecValueData, data)
                CFDictionaryAddValue(q, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
                SecItemAdd(q, null).also { CFRelease(data) }
            }
            if (status != errSecSuccess) android.util.Log.e("Contraluz", "El llavero no guardó la clave ($status)")
        }

    init {
        // El llavero sobrevive a desinstalar la app: una instalación nueva empieza sin clave, como en Android.
        // Con el teléfono recién encendido y sin desbloquear no se puede leer nada: ahí no se decide.
        if (!prefs.getBoolean(KNOWN, false) && UIApplication.sharedApplication.protectedDataAvailable) secret = null
    }

    private fun <T> query(work: (CFMutableDictionaryRef?) -> T): T {
        val q = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        val name = CFBridgingRetain(ALIAS)
        CFDictionaryAddValue(q, kSecClass, kSecClassGenericPassword)
        CFDictionaryAddValue(q, kSecAttrService, name)
        CFDictionaryAddValue(q, kSecAttrAccount, name)
        CFRelease(name)
        return try { work(q) } finally { CFRelease(q) }
    }

    private companion object {
        // No cambiar: con otro nombre se perdería la clave ya guardada en el teléfono.
        const val ALIAS = "celaje_api_key"
        const val KNOWN = "vault"
    }
}
