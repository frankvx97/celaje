package app.celaje.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import app.celaje.R
import app.celaje.base.toData
import app.celaje.render.Device
import app.celaje.str
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDataCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.kCGInterpolationHigh
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSMutableArray
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSURL
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.CGImageSourceRef
import platform.ImageIO.kCGImageDestinationLossyCompressionQuality
import platform.ImageIO.kCGImagePropertyExifDictionary
import platform.ImageIO.kCGImagePropertyGPSDictionary
import platform.ImageIO.kCGImagePropertyOrientation
import platform.ImageIO.kCGImagePropertyPixelHeight
import platform.ImageIO.kCGImagePropertyPixelWidth
import platform.ImageIO.kCGImagePropertyTIFFDictionary
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceShouldCacheImmediately
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.Photos.PHAccessLevelReadWrite
import platform.Photos.PHAsset
import platform.Photos.PHAssetChangeRequest
import platform.Photos.PHAssetCollection
import platform.Photos.PHAssetCollectionChangeRequest
import platform.Photos.PHAssetCollectionSubtypeAny
import platform.Photos.PHAssetCollectionSubtypeSmartAlbumScreenshots
import platform.Photos.PHAssetCollectionTypeAlbum
import platform.Photos.PHAssetCollectionTypeSmartAlbum
import platform.Photos.PHAssetCreationRequest
import platform.Photos.PHAssetMediaTypeImage
import platform.Photos.PHAssetResourceCreationOptions
import platform.Photos.PHAssetResourceTypePhoto
import platform.Photos.PHAuthorizationStatusAuthorized
import platform.Photos.PHAuthorizationStatusLimited
import platform.Photos.PHFetchResult
import platform.Photos.PHImageContentModeAspectFill
import platform.Photos.PHImageManager
import platform.Photos.PHImageRequestOptions
import platform.Photos.PHImageRequestOptionsDeliveryModeHighQualityFormat
import platform.Photos.PHImageRequestOptionsResizeModeFast
import platform.Photos.PHPhotoLibrary
import platform.UIKit.UIGraphicsPopContext
import platform.UIKit.UIGraphicsPushContext

/** La fototeca del teléfono: buscar, abrir y guardar fotos. Cada una se nombra `ph://` y su identificador. */
object Photos {
    const val ALBUM = "Contraluz"

    private fun PHFetchResult.assets(): List<PHAsset> = (0 until count.toInt()).map { objectAtIndex(it.convert()) as PHAsset }

