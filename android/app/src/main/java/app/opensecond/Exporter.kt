package app.opensecond

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Crop
import androidx.media3.effect.GaussianBlurWithFrameOverlaid
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.time.format.DateTimeFormatter
import kotlin.coroutines.resume
import kotlin.math.min
import kotlin.coroutines.resumeWithException

/** Monte les secondes d'une période en un film MP4, rangé dans Films/OpenSecond. */
@UnstableApi
object Exporter {

    fun size(aspect: String, shortSide: Int = 1080): Pair<Int, Int> = when (aspect) {
        "9:16" -> shortSide to shortSide * 16 / 9
        "1:1" -> shortSide to shortSide
        "4:5" -> shortSide to shortSide * 5 / 4
        else -> shortSide * 16 / 9 to shortSide
    }

    /** Vrai si l'encodeur H.264 du téléphone sait produire ce format en 4K. */
    fun supports4k(aspect: String): Boolean = runCatching {
        val (w, h) = size(aspect, 2160)
        android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MimeTypes.VIDEO_H264, true) } &&
                info.getCapabilitiesForType(MimeTypes.VIDEO_H264).videoCapabilities.let { it.isSizeSupported(w, h) || it.isSizeSupported(h, w) }
        }
    }.getOrDefault(false)

    private fun volume(v: Float): AudioProcessor = ChannelMixingAudioProcessor().apply {
        putChannelMixingMatrix(ChannelMixingMatrix.create(1, 1).scaleBy(v))
        putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2).scaleBy(v))
    }

    /** Recadrage (en coordonnées -1…1) qui garde la partie choisie à la main. */
    private fun cropFor(src: Pair<Int, Int>, outAspect: Float, c: app.opensecond.Crop): Crop? {
        val (sw, sh) = src
        if (sw <= 0 || sh <= 0) return null
        val srcAspect = sw.toFloat() / sh
        var fw = 1f; var fh = 1f
        if (srcAspect > outAspect) fw = outAspect / srcAspect else fh = srcAspect / outAspect
        fw /= c.zoom; fh /= c.zoom
        val left = -1f + 2f * (1f - fw) * c.x
        val top = 1f - 2f * (1f - fh) * c.y
        return Crop(left, left + 2f * fw, top - 2f * fh, top)
    }

    private fun textBitmap(text: String, outH: Int, typeface: Typeface): Bitmap {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE; textSize = outH * 0.045f; this.typeface = typeface
            setShadowLayer(textSize * 0.18f, 0f, textSize * 0.06f, 0xB4000000.toInt())
        }
        val lines = text.split("\n")
        val lh = p.fontSpacing
        val w = (lines.maxOf { p.measureText(it) } + lh).toInt().coerceAtLeast(2)
        val h = (lh * lines.size + lh * 0.6f).toInt().coerceAtLeast(2)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        lines.forEachIndexed { i, l -> cv.drawText(l, lh * 0.5f, lh * (i + 1), p) }
        return bmp
    }

    suspend fun export(
        context: Context, journal: Journal, entries: List<DayEntry>, aspect: String, prefs: Prefs, fileName: String,
        uhd: Boolean = false,
        onProgress: (Int) -> Unit,
    ): Uri {
        require(entries.isNotEmpty()) { tr("Aucune seconde sur cette période") }
        val shortSide = if (uhd) 2160 else 1080
        val (w, h) = size(aspect, shortSide)
        val outAspect = w.toFloat() / h
        val typeface = prefs.fontFile.takeIf { it.isNotEmpty() }?.let { runCatching { Typeface.createFromFile(File(journal.root, it)) }.getOrNull() }
            ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val dateFmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy", FR)
        val (ax, ay) = when (prefs.textPosition) {
            "bas-droite" -> 1f to -1f; "haut-gauche" -> -1f to 1f; "haut-droite" -> 1f to 1f; "bas-centre" -> 0f to -1f
            else -> -1f to -1f
        }
        val music = prefs.musicFile.takeIf { it.isNotEmpty() }?.let { File(journal.root, it) }?.takeIf { it.exists() }

        val items = withContext(Dispatchers.IO) {
            entries.map { e ->
                val isPhoto = e.type == "photo"
                val fit = if (e.crop != null) "recadrer" else (e.fit ?: prefs.fit)
                val video = mutableListOf<Effect>()
                val dims = Media.dimensions(e.file, isPhoto)
                e.crop?.let { c -> cropFor(dims, outAspect, c)?.let { video += it } }
                if (fit == "flou" && dims.first > 0 && dims.second > 0) {
                    // fond flouté : l'image étirée et floutée remplit le cadre, l'image entière est posée par-dessus
                    val srcAspect = dims.first.toFloat() / dims.second
                    video += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT)
                    video += GaussianBlurWithFrameOverlaid(24f * shortSide / 1080, min(1f, srcAspect / outAspect), min(1f, outAspect / srcAspect))
                } else {
                    video += Presentation.createForWidthAndHeight(w, h,
                        if (fit == "bandes" || fit == "flou") Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
                }
                if (isPhoto && e.motion != "aucune") video += PhotoMotion(e.motion, (e.duration * 1_000_000).toLong())
                val date = e.date.format(dateFmt)
                val text = when (prefs.textMode) {
                    "date" -> date
                    "legende" -> e.caption
                    "les-deux" -> if (e.caption.isNotBlank()) "${e.caption}\n$date" else date
                    else -> ""
                }.trim()
                if (text.isNotEmpty()) {
                    val settings = OverlaySettings.Builder()
                        .setOverlayFrameAnchor(ax, ay)
                        .setBackgroundFrameAnchor(ax * 0.9f, ay * 0.88f)
                        .build()
                    val overlay: TextureOverlay = BitmapOverlay.createStaticBitmapOverlay(textBitmap(text, h, typeface), settings)
                    video += OverlayEffect(ImmutableList.of(overlay))
                }
                val clipVol = when {
                    isPhoto -> 0f
                    music != null && prefs.musicOnly && !e.forward -> 0f
                    else -> prefs.clipVolume / 100f
                }
                val b = if (isPhoto) {
                    EditedMediaItem.Builder(
                        MediaItem.Builder().setUri(Uri.fromFile(e.file)).setImageDurationMs((e.duration * 1000).toLong()).build()
                    ).setFrameRate(30)
                } else EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(e.file)))
                b.setEffects(Effects(listOf(volume(clipVol)), video)).build()
            }
        }
        val sequences = mutableListOf(EditedMediaItemSequence(items))
        if (music != null) {
            // Place de chaque seconde dans le film, pour les fondus et la baisse de la musique
            val duck = mutableListOf<LongRange>()
            var t = 0L
            entries.forEach { e ->
                val d = (e.duration * 1_000_000).toLong()
                if (e.forward && e.type == "video") duck += t until t + d
                t += d
            }
            val totalUs = t
            val musicUs = withContext(Dispatchers.IO) { Media.durationMs(context, Uri.fromFile(music)) } * 1000
            val loops = if (musicUs > 0) ((totalUs + musicUs - 1) / musicUs).toInt().coerceIn(1, 200) else 1
            val parts = (0 until loops).map { i ->
                EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(music)))
                    .setEffects(Effects(listOf(MusicEnvelope(i * musicUs, totalUs, prefs.musicVolume / 100f,
                        (prefs.fadeIn * 1_000_000).toLong(), (prefs.fadeOut * 1_000_000).toLong(), duck, prefs.duckLevel / 100f)), listOf()))
                    .build()
            }
            sequences += EditedMediaItemSequence(parts, /* isLooping= */ true)
        }
        val composition = Composition.Builder(sequences).experimentalSetForceAudioTrack(true).build()
        val tmp = File(context.cacheDir, "film-${System.currentTimeMillis()}.mp4")

        suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            lateinit var transformer: Transformer
            val holder = ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                    if (cont.isActive) handler.postDelayed(this, 300)
                }
            }
            transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        handler.removeCallbacks(poll); if (cont.isActive) cont.resume(Unit)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        handler.removeCallbacks(poll); if (cont.isActive) cont.resumeWithException(exportException)
                    }
                })
                .build()
            transformer.start(composition, tmp.absolutePath)
            handler.post(poll)
            cont.invokeOnCancellation { handler.removeCallbacks(poll); transformer.cancel() }
        }

        return withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "$fileName.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/OpenSecond")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error(tr("Impossible d'enregistrer le film"))
            resolver.openOutputStream(uri)?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            tmp.delete()
            uri
        }
    }
}
