package app.opensecond

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object Media {

    /** Durée d'une vidéo en millisecondes (0 si illisible). */
    suspend fun durationMs(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        runCatching {
            MediaMetadataRetriever().use { r ->
                r.setDataSource(context, uri)
                r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            }
        }.getOrDefault(0L)
    }

    /**
     * Coupe la seconde choisie en MP4 H.264 + AAC (piste son silencieuse si la vidéo n'en a pas),
     * orientation appliquée, sans métadonnées GPS. Doit être appelée depuis le fil principal.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun cutVideo(context: Context, uri: Uri, startMs: Long, durationMs: Long, out: File) =
        suspendCancellableCoroutine { cont ->
            val item = MediaItem.Builder()
                .setUri(uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(startMs + durationMs)
                        .build()
                )
                .build()
            val composition = Composition.Builder(EditedMediaItemSequence(EditedMediaItem.Builder(item).build()))
                .experimentalSetForceAudioTrack(true)
                .build()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Unit)
                    }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }
                })
                .build()
            transformer.start(composition, out.absolutePath)
            cont.invokeOnCancellation { transformer.cancel() }
        }

    /** Photo : orientation appliquée, 2560 px maximum, sans aucune métadonnée. */
    suspend fun preparePhoto(context: Context, uri: Uri, out: File) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2560) sample *= 2
        val bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error("Photo illisible")
        val rotation = resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        var result = bmp
        if (rotation != 0) {
            result = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation.toFloat()) }, true)
        }
        val scale = 2560f / maxOf(result.width, result.height)
        if (scale < 1f) {
            result = Bitmap.createScaledBitmap(result, (result.width * scale).toInt(), (result.height * scale).toInt(), true)
        }
        out.outputStream().use { result.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    /** Miniature d'un jour pour l'agenda (mise en cache). */
    suspend fun thumbnail(journal: Journal, entry: DayEntry): Bitmap? = withContext(Dispatchers.IO) {
        val cached = File(journal.cacheDir(), "${entry.date}.jpg")
        if (cached.exists()) return@withContext BitmapFactory.decodeFile(cached.absolutePath)
        val bmp: Bitmap? = runCatching {
            if (entry.type == "photo") {
                BitmapFactory.decodeFile(entry.file.absolutePath, BitmapFactory.Options().apply { inSampleSize = 8 })
            } else {
                MediaMetadataRetriever().use { r ->
                    r.setDataSource(entry.file.absolutePath)
                    r.getScaledFrameAtTime(300_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 240, 320)
                }
            }
        }.getOrNull()
        bmp?.let { b -> cached.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) } }
        bmp
    }
}
