package com.beamprompter.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner

internal fun missingCameraPermissions(context: Context) = buildList {
    add(Manifest.permission.CAMERA)
    add(Manifest.permission.RECORD_AUDIO)
    if (Build.VERSION.SDK_INT <= 28) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
}.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }

/** Use a TextureView so the script, eye-line and controls always composite above the preview. */
@Composable
internal fun SelfieCamera(onReady: (Recorder?) -> Unit, onFailure: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val failed by rememberUpdatedState(onFailure)
    val ready by rememberUpdatedState(onReady)
    val view = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    val capture = remember {
        val quality = QualitySelector.fromOrderedList(
            listOf(Quality.FHD, Quality.HD, Quality.SD), FallbackStrategy.higherQualityOrLowerThan(Quality.SD)
        )
        VideoCapture.withOutput(Recorder.Builder().setQualitySelector(quality).build())
    }
    val orientation = LocalConfiguration.current.orientation
    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize(), update = {
        if (orientation != 0) it.display?.let { display -> capture.targetRotation = display.rotation }
    })
    DisposableEffect(owner, view) {
        val preview = Preview.Builder().build().apply { setSurfaceProvider(view.surfaceProvider) }
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var camera: androidx.camera.core.Camera? = null
        var disposed = false
        val errors = Observer<CameraState> { if (it.error != null) failed() }
        val stream = Observer<PreviewView.StreamState> {
            ready(if (it == PreviewView.StreamState.STREAMING) capture.output else null)
        }
        future.addListener({
            if (!disposed) {
                try {
                    val cameras = future.get()
                    provider = cameras
                    camera = cameras.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, capture)
                    camera?.cameraInfo?.cameraState?.observe(owner, errors)
                    view.previewStreamState.observe(owner, stream)
                } catch (_: Exception) {
                    failed()
                }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            view.previewStreamState.removeObserver(stream)
            camera?.cameraInfo?.cameraState?.removeObserver(errors)
            provider?.unbind(preview, capture)
            ready(null)
        }
    }
}
