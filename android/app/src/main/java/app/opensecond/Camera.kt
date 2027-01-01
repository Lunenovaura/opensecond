package app.opensecond

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.min

/**
 * Caméra intégrée : l'aperçu montre, en clair, la partie qui sera gardée dans le film
 * (au format choisi). La vidéo ou la photo est rangée dans la galerie (DCIM/OpenSecond).
 */
@Composable
fun CameraScreen(prefs: Prefs, onClose: () -> Unit, onCaptured: (Uri, Boolean) -> Unit) {
    val context = LocalContext.current
    StatusBarIcons(light = true)
    val lifecycleOwner = LocalLifecycleOwner.current
    val portrait = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    var camOk by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    var micOk by remember { mutableStateOf(granted(Manifest.permission.RECORD_AUDIO)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        camOk = granted(Manifest.permission.CAMERA); micOk = granted(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(Unit) { if (!camOk || !micOk) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }

    var photoMode by remember { mutableStateOf(false) }
    var back by remember { mutableStateOf(true) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val selector = remember { ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY).build() }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val preview = remember { Preview.Builder().setResolutionSelector(selector).build() }
    val recorder = remember {
        Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)))
            .setAspectRatio(AspectRatio.RATIO_16_9)
            .build()
    }
    val videoCapture = remember { VideoCapture.withOutput(recorder) }
    val imageCapture = remember { ImageCapture.Builder().setResolutionSelector(selector).build() }

    LaunchedEffect(camOk, back, photoMode) {
        if (!camOk) return@LaunchedEffect
        val future = ProcessCameraProvider.getInstance(context)
        val provider = suspendCancellableCoroutine { c -> future.addListener({ c.resume(future.get()) }, ContextCompat.getMainExecutor(context)) }
        runCatching {
            provider.unbindAll()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            val cam = if (back) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            if (photoMode) provider.bindToLifecycle(lifecycleOwner, cam, preview, imageCapture)
            else provider.bindToLifecycle(lifecycleOwner, cam, preview, videoCapture)
        }.onFailure { error = tr("Caméra indisponible : {1}", it.message) }
    }
    LaunchedEffect(portrait) {
        val rot = previewView.display?.rotation ?: return@LaunchedEffect
        if (recording == null) { videoCapture.targetRotation = rot; imageCapture.targetRotation = rot }
    }
    DisposableEffect(Unit) {
        onDispose {
            recording?.stop()
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
        }
    }
    LaunchedEffect(recording) {
        val start = System.currentTimeMillis()
        while (recording != null) { elapsedMs = System.currentTimeMillis() - start; delay(100) }
    }

    fun values(mime: String, ext: String, dir: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "OpenSecond_${System.currentTimeMillis()}.$ext")
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/OpenSecond")
    }

    fun shoot() {
        error = null
        if (photoMode) {
            busy = true
            val opts = ImageCapture.OutputFileOptions.Builder(context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values("image/jpeg", "jpg", Environment.DIRECTORY_DCIM)).build()
            imageCapture.takePicture(opts, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(r: ImageCapture.OutputFileResults) { busy = false; r.savedUri?.let { onCaptured(it, true) } ?: run { error = tr("Photo introuvable") } }
                override fun onError(e: ImageCaptureException) { busy = false; error = tr("La photo a échoué : {1}", e.message) }
            })
            return
        }
        val current = recording
        if (current != null) { current.stop(); recording = null; busy = true; return }
        val opts = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values("video/mp4", "mp4", Environment.DIRECTORY_DCIM))
            .setDurationLimitMillis(60_000)
            .build()
        var pending = recorder.prepareRecording(context, opts)
        if (granted(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(context)) { ev ->
            if (ev is VideoRecordEvent.Finalize) {
                recording = null; busy = false
                val ok = !ev.hasError() || ev.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                if (ok) onCaptured(ev.outputResults.outputUri, false) else error = tr("La vidéo a échoué (code {1})", ev.error)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (camOk) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
            // cadre du film : ce qui est hors du cadre sera coupé au montage
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
                val camAspect = if (portrait) 9f / 16f else 16f / 9f
                val pw = min(w, h * camAspect); val ph = pw / camAspect
                val px = (w - pw) / 2; val py = (h - ph) / 2
                val film = prefs.aspectRatio
                val fw = min(pw, ph * film); val fh = fw / film
                val fx = px + (pw - fw) / 2; val fy = py + (ph - fh) / 2
                Canvas(Modifier.fillMaxSize()) {
                    val dim = Color(0x99000000)
                    drawRect(dim, Offset(px, py), Size(pw, fy - py))
                    drawRect(dim, Offset(px, fy + fh), Size(pw, py + ph - fy - fh))
                    drawRect(dim, Offset(px, fy), Size(fx - px, fh))
                    drawRect(dim, Offset(fx + fw, fy), Size(px + pw - fx - fw, fh))
                    drawRect(Orange, Offset(fx, fy), Size(fw, fh), style = Stroke(3.dp.toPx()))
                }
            }
        } else {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("OpenSecond a besoin de la caméra pour filmer ta seconde."), color = Color.White)
                TextButton(onClick = { ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }) { Text(tr("Autoriser")) }
            }
        }

        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("Fermer"), tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text(tr("Cadre du film {1}", prefs.aspect), color = Color.White, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x66000000)).padding(horizontal = 8.dp, vertical = 3.dp))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { if (recording == null) back = !back }) { Icon(Icons.Filled.Cameraswitch, tr("Changer de caméra"), tint = Color.White) }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            error?.let { Text(it, color = Color.White, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCCB00020)).padding(8.dp)); Spacer(Modifier.height(8.dp)) }
            if (recording != null) {
                Text("● %d:%02d".format(elapsedMs / 60000, elapsedMs / 1000 % 60), color = Color.White, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xCCE53935)).padding(horizontal = 10.dp, vertical = 3.dp))
                Spacer(Modifier.height(10.dp))
            } else if (!photoMode && portrait && prefs.aspectRatio > 1f) {
                Text(tr("↻ Tourne le téléphone pour remplir le cadre"), color = Color.White, modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x66000000)).padding(6.dp))
                Spacer(Modifier.height(10.dp))
            }
            Box(Modifier.size(78.dp).border(4.dp, Color.White, CircleShape).padding(7.dp).clip(if (recording != null) RoundedCornerShape(12.dp) else CircleShape)
                .background(if (photoMode) Color.White else Color(0xFFE53935))
                .clickable(enabled = camOk && !busy) { shoot() })
            Spacer(Modifier.height(12.dp))
            if (recording == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to tr("Vidéo"), true to tr("Photo")).forEach { (p, l) ->
                    Text(l, color = if (photoMode == p) Color.Black else Color.White, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (photoMode == p) Sun else Color(0x55000000))
                            .clickable { photoMode = p }.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
            Spacer(Modifier.width(1.dp))
        }
    }
}
