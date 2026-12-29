@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package java.security

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH

class MessageDigest private constructor() {
    fun digest(b: ByteArray): ByteArray {
        val out = UByteArray(CC_SHA256_DIGEST_LENGTH)
        out.usePinned { o ->
            if (b.isEmpty()) CC_SHA256(null, 0u, o.addressOf(0))
            else b.usePinned { CC_SHA256(it.addressOf(0), b.size.convert(), o.addressOf(0)) }
        }
        return out.toByteArray()
    }

    companion object {
        fun getInstance(name: String): MessageDigest { check(name == "SHA-256"); return MessageDigest() }
    }
}
