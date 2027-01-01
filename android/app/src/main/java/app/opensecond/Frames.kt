package app.opensecond

import android.graphics.Bitmap
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Cadre au format du film : reproduit le montage (zoom, bandes, cadrage à la main, rotation).
 * Si onCrop est fourni, on peut glisser et pincer pour cadrer.
 */
@Composable
private fun Framed(
    contentW: Int, contentH: Int, fit: String, crop: Crop?, rotation: Int, modifier: Modifier,
    onCrop: ((Crop) -> Unit)?, backdrop: Bitmap? = null, content: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier.background(Color.Black).clip(RoundedCornerShape(0.dp)), contentAlignment = Alignment.Center) {
        // fond flouté : la même image, agrandie et floutée, derrière la vidéo entière
        if (fit == "flou" && crop == null && backdrop != null) {
            Image(backdrop.asImageBitmap(), null, Modifier.fillMaxWidth().fillMaxHeight().blur(28.dp).graphicsLayer { rotationZ = rotation.toFloat() },
                contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxWidth().fillMaxHeight().background(Color(0x33000000)))
        }
        val density = LocalDensity.current
        val fw = constraints.maxWidth.toFloat(); val fh = constraints.maxHeight.toFloat()
        if (contentW <= 0 || contentH <= 0 || fw <= 0f || fh <= 0f) { content(Modifier); return@BoxWithConstraints }
        val rw = if (rotation % 180 != 0) contentH.toFloat() else contentW.toFloat()
        val rh = if (rotation % 180 != 0) contentW.toFloat() else contentH.toFloat()
        val cover = max(fw / rw, fh / rh)
        val contain = min(fw / rw, fh / rh)
        val s = if (crop != null) cover * crop.zoom else if (fit == "bandes" || fit == "flou") contain else cover
        val ox = max(0f, rw * s - fw); val oy = max(0f, rh * s - fh)
        val cx = crop?.x ?: 0.5f; val cy = crop?.y ?: 0.5f
        val current by rememberUpdatedState(crop)
        val gestures = if (onCrop == null) Modifier else Modifier.pointerInput(rw, rh, fw, fh) {
            detectTransformGestures { _, pan, zoom, _ ->
                val c = current ?: Crop()
                val nz = (c.zoom * zoom).coerceIn(1f, 4f)
                val ns = cover * nz
                val nox = max(1f, rw * ns - fw); val noy = max(1f, rh * ns - fh)
                onCrop(Crop((c.x - pan.x / nox).coerceIn(0f, 1f), (c.y - pan.y / noy).coerceIn(0f, 1f), nz))
            }
        }
        Box(Modifier.fillMaxWidth().fillMaxHeight().then(gestures), contentAlignment = Alignment.Center) {
            with(density) {
                content(
                    Modifier
                        .requiredSize((contentW * s).toDp(), (contentH * s).toDp())
                        .offset { IntOffset((-ox * (cx - 0.5f)).roundToInt(), (-oy * (cy - 0.5f)).roundToInt()) }
                        .graphicsLayer { rotationZ = rotation.toFloat() }
                )
            }
        }
    }
}

/** Vidéo qui boucle sur un passage, cadrée comme dans le film. */
@Composable
fun VideoFrame(
    uri: Uri, startMs: Long, lengthMs: Long, fit: String, crop: Crop?, rotation: Int, modifier: Modifier,
    autoplay: Boolean = true, muted: Boolean = false, onCrop: ((Crop) -> Unit)? = null,
) {
    val context = LocalContext.current
    var vw by remember { mutableIntStateOf(0) }
    var vh by remember { mutableIntStateOf(0) }
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri)); playWhenReady = autoplay; prepare()
            addListener(object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0) {
                        val turned = videoSize.unappliedRotationDegrees % 180 != 0
                        vw = if (turned) videoSize.height else videoSize.width
                        vh = if (turned) videoSize.width else videoSize.height
                    }
                }
            })
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(muted) { player.volume = if (muted) 0f else 1f }
    LaunchedEffect(player, startMs, lengthMs) {
        player.seekTo(startMs)
        if (autoplay) player.play()
        while (true) {
            delay(50)
            if (player.currentPosition >= startMs + lengthMs || player.playbackState == Player.STATE_ENDED) {
                player.seekTo(startMs); if (autoplay) player.play()
            }
        }
    }
    val backdrop by produceState<Bitmap?>(null, uri, startMs, fit) { if (fit == "flou") value = Media.frameAt(context, uri, startMs) }
    Framed(vw, vh, fit, crop, rotation, modifier, onCrop, backdrop) { m ->
        AndroidView(factory = { TextureView(it).also { tv -> player.setVideoTextureView(tv) } }, modifier = m)
    }
}

