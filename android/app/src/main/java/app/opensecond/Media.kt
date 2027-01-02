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
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    suspend fun cutVideo(context: Context, uri: Uri, startMs: Long, durationMs: Long, out: File, rotation: Int = 0) =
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
            val edited = EditedMediaItem.Builder(item).apply {
                if (rotation % 360 != 0) {
                    // Media3 tourne dans le sens inverse des aiguilles d'une montre
                    setEffects(Effects(listOf(), listOf(ScaleAndRotateTransformation.Builder().setRotationDegrees(((360 - rotation) % 360).toFloat()).build())))
                }
            }.build()
            val composition = Composition.Builder(EditedMediaItemSequence(edited))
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
    suspend fun preparePhoto(context: Context, uri: Uri, out: File, extraRotation: Int = 0) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2560) sample *= 2
        val bmp = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error(tr("Photo illisible"))
        val rotation = ((resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0) + extraRotation) % 360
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

    /** Images régulières d'une vidéo, pour la bande façon logiciel de montage. */
    private val stripMemory = java.util.concurrent.ConcurrentHashMap<String, Array<Bitmap?>>()

    /**
     * Images de la bande de montage, livrées au fur et à mesure (onFrame) pour qu'elles s'affichent
     * sans attendre la dernière. Trois lecteurs travaillent en parallèle, et les images sont gardées
     * en cache (mémoire et disque) : la deuxième ouverture est instantanée.
     */
    suspend fun strip(context: Context, uri: Uri, count: Int, onFrame: (Int, Bitmap) -> Unit) = withContext(Dispatchers.IO) {
        val key = uri.toString()
        val mem = stripMemory.getOrPut(key) { arrayOfNulls(count) }
        val dir = File(context.cacheDir, "bandes").apply { mkdirs() }
        val base = Integer.toHexString(key.hashCode())
        val missing = mutableListOf<Int>()
        for (i in 0 until count) {
            val b = mem[i] ?: File(dir, "$base-$i.jpg").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
            if (b != null) { mem[i] = b; withContext(Dispatchers.Main) { onFrame(i, b) } } else missing += i
        }
        if (missing.isEmpty()) return@withContext
        val dur = runCatching { MediaMetadataRetriever().use { r -> r.setDataSource(context, uri); r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() } }.getOrNull() ?: 0L
        if (dur <= 0) return@withContext
        coroutineScope {
            (0 until 3).map { worker ->
                async {
                    runCatching {
                        MediaMetadataRetriever().use { r ->
                            r.setDataSource(context, uri)
                            missing.filterIndexed { n, _ -> n % 3 == worker }.forEach { i ->
                                val t = (dur * (i + 0.5) / count).toLong() * 1000
                                val f = r.getScaledFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160) ?: return@forEach
                                mem[i] = f
                                runCatching { File(dir, "$base-$i.jpg").outputStream().use { f.compress(Bitmap.CompressFormat.JPEG, 75, it) } }
                                withContext(Dispatchers.Main) { onFrame(i, f) }
                            }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    /** Une image d'une vidéo (pour le fond flouté de l'aperçu). */
    suspend fun frameAt(context: Context, uri: Uri, ms: Long): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            MediaMetadataRetriever().use { r ->
                r.setDataSource(context, uri)
                r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320)
            }
        }.getOrNull()
    }

    /** Largeur et hauteur affichées (rotation comprise) d'une vidéo ou d'une photo. */
    fun dimensions(file: File, isPhoto: Boolean): Pair<Int, Int> = runCatching {
        if (isPhoto) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, o); o.outWidth to o.outHeight
        } else MediaMetadataRetriever().use { r ->
            r.setDataSource(file.absolutePath)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot % 180 != 0) h to w else w to h
        }
    }.getOrDefault(0 to 0)

    /** Miniature d'un jour pour l'agenda (mise en cache). */
    suspend fun thumbnail(journal: Journal, entry: DayEntry): Bitmap? = withContext(Dispatchers.IO) {
        // miniature assez grande pour l'agenda en 1 ou 2 colonnes
        val cached = File(journal.cacheDir(), "${entry.date}.m.jpg")
        if (cached.exists()) return@withContext BitmapFactory.decodeFile(cached.absolutePath)
        val bmp: Bitmap? = runCatching {
            if (entry.type == "photo") {
                BitmapFactory.decodeFile(entry.file.absolutePath, BitmapFactory.Options().apply { inSampleSize = 4 })
            } else {
                MediaMetadataRetriever().use { r ->
                    r.setDataSource(entry.file.absolutePath)
                    r.getScaledFrameAtTime(300_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 540, 720)
                }
            }
        }.getOrNull()
        bmp?.let { b -> cached.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 80, it) } }
        bmp
    }
}
