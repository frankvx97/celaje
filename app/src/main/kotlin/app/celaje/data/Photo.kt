package app.celaje.data

import android.net.Uri

data class Photo(val uri: Uri, val date: Long, val album: String, val width: Int = 0, val height: Int = 0)

enum class ExportFormat(val label: String, val mime: String, val ext: String) {
    Jpeg("JPEG", "image/jpeg", "jpg"), Png("PNG", "image/png", "png")
}

data class ExportOptions(
    val format: ExportFormat = ExportFormat.Jpeg,
    val quality: Int = 95,
    /** Lado largo en píxeles; null conserva el tamaño original. */
    val maxSide: Int? = null,
    val keepLocation: Boolean = false,
)
