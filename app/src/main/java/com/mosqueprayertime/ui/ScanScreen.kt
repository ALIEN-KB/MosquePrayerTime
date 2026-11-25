package com.mosqueprayertime.ui

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.mosqueprayertime.scan.ClockAnalyzer
import com.mosqueprayertime.scan.LiveScanState
import com.mosqueprayertime.scanner.FrameVoter
import com.mosqueprayertime.scanner.Prayer
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * Live scanner. Exposure is pushed down (≈ -1.5 EV by default) so LED segments stay crisp
 * instead of blooming into blobs; frames are voted on until every prayer reading is stable.
 */
@Composable
fun ScanScreen(
    onScanned: (FrameVoter.Consensus) -> Unit,
    onPickPhoto: () -> Unit,
    onManual: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasPermission = it }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            CameraScanner(onScanned)
        } else {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Camera access is needed to read the mosque clock.", color = Color.White)
                Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC000000)).padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            OutlinedButton(onClick = onPickPhoto) { Text("From photo") }
            OutlinedButton(onClick = onManual) { Text("Enter manually") }
        }
    }
}

@Composable
private fun CameraScanner(onScanned: (FrameVoter.Consensus) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var state by remember { mutableStateOf(LiveScanState()) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var exposure by remember { mutableFloatStateOf(0f) }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }

    DisposableEffect(lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val analyzer = ClockAnalyzer(
            onState = { s -> mainExecutor.execute { state = s } },
            onConsensus = { c -> mainExecutor.execute { onScanned(c) } },
        )
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                        ).build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
                .also { it.setAnalyzer(analysisExecutor, analyzer) }
            provider.unbindAll()
            val cam = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            camera = cam
            // Start darker than auto-exposure: LEDs are light sources and over-expose easily.
            val es = cam.cameraInfo.exposureState
            if (es.isExposureCompensationSupported) {
                val step = es.exposureCompensationStep.toFloat()
                val idx = (-1.5f / step).roundToInt().coerceIn(es.exposureCompensationRange.lower, es.exposureCompensationRange.upper)
                cam.cameraControl.setExposureCompensationIndex(idx)
                exposure = idx.toFloat()
            }
        }, mainExecutor)
        onDispose {
            runCatching { providerFuture.get().unbindAll() }
            analysisExecutor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        // Guide frame matching the area the analyzer reads (see guideArea()).
        Canvas(Modifier.fillMaxSize()) {
            val l = size.width * 0.08f; val t = size.height * 0.10f
            drawRoundRect(
                color = if (state.rowsSeen >= 6) Color(0xFF66BB6A) else Color.White,
                topLeft = Offset(l, t), size = GSize(size.width * 0.84f, size.height * 0.80f),
                cornerRadius = CornerRadius(24f), style = Stroke(width = 4f),
            )
        }
        Column(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color(0xAA000000)).padding(12.dp),
        ) {
            Text(
                when {
                    state.framesAnalysed == 0 -> "Point the camera at the clock"
                    state.rowsSeen < 6 -> "Fit the whole clock inside the frame (${state.rowsSeen}/6 rows)"
                    else -> "Hold steady…"
                },
                color = Color.White, fontSize = 16.sp,
            )
            LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
            state.guess?.let { g ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Prayer.entries.forEachIndexed { i, p ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(p.english, color = Color.LightGray, fontSize = 11.sp)
                            Text(
                                g.times[i].toString(),
                                color = if (g.agreement[i] >= 0.6) Color(0xFF9CCC65) else Color(0xFFFFB74D),
                                fontSize = 15.sp,
                            )
                        }
                    }
                }
            }
            camera?.cameraInfo?.exposureState?.takeIf { it.isExposureCompensationSupported }?.let { es ->
                Text("Brightness (lower it if digits look blurry)", color = Color.LightGray, fontSize = 12.sp)
                Slider(
                    value = exposure,
                    onValueChange = {
                        exposure = it
                        camera?.cameraControl?.setExposureCompensationIndex(it.roundToInt())
                    },
                    valueRange = es.exposureCompensationRange.lower.toFloat()..es.exposureCompensationRange.upper.toFloat(),
                )
            }
        }
    }
}
