package app.opensecond

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Monte les secondes d'une période en un film MP4, rangé dans Films/OpenSecond. */
object Exporter {

    fun size(aspect: String, shortSide: Int = 1080): Pair<Int, Int> = when (aspect) {
        "9:16" -> shortSide to shortSide * 16 / 9
        "1:1" -> shortSide to shortSide
        "4:5" -> shortSide to shortSide * 5 / 4
        else -> shortSide * 16 / 9 to shortSide
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun export(
        context: Context, entries: List<DayEntry>, aspect: String, fit: String, fileName: String,
        onProgress: (Int) -> Unit,
    ): Uri {
        require(entries.isNotEmpty()) { "Aucune seconde sur cette période" }
        val (w, h) = size(aspect)
        val layout = if (fit == "bandes") Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        val effects = Effects(listOf(), listOf(Presentation.createForWidthAndHeight(w, h, layout)))
        val items = entries.map { e ->
            val b = if (e.type == "photo") {
                EditedMediaItem.Builder(
                    MediaItem.Builder().setUri(Uri.fromFile(e.file)).setImageDurationMs((e.duration * 1000).toLong()).build()
                ).setFrameRate(30)
            } else {
                EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(e.file)))
            }
            b.setEffects(effects).build()
        }
        val composition = Composition.Builder(EditedMediaItemSequence(items))
            .experimentalSetForceAudioTrack(true)
            .build()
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

        // Rangé dans la galerie : Films/OpenSecond
        return withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "$fileName.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/OpenSecond")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("Impossible d'enregistrer le film")
            resolver.openOutputStream(uri)?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            tmp.delete()
            uri
        }
    }
}