    /**
     * Hay permiso para ver al menos parte de la fototeca. Se mira antes de cada consulta: sin respuesta todavía, consultar
     * ya abre el aviso de iOS, y ese aviso tiene que salir solo cuando la persona toca el botón.
     */
    val allowed get() = PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite).let { it == PHAuthorizationStatusAuthorized || it == PHAuthorizationStatusLimited }

    fun gallery(@Suppress("UNUSED_PARAMETER") context: Context): List<Photo> = autoreleasepool {
        if (!allowed) return@autoreleasepool emptyList()
        val album = HashMap<String, String>()
        // Una foto de iOS puede estar en varios álbumes: cuenta el primero, y antes los que creó la persona.
        for ((type, subtype) in listOf(PHAssetCollectionTypeAlbum to PHAssetCollectionSubtypeAny, PHAssetCollectionTypeSmartAlbum to PHAssetCollectionSubtypeSmartAlbumScreenshots)) {
            val found = PHAssetCollection.fetchAssetCollectionsWithType(type, subtype, null)
            for (i in 0 until found.count.toInt()) {
                val c = found.objectAtIndex(i.convert()) as PHAssetCollection
                val name = c.localizedTitle ?: continue
                PHAsset.fetchAssetsInAssetCollection(c, null).assets().forEach { album.getOrPut(it.localIdentifier) { name } }
            }
        }
        val other = str(R.string.album_other)
        PHAsset.fetchAssetsWithMediaType(PHAssetMediaTypeImage, null).assets().map { a ->
            Photo(uri(a.localIdentifier), ((a.creationDate?.timeIntervalSince1970 ?: 0.0) * 1000).toLong(), album[a.localIdentifier] ?: other, a.pixelWidth.toInt(), a.pixelHeight.toInt())
        }.sortedByDescending { it.date }
    }

    private fun uri(id: String) = Uri.parse("ph://$id")
    private fun asset(uri: Uri): PHAsset? =
        if (uri.scheme != "ph" || !allowed) null else PHAsset.fetchAssetsWithLocalIdentifiers(listOf(uri.path!!), null).firstObject as? PHAsset

    /** Copia una foto recibida de otra app para conservar el acceso a ella. */
    fun import(context: Context, uri: Uri): Uri {
        val dir = File(context.filesDir, "imports")
        if (uri.scheme != "file" || uri.path!!.startsWith(dir.path + "/")) return uri
        dir.mkdirs()
        val file = File(dir, "${System.currentTimeMillis()}.img")
        val from = File(uri.path!!)
        if (!from.exists()) throw IOException(str(R.string.photo_read_failed))
        from.copyTo(file)
        return Uri.fromFile(file)
    }

    /** El archivo de la foto, tal como está guardado. Puede tener que bajar de iCloud. */
    private fun data(uri: Uri): NSData {
        if (uri.scheme == "file") return File(uri.path!!).readBytes().toData()
        val a = asset(uri) ?: throw IOException(str(R.string.photo_read_failed))
        var out: NSData? = null
        PHImageManager.defaultManager().requestImageDataAndOrientationForAsset(a, wait()) { d, _, _, _ -> out = d }
        return out ?: throw IOException(str(R.string.photo_read_failed))
    }

    private fun wait() = PHImageRequestOptions().apply {
        synchronous = true
        networkAccessAllowed = true
        deliveryMode = PHImageRequestOptionsDeliveryModeHighQualityFormat
    }

    private fun <T> open(uri: Uri, work: (CGImageSourceRef) -> T): T = autoreleasepool {
        val held = CFBridgingRetain(data(uri))
        @Suppress("UNCHECKED_CAST")
        val source = CGImageSourceCreateWithData(held as platform.CoreFoundation.CFDataRef?, null)
        CFRelease(held)
        if (source == null) throw IOException(str(R.string.photo_read_failed))
        try { work(source) } finally { CFRelease(source) }
    }

    private fun key(k: CFStringRef?): String = CFBridgingRelease(platform.CoreFoundation.CFRetain(k)) as String

    @Suppress("UNCHECKED_CAST")
    private fun properties(s: CGImageSourceRef): Map<String, Any?> =
        (CFBridgingRelease(CGImageSourceCopyPropertiesAtIndex(s, 0u, null)) as? Map<String, Any?>).orEmpty()

    private fun size(s: CGImageSourceRef): Pair<Int, Int>? {
        val p = properties(s)
        val w = (p[key(kCGImagePropertyPixelWidth)] as? Number)?.toInt() ?: return null
        val h = (p[key(kCGImagePropertyPixelHeight)] as? Number)?.toInt() ?: return null
        return w to h
    }

    /** Abre la foto ya orientada y en sRGB. [side] limita el lado largo. */
    fun decode(@Suppress("UNUSED_PARAMETER") context: Context, uri: Uri, side: Int?): Bitmap = open(uri) { s ->
        val (w, h) = size(s) ?: throw IOException(str(R.string.photo_read_failed))
        val k = Device.limits.scale(w, h, side, Device.maxTexture)
        @Suppress("UNCHECKED_CAST")
        val options = CFBridgingRetain(
            mapOf<Any?, Any?>(
                key(kCGImageSourceCreateThumbnailFromImageAlways) to true, key(kCGImageSourceCreateThumbnailWithTransform) to true,
                key(kCGImageSourceShouldCacheImmediately) to true, key(kCGImageSourceThumbnailMaxPixelSize) to max((max(w, h) * k).toInt(), 1),
            ),
        ) as platform.CoreFoundation.CFDictionaryRef?
        val image = CGImageSourceCreateThumbnailAtIndex(s, 0u, options)
        CFRelease(options)
        if (image == null) throw IOException(str(R.string.photo_read_failed))
        try {
            val iw = CGImageGetWidth(image).toInt()
            val ih = CGImageGetHeight(image).toInt()
            Bitmap.createBitmap(iw, ih, Bitmap.Config.ARGB_8888).also { b ->
                paint(b) { CGContextDrawImage(it, CGRectMake(0.0, 0.0, iw.toDouble(), ih.toDouble()), image) }
            }
        } finally {
            CGImageRelease(image)
        }
    }

    /** Un lienzo de Core Graphics, en sRGB, sobre los píxeles de [b]. */
    private fun <T> paint(b: Bitmap, work: (CGContextRef?) -> T): T {
        val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
        val c = CGBitmapContextCreate(b.data, b.width.convert(), b.height.convert(), 8u, (b.width * 4).convert(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
        CGColorSpaceRelease(space)
        checkNotNull(c) { "Sin memoria para la foto" }
        CGContextSetInterpolationQuality(c, kCGInterpolationHigh)
        return try { work(c) } finally {
            CGContextRelease(c)
            b.touch()
        }
    }

    /** Lado largo de la foto guardada, sin abrirla entera; null si el formato no lo dice. */
    fun longSide(@Suppress("UNUSED_PARAMETER") context: Context, uri: Uri): Int? = runCatching {
        asset(uri)?.let { max(it.pixelWidth, it.pixelHeight).toInt() } ?: open(uri) { s -> size(s)?.let { (w, h) -> max(w, h) } }
    }.getOrNull()

    fun thumbnail(context: Context, uri: Uri, side: Int): Bitmap {
        val a = asset(uri) ?: return decode(context, uri, side)
        return autoreleasepool {
            var out: Bitmap? = null
            PHImageManager.defaultManager().requestImageForAsset(
                a, CGSizeMake(side.toDouble(), side.toDouble()), PHImageContentModeAspectFill,
                wait().apply { resizeMode = PHImageRequestOptionsResizeModeFast },
            ) { image, _ ->
                if (image == null) return@requestImageForAsset
                val (w, h) = image.size.useContents { (width * image.scale).toInt().coerceAtLeast(1) to (height * image.scale).toInt().coerceAtLeast(1) }
                out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                    paint(b) { c ->
                        // UIKit dibuja de arriba abajo y además endereza la foto.
                        CGContextTranslateCTM(c, 0.0, h.toDouble())
                        CGContextScaleCTM(c, 1.0, -1.0)
                        UIGraphicsPushContext(c)
                        image.drawInRect(CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()))
                        UIGraphicsPopContext()
                    }
                }
            }
            out ?: throw IOException(str(R.string.photo_read_failed))
        }
    }

    private val KEEP_EXIF = setOf(
        "DateTimeOriginal", "DateTimeDigitized", "OffsetTime", "OffsetTimeOriginal", "SubsecTimeOriginal", "LensModel", "LensMake",
        "FNumber", "ExposureTime", "ISOSpeedRatings", "FocalLength", "FocalLenIn35mmFilm", "Flash", "ExposureBiasValue", "WhiteBalance", "MeteringMode",
    )
    private val KEEP_TIFF = setOf("DateTime", "Make", "Model", "Artist", "Copyright")

    /** Los datos de la foto original que pasan a la copia. */
    private fun metadata(source: Uri, location: Boolean): Map<Any?, Any?> = open(source) { s ->
        val p = properties(s)
        fun part(k: CFStringRef?) = (p[key(k)] as? Map<*, *>).orEmpty()
        buildMap {
            put(key(kCGImagePropertyExifDictionary), part(kCGImagePropertyExifDictionary).filterKeys { it in KEEP_EXIF })
            put(key(kCGImagePropertyTIFFDictionary), part(kCGImagePropertyTIFFDictionary).filterKeys { it in KEEP_TIFF } + mapOf("Software" to "Contraluz", "Orientation" to 1))
            if (location) part(kCGImagePropertyGPSDictionary).takeIf { it.isNotEmpty() }?.let { put(key(kCGImagePropertyGPSDictionary), it) }
        }
    }

    private fun encode(bmp: Bitmap, source: Uri, o: ExportOptions): NSData = autoreleasepool {
        val jpeg = o.format == ExportFormat.Jpeg
        val extra = (if (jpeg) runCatching { metadata(source, o.keepLocation) }.getOrDefault(emptyMap()) else emptyMap()) +
            mapOf(key(kCGImagePropertyOrientation) to 1) + if (jpeg) mapOf(key(kCGImageDestinationLossyCompressionQuality) to o.quality / 100.0) else emptyMap()
        val image = paint(bmp) { CGBitmapContextCreateImage(it) }
        val out = CFDataCreateMutable(null, 0)
        val type = CFBridgingRetain(if (jpeg) "public.jpeg" else "public.png")
        val options = CFBridgingRetain(extra)
        @Suppress("UNCHECKED_CAST")
        val to = CGImageDestinationCreateWithData(out, type as CFStringRef?, 1u, null)
        try {
            if (image == null || to == null) throw IOException(str(R.string.photo_save_failed))
            @Suppress("UNCHECKED_CAST")
            CGImageDestinationAddImage(to, image, options as platform.CoreFoundation.CFDictionaryRef?)
            if (!CGImageDestinationFinalize(to)) throw IOException(str(R.string.photo_save_failed))
        } finally {
            CFRelease(options)
            CFRelease(type)
            if (to != null) CFRelease(to)
            CGImageRelease(image)
        }
        CFBridgingRelease(out) as NSData
    }

    fun save(context: Context, bmp: Bitmap, source: Uri, o: ExportOptions): Uri {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(System.currentTimeMillis()))
        // Solo se guarda la última copia, para compartirla aunque no haya permiso de leer la fototeca.
        val dir = File(context.cacheDir, "guardadas").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "Contraluz_$stamp.${o.format.ext}")
        val url = NSURL.fileURLWithPath(file.real)
        if (!encode(bmp, source, o).writeToFile(file.real, true)) throw IOException(str(R.string.file_create_failed))
        val album = if (PHPhotoLibrary.authorizationStatusForAccessLevel(PHAccessLevelReadWrite) == PHAuthorizationStatusAuthorized) album() else null
        var id: String? = null
        change {
            val r = PHAssetCreationRequest.creationRequestForAsset()
            r.addResourceWithType(PHAssetResourceTypePhoto, url, PHAssetResourceCreationOptions().apply { originalFilename = file.name })
            val made = r.placeholderForCreatedAsset
            id = made?.localIdentifier
            if (album != null && made != null) PHAssetCollectionChangeRequest.changeRequestForAssetCollection(album)?.addAssets(NSMutableArray().apply { addObject(made) })
        }
        val saved = uri(id ?: throw IOException(str(R.string.photo_save_failed)))
        last = saved to file
        return saved
    }

    /** El álbum de la app. Se crea la primera vez. */
    private fun album(): PHAssetCollection? = runCatching {
        fun find(): PHAssetCollection? {
            val all = PHAssetCollection.fetchAssetCollectionsWithType(PHAssetCollectionTypeAlbum, PHAssetCollectionSubtypeAny, null)
            return (0 until all.count.toInt()).map { all.objectAtIndex(it.convert()) as PHAssetCollection }.firstOrNull { it.localizedTitle == ALBUM }
        }
        find() ?: run {
            change { PHAssetCollectionChangeRequest.creationRequestForAssetCollectionWithTitle(ALBUM) }
            find()
        }
    }.getOrNull()

    private fun change(work: () -> Unit) = memScoped {
        val e = alloc<ObjCObjectVar<NSError?>>()
        if (!PHPhotoLibrary.sharedPhotoLibrary().performChangesAndWait(work, e.ptr)) {
            android.util.Log.e("Contraluz", "Fototeca: ${e.value?.localizedDescription}")
            throw IOException(str(R.string.photo_write_failed))
        }
    }

    private var last: Pair<Uri, File>? = null

    /** Un archivo con la foto, para entregarla a otra app. */
    internal fun file(context: Context, uri: Uri, mime: String): File {
        last?.takeIf { it.first == uri && it.second.exists() }?.let { return it.second }
        val out = File(File(context.cacheDir, "guardadas").apply { mkdirs() }, "Contraluz." + if (mime == "image/png") "png" else "jpg")
        data(uri).writeToFile(out.real, true)
        return out
    }
}
