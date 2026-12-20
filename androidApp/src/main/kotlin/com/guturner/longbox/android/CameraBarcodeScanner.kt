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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import com.guturner.longbox.domain.scanning.constants.ComicBookBarcodeFormat
import com.guturner.longbox.ui.ScannerContent
import java.util.concurrent.Executors

/**
 * CameraX preview + ZXing. ZXing is used instead of ML Kit because comic barcodes carry the issue,
 * cover and printing in the EAN-5 add-on (or, on 1970s-80s newsstand books, the month in an EAN-2), which
 * ZXing returns as UPC_EAN_EXTENSION metadata and ML Kit's supported-format list does not include.
 */
object CameraBarcodeScanner : ScannerContent {

    @Composable
    override fun Content(
        format: ComicBookBarcodeFormat,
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
        // Keeps the screen awake only while the camera is showing (FIX-88): Android lets the screen sleep again as
        // soon as this view leaves, so every other screen keeps the phone's normal timeout.
        val previewView = remember { PreviewView(context).apply { keepScreenOn = true } }
        var progress by remember { mutableStateOf(ScanProgress()) }
        val analyzer = remember {
            ComicBarcodeAnalyzer(format) { next ->
                // Analyzer runs on a background executor; hop to main for UI callbacks.
                ContextCompat.getMainExecutor(context).execute {
                    val previous = progress
                    progress = next
                    // One buzz as each half turns green, the last one only if the scan screen took the comic,
                    // so every comic ends on a buzz that means "added". A book without an add-on gets its
                    // second buzz when the add-on hint goes away.
                    val buzz = next.completed?.let { latestOnDetected(it.mainCode, it.addOn) } ?: next.changedSince(previous)
                    if (buzz) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }
        }

        // A new format starts the scan in progress over, waiting for the other add-on (FIX-101).
        SideEffect { analyzer.format = format }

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
            BarcodeGuideOverlay(progress, addOnLength = format.addOnLength)
        }
    }
}

/**
 * Dims all but the scan window, and frames it with a hint for each half of a comic barcode (#92): the main
 * code's bottom, left-aligned under the window, the add-on's top, right-aligned over it, each turning from red to
 * green as it's confirmed. The add-on hint goes away for a book printed without one, and shows two digits when the
 * scanner waits for a 12 + 2 barcode (FIX-101).
 */
@Composable
private fun BarcodeGuideOverlay(
    progress: ScanProgress,
    addOnLength: Int,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val guideW = maxWidth * 0.80f
        val guideH = guideW * 0.26f
        val guideLeft = (maxWidth - guideW) / 2
        val guideTop = (maxHeight - guideH) / 2
        val mainHintW = guideW * MAIN_CODE_HINT_SHARE
        val addOnHintW = guideW * addOnHintShare(addOnLength)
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
        AnimatedVisibility(
            visible = progress.addOn != AddOnStatus.ABSENT,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.offset(x = guideLeft + guideW - addOnHintW, y = guideTop - HintGap - addOnHintHeight(addOnHintW, addOnLength)),
        ) {
            AddOnHint(found = progress.addOn == AddOnStatus.FOUND, width = addOnHintW, addOnLength = addOnLength)
        }
        MainCodeHint(
            found = progress.mainFound,
            width = mainHintW,
            modifier = Modifier.offset(x = guideLeft, y = guideTop + guideH + HintGap),
        )
        Text(
            when {
                progress.mainFound && progress.addOn == AddOnStatus.SEEKING -> "Now the small code at the top right"
                else -> "Keep the full barcode in frame"
            },
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .offset(y = guideTop + guideH + HintGap + mainCodeHintHeight(mainHintW) + 12.dp),
        )
    }
}

private val HintGap = 8.dp

/**
 * CameraX glue: pulls the Y plane out of each frame, turns it upright, and hands it to
 * [ComicBarcodeDecoder] and [ComicBarcodeConfirmer], which hold the actual logic. Reports each change in
 * [ScanProgress], including the frame where a scan completes.
 */
private class ComicBarcodeAnalyzer(
    format: ComicBookBarcodeFormat,
    private val onProgress: (ScanProgress) -> Unit,
) : ImageAnalysis.Analyzer {

    /** Set from the main thread when the user picks another format; read on the analysis thread. */
    @Volatile
    var format: ComicBookBarcodeFormat = format

    private val decoder = ComicBarcodeDecoder()
    private var confirmer = ComicBarcodeConfirmer(addOnLength = format.addOnLength)
    private var lastSent: ScanProgress? = null

    override fun analyze(image: ImageProxy) {
        image.use {
            val addOnLength = format.addOnLength
            if (confirmer.addOnLength != addOnLength) confirmer = ComicBarcodeConfirmer(addOnLength = addOnLength)
            val (bytes, width, height) = lumaUpright(image)
            // Frames with no barcode count too: they're how the confirmer notices the comic has left view.
            val progress = confirmer.onFrame(decoder.decode(bytes, width, height), System.currentTimeMillis())
            progress.completed?.let { read ->
                val length = read.addOn?.let { "${read.mainCode.length + it.length}-digit" } ?: "12-digit only, no add-on seen"
                Log.d("LONGBOX-SCAN", "emit: code=${read.mainCode} addOn=${read.addOn} ($length)")
            }
            // Only changes go to the UI thread, not every frame.
            if (progress != lastSent) {
                lastSent = progress
                onProgress(progress)
            }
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
