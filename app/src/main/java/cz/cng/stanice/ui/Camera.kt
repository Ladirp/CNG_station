package cz.cng.stanice.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A taken photo: the whole picture for the archive and the part inside the frame for reading digits. */
class Shot(val full: Bitmap, val digits: Bitmap)

private const val FRAME_W = 0.84f
private const val FRAME_H = 0.16f
private const val FRAME_Y = 0.36f

private fun ImageProxy.toShot(): Shot {
    val crop = cropRect
    val m = Matrix().apply { postRotate(imageInfo.rotationDegrees.toFloat()) }
    // cropRect matches exactly what the preview showed, so frame fractions stay valid.
    val view = Bitmap.createBitmap(toBitmap(), crop.left, crop.top, crop.width(), crop.height(), m, true)
    val digits = Bitmap.createBitmap(
        view,
        (view.width * (1 - FRAME_W) / 2).toInt(), (view.height * FRAME_Y).toInt(),
        (view.width * FRAME_W).toInt(), (view.height * FRAME_H).toInt(),
    )
    return Shot(view.limit(1600), digits.limit(1400))
}

fun Bitmap.limit(max: Int): Bitmap {
    val k = max.toFloat() / maxOf(width, height)
    return if (k >= 1) this else Bitmap.createScaledBitmap(this, (width * k).toInt(), (height * k).toInt(), true)
}

private fun load(context: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 2000).coerceAtLeast(1))
    }

fun savePhoto(dir: File, name: String, image: Bitmap) {
    File(dir, name).outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 80, it) }
}

@Composable
fun CameraScreen(title: String, onShot: (Shot) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var busy by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val image = withContext(Dispatchers.IO) { load(context, uri) }
                    onShot(Shot(image.limit(1600), image))
                } catch (e: Exception) {
                    error = "Fotku se nepodařilo otevřít"
                    busy = false
                }
            }
        }
    }
    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        }
    }
    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    DisposableEffect(granted) {
        if (granted) controller.bindToLifecycle(owner)
        onDispose { controller.unbind() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            AndroidView(
                factory = {
                    PreviewView(it).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        this.controller = controller
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                val pos = Offset(size.width * (1 - FRAME_W) / 2, size.height * FRAME_Y)
                val frame = Size(size.width * FRAME_W, size.height * FRAME_H)
                val r = CornerRadius(16.dp.toPx())
                drawRect(Color.Black.copy(alpha = 0.55f))
                drawRoundRect(Color.Black, pos, frame, r, blendMode = BlendMode.Clear)
                drawRoundRect(Color.White, pos, frame, r, style = Stroke(3.dp.toPx()))
            }
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Pro vyfocení měřiče povolte aplikaci fotoaparát.", color = Color.White, textAlign = TextAlign.Center)
                Button({ ask.launch(Manifest.permission.CAMERA) }) { Text("Povolit fotoaparát") }
            }
        }
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(Icons.Filled.Close, "Zavřít", tint = Color.White) }
                Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge)
            }
            Text(
                error ?: "Zarovnejte číslice do rámečku, ať ho vyplní na šířku.",
                Modifier.padding(horizontal = 16.dp), color = Color.White, style = MaterialTheme.typography.bodyMedium,
            )
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(24.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.size(56.dp), enabled = !busy) {
                Icon(Icons.Filled.PhotoLibrary, "Vybrat z galerie", tint = Color.White)
            }
            FilledIconButton(
                onClick = {
                    busy = true
                    error = null
                    controller.takePicture(
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                scope.launch {
                                    try {
                                        onShot(withContext(Dispatchers.Default) { image.use { it.toShot() } })
                                    } catch (e: Exception) {
                                        error = "Fotku se nepodařilo zpracovat"
                                        busy = false
                                    }
                                }
                            }

                            override fun onError(e: ImageCaptureException) {
                                error = "Vyfocení se nepovedlo, zkuste to znovu"
                                busy = false
                            }
                        },
                    )
                },
                modifier = Modifier.size(80.dp),
                enabled = granted && !busy,
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(32.dp)) else Icon(Icons.Filled.PhotoCamera, "Vyfotit", Modifier.size(36.dp))
            }
            IconButton({ torch = !torch; controller.enableTorch(torch) }, Modifier.size(56.dp), enabled = granted) {
                Icon(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, if (torch) "Zhasnout světlo" else "Rozsvítit světlo", tint = Color.White)
            }
        }
    }
}
