package com.trydent.pantry.ui.common

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File

private const val CAPTURE_DIR = "capture"
private const val STALE_MS = 24L * 60 * 60 * 1000

/**
 * Returns a function that takes a photo with the camera app and hands its Uri to [onPhoto]. Asks for the CAMERA
 * permission first (with it in the manifest, the camera app can't be started without it), and calls [onDenied] when
 * that is refused or no camera app can be opened. The photo is a temporary file in cache/capture: whoever gets it
 * should [deleteCapture] it once it has been read or discarded; leftovers older than a day are removed on the next capture.
 */
@Composable
fun rememberPhotoCapture(prefix: String, onDenied: () -> Unit, onPhoto: (Uri) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val denied by rememberUpdatedState(onDenied)
    val photo by rememberUpdatedState(onPhoto)
    // The app's process can be killed while the camera app is open, so the target survives as a string.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = pending?.toUri()
        pending = null
        if (u != null) { if (ok) photo(u) else deleteCapture(ctx, u) }
    }
    fun launch() {
        deleteStaleCaptures(ctx)
        val f = File(File(ctx.cacheDir, CAPTURE_DIR).apply { mkdirs() }, "$prefix-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
        pending = uri.toString()
        try { take.launch(uri) } catch (e: ActivityNotFoundException) {
            pending = null; f.delete(); denied()
        } catch (e: SecurityException) {
            pending = null; f.delete(); denied()
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) launch() else denied() }
    return {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launch()
        else ask.launch(Manifest.permission.CAMERA)
    }
}

/** Deletes a photo made by [rememberPhotoCapture]; any other Uri (a picked image) is left alone. */
fun deleteCapture(ctx: Context, uri: Uri?) {
    if (uri == null || uri.authority != "${ctx.packageName}.fileprovider") return
    val name = uri.lastPathSegment ?: return
    runCatching { File(File(ctx.cacheDir, CAPTURE_DIR), name).delete() }
}

private fun deleteStaleCaptures(ctx: Context) {
    val cutoff = System.currentTimeMillis() - STALE_MS
    runCatching { File(ctx.cacheDir, CAPTURE_DIR).listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() } }
}

/** Opens this app's page in system settings (to allow the camera there). */
fun openAppSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** The snackbar for a refused camera permission, with a Settings action. */
suspend fun SnackbarHostState.showCameraDenied(ctx: Context) {
    currentSnackbarData?.dismiss()
    val r = showSnackbar("Pantry needs camera access to take photos.", "Settings", duration = SnackbarDuration.Long)
    if (r == SnackbarResult.ActionPerformed) openAppSettings(ctx)
}
