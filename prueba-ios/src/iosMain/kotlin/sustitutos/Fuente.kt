@file:Suppress("PackageDirectoryMismatch", "unused")
package androidx.compose.ui.text.font

import androidx.compose.ui.text.ExperimentalTextApi
import kotlinx.cinterop.*
import platform.Foundation.*

/** La misma llamada que en Android, leyendo manrope.ttf de los recursos de la app. */
@OptIn(ExperimentalTextApi::class)
fun Font(res: String, weight: FontWeight, variationSettings: FontVariation.Settings): Font {
    val d = NSData.dataWithContentsOfFile(NSBundle.mainBundle.resourcePath + "/$res.ttf") ?: error("Falta $res")
    return androidx.compose.ui.text.platform.Font("$res-${weight.weight}", d.bytes!!.readBytes(d.length.toInt()), weight, variationSettings = variationSettings)
}
