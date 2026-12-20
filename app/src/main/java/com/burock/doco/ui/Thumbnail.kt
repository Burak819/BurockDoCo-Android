package com.burock.doco.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val SIDE = 640
private const val MAX_BYTES = 8_000_000

private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** The picture at [url], or [placeholder] until it is there (or if it cannot be had). */
@Composable
fun Thumbnail(url: String?, modifier: Modifier, crop: Boolean = true, placeholder: @Composable () -> Unit) {
    val picture by produceState(url?.let(cache::get), url) {
        if (value == null && url != null) value = withContext(Dispatchers.IO) { runCatching { load(url) }.getOrNull() }
    }
    picture?.let { Image(it.asImageBitmap(), null, modifier, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit) } ?: placeholder()
}

private fun load(url: String): Bitmap? {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 10_000
    val bytes = try {
        connection.inputStream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                out.write(buffer, 0, count)
                if (out.size() > MAX_BYTES) return null
            }
            out.toByteArray()
        }
    } finally {
        connection.disconnect()
    }
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
    var sample = 1
    while (minOf(size.outWidth, size.outHeight) / (sample * 2) >= SIDE / 2) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?.also { cache.put(url, it) }
}
