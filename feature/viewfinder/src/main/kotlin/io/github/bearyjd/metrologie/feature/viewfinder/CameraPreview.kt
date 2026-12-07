package io.github.bearyjd.metrologie.feature.viewfinder

import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Live CameraX preview bound to the current lifecycle. Preview use case only: no analysis, no capture, no recording
 * (frame analysis arrives with the marker detector, BACKLOG E8-2/E8-4). [onError] is called on the main thread if
 * the camera cannot be opened; the caller shows a message and the rest of the app is unaffected.
 * UNVERIFIED on device: nothing here has run on a phone yet.
 */
@Composable
fun CameraPreview(onError: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER // whole field of view, no silent cropping
        }
    }
    val currentOnError by rememberUpdatedState(onError)
    DisposableEffect(owner, view) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var disposed = false
        var stateLive: LiveData<CameraState>? = null
        var stateObserver: Observer<CameraState>? = null
        future.addListener({
            if (disposed) return@addListener
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                p.unbindAll()
                val camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview)
                // Asynchronous failures (camera in use by another app, disconnected, disabled) never throw from bind: they
                // arrive here. CameraX retries recoverable errors (in use, do-not-disturb) itself while OPENING/PENDING_OPEN, so only
                // a CLOSED state that carries an error is reported; the caller then shows the camera-error card.
                val obs = Observer<CameraState> { st -> if (st.type == CameraState.Type.CLOSED && st.error != null) currentOnError() }
                camera.cameraInfo.cameraState.observe(owner, obs)
                stateObserver = obs
                stateLive = camera.cameraInfo.cameraState
            } catch (e: Exception) {
                currentOnError()
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            stateObserver?.let { stateLive?.removeObserver(it) }
            provider?.unbindAll()
        }
    }
    AndroidView({ view }, modifier)
}
