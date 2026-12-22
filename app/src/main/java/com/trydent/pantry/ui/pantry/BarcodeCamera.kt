package com.trydent.pantry.ui.pantry

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode as MlBarcode
import com.google.mlkit.vision.common.InputImage
import com.trydent.pantry.core.receipt.Barcode
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "BarcodeCamera"
private const val DEFAULT_ZOOM = 1.5f

private suspend fun <T> ListenableFuture<T>.awaitFuture(ctx: Context): T = suspendCancellableCoroutine { c ->
    addListener({ try { c.resume(get()) } catch (e: Exception) { c.resumeWithException(e) } }, ContextCompat.getMainExecutor(ctx))
}

/**
 * Live camera preview that reads EAN-13, EAN-8, UPC-A and UPC-E barcodes with ML Kit (bundled, no Play services).
 * [onCode] gets the 13-digit code of every read whose check digit is valid, on the main thread, many times a second
 * while one is in view: the caller decides what counts as a scan. [onProblem] is called once with a message when the
 * camera or the decoder can't work. The camera is bound to the lifecycle and released when this leaves the screen.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
internal fun BarcodeCamera(onCode: (String) -> Unit, onProblem: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val code by rememberUpdatedState(onCode)
    val problem by rememberUpdatedState(onProblem)

    var request by remember { mutableStateOf<SurfaceRequest?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var noCamera by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }

    val selector = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
            .build()
    }
    val preview = remember {
        Preview.Builder().setResolutionSelector(selector).build().also { p -> p.setSurfaceProvider { r -> request = r } }
    }
    val analysis = remember {
        ImageAnalysis.Builder().setResolutionSelector(selector).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
    }

    DisposableEffect(Unit) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(MlBarcode.FORMAT_EAN_13, MlBarcode.FORMAT_EAN_8, MlBarcode.FORMAT_UPC_A, MlBarcode.FORMAT_UPC_E)
                .build(),
        )
        val alive = AtomicBoolean(true)
        val reported = AtomicBoolean(false)
        fun fail(e: Throwable) {
            Log.w(TAG, "Barcode decoding failed", e)
            if (alive.get() && reported.compareAndSet(false, true)) {
                val msg = "Barcode reading isn't working: ${e.message ?: e.javaClass.simpleName}"
                ContextCompat.getMainExecutor(ctx).execute { if (alive.get()) problem(msg) }
            }
        }
        analysis.setAnalyzer(executor) { proxy ->
            val media = proxy.image
            if (media == null || !alive.get()) { proxy.close(); return@setAnalyzer }
            try {
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { found ->
                        // Some versions report a UPC-E as its 12-digit UPC-A; only 6 to 8 digits need expanding.
                        val read = found.firstNotNullOfOrNull { b ->
                            val raw = b.rawValue ?: return@firstNotNullOfOrNull null
                            Barcode.fromScan(raw, upcE = b.format == MlBarcode.FORMAT_UPC_E && raw.length < 12)
                        }
                        if (read != null && alive.get()) code(read)
                    }
                    .addOnFailureListener { fail(it) }
                    .addOnCompleteListener { proxy.close() }
            } catch (e: Exception) {
                proxy.close()
                fail(e)
            }
        }
        onDispose {
            alive.set(false)
            analysis.clearAnalyzer()
            executor.execute { runCatching { scanner.close() } }
            executor.shutdown()
        }
    }

    // Bind to the lifecycle: back camera, else any camera, else say there is none.
    LaunchedEffect(owner) {
        val provider = try { ProcessCameraProvider.getInstance(ctx).awaitFuture(ctx) } catch (e: Exception) {
            Log.w(TAG, "Camera provider failed", e)
            problem("Couldn't start the camera: ${e.message ?: e.javaClass.simpleName}")
            return@LaunchedEffect
        }
        try {
            val use = when {
                provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                else -> { noCamera = true; return@LaunchedEffect }
            }
            val cam = provider.bindToLifecycle(owner, use, preview, analysis)
            camera = cam
            hasFlash = cam.cameraInfo.hasFlashUnit()
            // Big phone sensors can't focus close up; a little zoom lets the phone stay further from the package.
            cam.cameraInfo.zoomState.value?.let { z ->
                if (z.minZoomRatio <= DEFAULT_ZOOM && z.maxZoomRatio >= DEFAULT_ZOOM) cam.cameraControl.setZoomRatio(DEFAULT_ZOOM)
            }
            awaitCancellation()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Camera bind failed", e)
            problem("Couldn't start the camera: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            camera = null
            runCatching { provider.unbind(preview, analysis) }
        }
    }

    LaunchedEffect(camera, torch) { camera?.cameraControl?.enableTorch(torch) }

    // The activity handles rotation and fold changes itself, so the use cases are told the display rotation here.
    fun applyRotation() {
        val r = view.display?.rotation ?: Surface.ROTATION_0
        preview.targetRotation = r
        analysis.targetRotation = r
    }
    LaunchedEffect(configuration, camera) { applyRotation() }
    DisposableEffect(Unit) {
        val dm = ctx.getSystemService(DisplayManager::class.java)
        val l = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) { applyRotation() }
        }
        dm.registerDisplayListener(l, null)
        onDispose { dm.unregisterDisplayListener(l) }
    }

    Box(modifier) {
        request?.let {
            CameraXViewfinder(
                surfaceRequest = it, modifier = Modifier.fillMaxSize(), implementationMode = ImplementationMode.EMBEDDED,
                contentScale = ContentScale.Crop, isTapToFocusEnabled = false, isPinchToZoomEnabled = false,
            )
        }
        if (noCamera) Text("No camera found on this device.", Modifier.align(Alignment.Center).padding(24.dp), color = Color.White, textAlign = TextAlign.Center)
        if (hasFlash) IconButton(
            onClick = { torch = !torch },
            Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape),
        ) { Icon(if (torch) Icons.Default.FlashOn else Icons.Default.FlashOff, if (torch) "Turn flashlight off" else "Turn flashlight on", tint = Color.White) }
    }
}
