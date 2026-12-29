package prueba

import android.content.res.AssetManager
import android.graphics.Bitmap
import app.celaje.model.Edit
import app.celaje.render.Analysis
import app.celaje.render.OffscreenContext
import app.celaje.render.PhotoRenderer
import app.celaje.render.downscale
import kotlinx.cinterop.*
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.CoreGraphics.*
import platform.Foundation.*
import platform.UIKit.UIImage

fun recurso(n: String) = NSBundle.mainBundle.resourcePath + "/" + n

/** Abre una foto con el decodificador de iOS y la deja en memoria. */
fun abrir(n: String): Bitmap {
    val cg = UIImage(contentsOfFile = recurso(n)).CGImage!!
    val w = CGImageGetWidth(cg).toInt()
    val h = CGImageGetHeight(cg).toInt()
    val raw = ByteArray(w * h * 4)
    raw.usePinned {
        val ctx = CGBitmapContextCreate(
            it.addressOf(0), w.toULong(), h.toULong(), 8u, (w * 4).toULong(), CGColorSpaceCreateWithName(kCGColorSpaceSRGB),
            CGImageAlphaInfo.kCGImageAlphaNoneSkipLast.value,
        )
        CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), cg)
        CGContextRelease(ctx)
    }
    fun c(i: Int) = raw[i].toInt() and 255
    return Bitmap(w, h, IntArray(w * h) { (255 shl 24) or (c(it * 4) shl 16) or (c(it * 4 + 1) shl 8) or c(it * 4 + 2) })
}

fun Bitmap.imagen(): Image =
    Image.makeRaster(ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.OPAQUE), rgba(), width * 4)

fun Bitmap.png(): ByteArray = imagen().encodeToData(EncodedImageFormat.PNG)!!.bytes

/** El motor de la app, tal cual, sobre un contexto de iOS. */
class Motor(foto: String, lado: Int) {
    private val contexto = OffscreenContext()
    val foto = abrir(foto).let { val k = lado / maxOf(it.width, it.height).toFloat(); it.downscale((it.width * k).toInt(), (it.height * k).toInt()) }
    val r = PhotoRenderer(AssetManager()).also { it.setPhoto(this.foto, Analysis.of(this.foto)) }
    fun ver(e: Edit, lado: Int) = r.preview(e, lado)
}
