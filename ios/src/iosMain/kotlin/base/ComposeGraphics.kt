@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER", "PropertyName", "ConstPropertyName")
package androidx.compose.ui.graphics

import android.graphics.Bitmap

/** Para mostrar la imagen. Desde aquí ya no se vuelve a pintar en ella. */
fun Bitmap.asImageBitmap(): ImageBitmap {
    skia.setImmutable()
    return skia.asComposeImageBitmap()
}

fun android.graphics.Path.asComposePath(): Path = skia.asComposePath()