/** Photo cadrée comme dans le film. */
@Composable
fun PhotoFrame(uri: Uri, fit: String, crop: Crop?, rotation: Int, modifier: Modifier, onCrop: ((Crop) -> Unit)? = null) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(null, uri) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.use {
                    android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 })
                }
                val exif = context.contentResolver.openInputStream(uri)?.use { androidx.exifinterface.media.ExifInterface(it).rotationDegrees } ?: 0
                if (raw != null && exif != 0) Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, android.graphics.Matrix().apply { postRotate(exif.toFloat()) }, true) else raw
            }.getOrNull()
        }
    }
    val b = bmp
    Framed(b?.width ?: 0, b?.height ?: 0, fit, crop, rotation, modifier, onCrop, b) { m ->
        if (b != null) Image(b.asImageBitmap(), null, m, contentScale = ContentScale.FillBounds)
    }
}

/** Bande d'images façon logiciel de montage : on fait glisser la fenêtre sur le passage à garder. */
@Composable
fun FilmStrip(uri: Uri, totalMs: Long, windowMs: Long, startMs: Long, onStart: (Long) -> Unit) {
    val context = LocalContext.current
    val frames = remember(uri) { mutableStateListOf<Bitmap?>().apply { repeat(10) { add(null) } } }
    LaunchedEffect(uri) { Media.strip(context, uri, 10) { i, b -> frames[i] = b } }
    val current by rememberUpdatedState(startMs)
    BoxWithConstraints(Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF222222))) {
        val w = constraints.maxWidth.toFloat()
        val win = if (totalMs > 0) (windowMs.toFloat() / totalMs).coerceIn(0.02f, 1f) else 1f
        fun clamp(ms: Long) = ms.coerceIn(0L, max(0L, totalMs - windowMs))
        Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
            val tile = size.width / frames.size
            frames.forEachIndexed { i, f ->
                if (f == null) {
                    drawRect(Color(0xFF3A3A3A), topLeft = Offset(i * tile + 1f, 0f), size = androidx.compose.ui.geometry.Size(tile - 2f, size.height))
                } else {
                    val img = f.asImageBitmap()
                    drawImage(img, srcOffset = androidx.compose.ui.unit.IntOffset.Zero,
                        srcSize = androidx.compose.ui.unit.IntSize(f.width, f.height),
                        dstOffset = androidx.compose.ui.unit.IntOffset((i * tile).roundToInt(), 0),
                        dstSize = androidx.compose.ui.unit.IntSize(tile.roundToInt() + 1, size.height.roundToInt()))
                }
            }
            drawRect(Color(0x99000000), size = size)
        }
        if (frames.all { it == null }) Text(tr("Chargement des images…"), Modifier.align(Alignment.Center), color = Color.White,
            style = MaterialTheme.typography.bodySmall)
        val left = if (totalMs > 0) current.toFloat() / totalMs * w else 0f
        with(LocalDensity.current) {
            Box(
                Modifier.offset { IntOffset(left.roundToInt(), 0) }.width((w * win).toDp()).fillMaxHeight()
                    .border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                    .background(Color(0x22FFFFFF), RoundedCornerShape(8.dp))
            )
        }
        Box(
            Modifier.fillMaxWidth().fillMaxHeight()
                .pointerInput(totalMs, windowMs, w) {
                    detectTapGestures { p -> onStart(clamp(((p.x / w - win / 2) * totalMs).toLong())) }
                }
                .pointerInput(totalMs, windowMs, w) {
                    detectDragGestures { change, drag: Offset ->
                        change.consume()
                        onStart(clamp(current + (drag.x / w * totalMs).toLong()))
                    }
                }
        )
    }
}
