package app.celaje.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import app.celaje.R
import app.celaje.render.Device
import androidx.exifinterface.media.ExifInterface
import app.celaje.str
import java.io.File
import java.io.IOException
import kotlin.math.max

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

object Photos {
    const val ALBUM = "Contraluz"

    fun gallery(context: Context): List<Photo> {
        val out = ArrayList<Photo>()
        val cols = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME, MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT,
        )
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val taken = c.getLong(1)
                out += Photo(
                    ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, c.getLong(0)),
                    if (taken > 0) taken else c.getLong(2) * 1000, c.getString(3) ?: str(R.string.album_other), c.getInt(4), c.getInt(5),
                )
            }
        }
        return out.sortedByDescending { it.date }
    }

    /** Copia una foto recibida de otra app para conservar el acceso a ella. */
    fun import(context: Context, uri: Uri): Uri {
        if (uri.scheme == "file" || uri.authority == MediaStore.AUTHORITY && uri.path?.startsWith("/external") == true) return uri
        val dir = File(context.filesDir, "imports").apply { mkdirs() }
        val file = File(dir, "${System.currentTimeMillis()}.img")
        context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
            ?: throw IOException(str(R.string.photo_read_failed))
        return Uri.fromFile(file)
    }

    /** Abre la foto ya orientada y en sRGB. [side] limita el lado largo. */
    fun decode(context: Context, uri: Uri, side: Int?): Bitmap {
        val source = if (uri.scheme == "file") ImageDecoder.createSource(File(uri.path!!))
        else ImageDecoder.createSource(context.contentResolver, uri)
        val b = ImageDecoder.decodeBitmap(source) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val w = info.size.width
            val h = info.size.height
            val k = Device.limits.scale(w, h, side, Device.maxTexture)
            if (k < 1.0) d.setTargetSize(max((w * k).toInt(), 1), max((h * k).toInt(), 1))
        }
        if (b.config == Bitmap.Config.ARGB_8888) return b
        return b.copy(Bitmap.Config.ARGB_8888, false).also { b.recycle() }
    }

    /** Lado largo de la foto guardada, sin abrirla entera; null si el formato no lo dice. */
    fun longSide(context: Context, uri: Uri): Int? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        max(o.outWidth, o.outHeight).takeIf { it > 0 }
    }.getOrNull()

    fun thumbnail(context: Context, uri: Uri, side: Int): Bitmap =
        if (uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY) {
            context.contentResolver.loadThumbnail(uri, android.util.Size(side, side), null)
        } else decode(context, uri, side)

    private val KEEP = listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
        ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_METERING_MODE,
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
    )

    fun save(context: Context, bmp: Bitmap, source: Uri, o: ExportOptions): Uri {
        val resolver = context.contentResolver
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss_SSS", java.util.Locale.US).format(java.util.Date())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Contraluz_$stamp.${o.format.ext}")
            put(MediaStore.Images.Media.MIME_TYPE, o.format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException(str(R.string.file_create_failed))
        try {
            resolver.openOutputStream(uri)?.use {
                val f = if (o.format == ExportFormat.Png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (!bmp.compress(f, o.quality, it)) throw IOException(str(R.string.photo_save_failed))
            } ?: throw IOException(str(R.string.photo_write_failed))
            if (o.format == ExportFormat.Jpeg) runCatching { copyExif(context, source, uri, o.keepLocation) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun copyExif(context: Context, from: Uri, to: Uri, location: Boolean) {
        val original = if (location && from.scheme == "content") runCatching { MediaStore.setRequireOriginal(from) }.getOrDefault(from) else from
        val input = runCatching { context.contentResolver.openInputStream(original) }
            .getOrElse { context.contentResolver.openInputStream(from) } ?: return
        val a = input.use { ExifInterface(it) }
        context.contentResolver.openFileDescriptor(to, "rw")?.use { fd ->
            val b = ExifInterface(fd.fileDescriptor)
            for (t in KEEP) a.getAttribute(t)?.let { b.setAttribute(t, it) }
            if (location) a.latLong?.let { b.setLatLong(it[0], it[1]) }
            b.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            b.setAttribute(ExifInterface.TAG_SOFTWARE, "Contraluz")
            b.saveAttributes()
        }
    }
}
