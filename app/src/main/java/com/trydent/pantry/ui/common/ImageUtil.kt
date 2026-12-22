package com.trydent.pantry.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Decodes an image Uri (camera/picker), honours EXIF rotation, caps the long edge and returns JPEG bytes. */
suspend fun loadJpeg(context: Context, uri: Uri, maxEdge: Int = 1800): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
        val bmp: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { dec, info, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = maxOf(info.size.width, info.size.height)
                if (long > maxEdge) {
                    val s = maxEdge.toFloat() / long
                    dec.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
                }
            }
        } else {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, opts)!! }
        }
        ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }.getOrNull()
}

/** Re-encodes [jpeg] at [quality] to shrink what is sent to an AI provider; returns the input when it can't be decoded. */
fun recompress(jpeg: ByteArray, quality: Int = 80): ByteArray = runCatching {
    val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
    ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
}.getOrDefault(jpeg)
