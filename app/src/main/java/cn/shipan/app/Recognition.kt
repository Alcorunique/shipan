package cn.shipan.app

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal sealed interface MealInput {
    data class Text(val text: String) : MealInput
    data class Photo(val image: Bitmap) : MealInput
}

/** The editor calls recognizers on an IO dispatcher, after consent for remote requests. */
internal fun interface MealRecognizer {
    fun recognize(input: MealInput): List<Food>
}

internal object LocalRecognizer : MealRecognizer {
    override fun recognize(input: MealInput): List<Food> = when (input) {
        is MealInput.Text -> parseFoods(input.text)
        is MealInput.Photo -> parseFoods("一碗米饭、番茄炒蛋").map {
            it.copy(source = "图片模拟估算 · 份量、用油待核对")
        }
    }
}

/** The endpoint owns all credentials. Nutrients describe the returned portion, per item. */
internal class ServerRecognizer(address: String) : MealRecognizer {
    private val uri = URI(address.trim()).also {
        require(it.scheme.equals("https", true) && !it.host.isNullOrBlank() && it.userInfo == null)
    }
    val host: String get() = uri.host

    override fun recognize(input: MealInput): List<Food> {
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doOutput = true
            connection.connectTimeout = 10_000
            connection.readTimeout = 25_000
            connection.setRequestProperty("Accept", "application/json")
            val body = when (input) {
                is MealInput.Photo -> {
                    connection.setRequestProperty("Content-Type", "image/jpeg")
                    ByteArrayOutputStream().use {
                        val image = input.image
                        val longest = maxOf(image.width, image.height)
                        val output = if (longest <= 1280) image else Bitmap.createScaledBitmap(
                            image, maxOf(1, image.width * 1280 / longest), maxOf(1, image.height * 1280 / longest), true)
                        check(output.compress(Bitmap.CompressFormat.JPEG, 86, it))
                        it.toByteArray()
                    }
                }
                is MealInput.Text -> {
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    JSONObject().put("text", input.text).toString().toByteArray()
                }
            }
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            check(connection.responseCode in 200..299)
            val json = connection.inputStream.use { it.readBounded(256 * 1024).decodeToString() }
            val items = JSONObject(json).getJSONArray("foods")
            require(items.length() in 1..50)
            List(items.length()) { index ->
                val row = items.getJSONObject(index)
                val name = (row.get("name") as String).trim()
                val grams = row.getDouble("grams")
                require(name.length in 1..60 && grams in 0.001..100_000.0)
                val values = listOf("kcal", "protein", "carbs", "fat").map { key ->
                    if (row.isNull(key)) null else row.getDouble(key).also { require(it in 0.0..1e6) }
                }
                val note = (row.opt("uncertainty") as? String)?.trim()?.take(60).orEmpty()
                Food(name, grams, values, "服务端估算" + if (note.isBlank()) "" else " · ${note}")
            }
        } finally {
            connection.disconnect()
        }
    }
}

private fun InputStream.readBounded(limit: Int): ByteArray {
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
