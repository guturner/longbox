package com.guturner.longbox.android

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.guturner.longbox.ui.ScannerContent
import java.util.concurrent.Executors

/**
 * CameraX preview + ZXing. ZXing is used instead of ML Kit because comic barcodes carry the issue,
 * cover and printing in the EAN-5 add-on, which ZXing returns as UPC_EAN_EXTENSION metadata and
 * ML Kit's supported-format list does not include.
 */
object CameraBarcodeScanner : ScannerContent {

    @Composable
    override fun Content(
        onDetected: (mainCode: String, addOn: String?) -> Boolean,
        onClose: () -> Unit,
    ) {
        val context = LocalContext.current
        var granted by remember {
            mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
        LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

        if (!granted) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera to scan barcodes") }
            }
            return
        }

        val haptics = LocalHapticFeedback.current
        val latestOnDetected by rememberUpdatedState(onDetected)
        val lifecycleOwner = LocalLifecycleOwner.current
        val previewView = remember { PreviewView(context) }
        val analyzer = remember {
            ComicBarcodeAnalyzer { main, addOn ->
                // Analyzer runs on a background executor; hop to main for UI callbacks.
                ContextCompat.getMainExecutor(context).execute {
                    if (latestOnDetected(main, addOn)) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }
        }

        DisposableEffect(lifecycleOwner) {
            val executor = Executors.newSingleThreadExecutor()
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener(
                {
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { it.setAnalyzer(executor, analyzer) }
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                },
                ContextCompat.getMainExecutor(context),
            )

            onDispose {
                runCatching { providerFuture.get().unbindAll() }
                executor.shutdown()
            }
        }

        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            BarcodeGuideOverlay()
        }
    }
}

@Composable
private fun BarcodeGuideOverlay(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val guideW = maxWidth * 0.80f
        val guideH = guideW * 0.26f
        Canvas(Modifier.fillMaxSize()) {
            val gW = guideW.toPx()
            val gH = guideH.toPx()
            val left = (size.width - gW) / 2f
            val top = (size.height - gH) / 2f
            val right = left + gW
            val bottom = top + gH
            val dim = Color.Black.copy(alpha = 0.55f)
            drawRect(dim, topLeft = Offset.Zero, size = Size(size.width, top))
            drawRect(dim, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
            drawRect(dim, topLeft = Offset(0f, top), size = Size(left, gH))
            drawRect(dim, topLeft = Offset(right, top), size = Size(size.width - right, gH))
            drawRoundRect(
                Color.White.copy(alpha = 0.9f),
                topLeft = Offset(left, top),
                size = Size(gW, gH),
                cornerRadius = CornerRadius(6.dp.toPx()),
                style = Stroke(2.dp.toPx()),
            )
        }
        Text(
            "Keep the full barcode in frame",
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .offset(y = guideH / 2 + 12.dp),
        )
    }
}

/**
 * CameraX glue: pulls the Y plane out of each frame, turns it upright, and hands it to
 * [ComicBarcodeDecoder] and [ComicBarcodeConfirmer], which hold the actual logic.
 */
private class ComicBarcodeAnalyzer(private val onCode: (main: String, addOn: String?) -> Unit) : ImageAnalysis.Analyzer {

    private val decoder = ComicBarcodeDecoder()
    private val confirmer = ComicBarcodeConfirmer()

    override fun analyze(image: ImageProxy) {
        image.use {
            val (bytes, width, height) = lumaUpright(image)
            val decoded = decoder.decode(bytes, width, height) ?: return
            val read = confirmer.onFrame(decoded.mainCode, decoded.addOn, System.currentTimeMillis()) ?: return
            val length = if (read.addOn != null) "17-digit" else "12-digit only — may not resolve in Metron"
            Log.d("LONGBOX-SCAN", "emit: code=${read.mainCode} addOn=${read.addOn} ($length)")
            onCode(read.mainCode, read.addOn)
        }
    }

    /** Y plane, rotated so barcodes held level in portrait are horizontal for the 1D reader. */
    private fun lumaUpright(image: ImageProxy): Triple<ByteArray, Int, Int> {
        val plane = image.planes[0]
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val buffer = plane.buffer.also { it.rewind() }
        val luma = ByteArray(width * height)
        for (row in 0 until height) {
            buffer.position(row * rowStride)
            buffer.get(luma, row * width, width)
        }
        return when (image.imageInfo.rotationDegrees) {
            90, 270 -> ComicBarcodeDecoder.rotate90(luma, width, height)
            else -> Triple(luma, width, height)
        }
    }
}
