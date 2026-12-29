package app.celaje

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers
import java.io.File

/** ImageDecoder solo funciona en Android; en la JVM se lee el archivo con BitmapFactory. */
@Implements(ImageDecoder::class)
class FakeImageDecoder {
    companion object {
        @JvmStatic
        @Implementation
        @Suppress("unused", "UNUSED_PARAMETER")
        fun decodeBitmap(source: ImageDecoder.Source, listener: ImageDecoder.OnHeaderDecodedListener?): Bitmap =
            BitmapFactory.decodeFile(ReflectionHelpers.getField<File>(source, "mFile").path)
    }
}
