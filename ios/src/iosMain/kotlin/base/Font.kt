@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package androidx.compose.ui.text.font

import androidx.compose.ui.text.ExperimentalTextApi
import java.io.File
import android.content.res.AssetManager

private val held = HashMap<String, ByteArray>()

/** La tipografía de la app, leída de sus archivos. */
@OptIn(ExperimentalTextApi::class)
fun Font(res: String, weight: FontWeight, variationSettings: FontVariation.Settings): Font = androidx.compose.ui.text.platform.Font(
    "$res-${weight.weight}", held.getOrPut(res) { File(AssetManager.path("$res.ttf")).readBytes() }, weight, variationSettings = variationSettings,
)
