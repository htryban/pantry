package com.trydent.pantry.core.importer

/** Isolated so everything else stays JVM-testable. Re-encodes non-JPEG images using android.graphics. */
internal object ImageCodec {
    /** Replaceable in tests. Returns JPEG bytes or null on failure. */
    var reencoder: (ByteArray) -> ByteArray? = ::androidReencode

    fun isJpeg(b: ByteArray) =
        b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()

    fun ensureJpeg(b: ByteArray): ByteArray? = if (isJpeg(b)) b else try { reencoder(b) } catch (_: Throwable) { null }

    private fun androidReencode(b: ByteArray): ByteArray? {
        val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, opts)
        var sample = 1
        while (opts.outWidth / sample > 2400 || opts.outHeight / sample > 2400) sample *= 2
        val bmp = android.graphics.BitmapFactory.decodeByteArray(
            b, 0, b.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        val flat = android.graphics.Bitmap.createBitmap(bmp.width, bmp.height, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(flat)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(bmp, 0f, 0f, null)
        val out = java.io.ByteArrayOutputStream()
        flat.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle(); flat.recycle()
        return out.toByteArray()
    }
}
