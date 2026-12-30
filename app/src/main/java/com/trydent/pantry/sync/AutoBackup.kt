package com.trydent.pantry.sync

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.trydent.pantry.data.LocalStore
import java.time.LocalDate

/**
 * Writes `pantry-YYYY-MM-DD.zip` into `Documents/Pantry Backups/` through MediaStore.Files (no storage
 * permission needed on API 29+; skipped on older) and keeps the newest 14.
 */
object AutoBackup {
    private const val DIR = "Documents/Pantry Backups/"
    private const val KEEP = 14

    /** True when done or not applicable; false to ask WorkManager to retry. */
    suspend fun run(context: Context, store: LocalStore): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        // A test copy must not write into (or prune) the real app's backup folder.
        if (context.packageName.endsWith(".test")) return true
        store.awaitLoaded()
        val cr = context.contentResolver
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val name = "pantry-${LocalDate.now()}.zip"
        return try {
            val existing = list(context)
            if (existing.none { it.second == name }) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, DIR)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = cr.insert(collection, values) ?: return false
                try {
                    cr.openOutputStream(uri)!!.use { store.exportBackup(it) }
                    cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                } catch (e: Exception) {
                    cr.delete(uri, null, null)
                    throw e
                }
            }
            list(context).sortedByDescending { it.second }.drop(KEEP).forEach { (id, _) ->
                cr.delete(ContentUris.withAppendedId(collection, id), null, null)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** (id, display name) of our backups in the folder. */
    private fun list(context: Context): List<Pair<Long, String>> {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val out = ArrayList<Pair<Long, String>>()
        context.contentResolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
            arrayOf(DIR, "pantry-%.zip"), null,
        )?.use { c ->
            while (c.moveToNext()) out += c.getLong(0) to c.getString(1)
        }
        return out
    }
}
