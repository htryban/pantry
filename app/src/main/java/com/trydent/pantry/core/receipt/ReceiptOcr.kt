package com.trydent.pantry.core.receipt

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/** A recognised text line with its bounding box (pixels). */
data class OcrLine(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerY: Double get() = (top + bottom) / 2.0
    val height: Int get() = (bottom - top).coerceAtLeast(1)
}

/** On-device (offline, bundled Latin model) OCR for receipts. */
object ReceiptOcr {
    /** Recognise [uri] (content:// or file://) and return text rows, top to bottom. */
    suspend fun recognize(context: Context, uri: Uri): List<String> =
        run(InputImage.fromFilePath(context.applicationContext, uri))

    suspend fun recognize(bitmap: Bitmap, rotationDegrees: Int = 0): List<String> =
        run(InputImage.fromBitmap(bitmap, rotationDegrees))

    private suspend fun run(image: InputImage): List<String> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = recognizer.process(image).await()
            val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
                val b = l.boundingBox ?: return@mapNotNull null
                OcrLine(l.text, b.left, b.top, b.right, b.bottom)
            }
            return mergeRows(lines)
        } finally {
            recognizer.close()
        }
    }

    /**
     * Joins lines that share a baseline (an item name and its price are often separate ML Kit
     * lines/blocks) into one row, ordered top-to-bottom and left-to-right. Pure; unit tested.
     */
    fun mergeRows(lines: List<OcrLine>): List<String> {
        val sorted = lines.filter { it.text.isNotBlank() }.sortedBy { it.centerY }
        val rows = ArrayList<MutableList<OcrLine>>()
        for (l in sorted) {
            val row = rows.lastOrNull()
            if (row != null) {
                val avgY = row.sumOf { it.centerY } / row.size
                val h = minOf(row.minOf { it.height }, l.height)
                if (kotlin.math.abs(l.centerY - avgY) <= h * 0.6) { row.add(l); continue }
            }
            rows.add(mutableListOf(l))
        }
        return rows.map { r -> r.sortedBy { it.left }.joinToString("  ") { it.text.trim() } }
    }
}
