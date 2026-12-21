package cn.shipan.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream

internal fun InputStream.readBounded(limit: Int): ByteArray {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(bytes.size() + count <= limit)
        bytes.write(buffer, 0, count)
    }
    return bytes.toByteArray()
}

/** Read only the chosen image. Uploading the rendered pixels omits the original EXIF metadata. */
internal fun readPhoto(resolver: ContentResolver, uri: Uri): Bitmap {
    val bytes = requireNotNull(resolver.openInputStream(uri)).use { it.readBounded(24 * 1024 * 1024) }
    val options = BitmapFactory.Options().apply {
        inSampleSize = 1
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val longest = maxOf(options.outWidth, options.outHeight)
    require(longest > 0)
    while (longest / options.inSampleSize > 2048) options.inSampleSize *= 2
    options.inJustDecodeBounds = false
    val image = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
    val orientation = runCatching {
        ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
    }.getOrDefault(1)
    val transform = Matrix().apply {
        val scale = minOf(1f, 1280f / maxOf(image.width, image.height))
        setScale(scale, scale)
        when (orientation) {
            3, 4 -> postRotate(180f)
            5, 6 -> postRotate(90f)
            7, 8 -> postRotate(-90f)
        }
        if (orientation in listOf(2, 4, 5, 7)) postScale(-1f, 1f)
    }
    return Bitmap.createBitmap(image, 0, 0, image.width, image.height, transform, true)
}
