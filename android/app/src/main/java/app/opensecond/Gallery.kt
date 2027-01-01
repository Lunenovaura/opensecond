package app.opensecond

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** Une vidéo ou photo de la galerie du téléphone. */
data class GalleryItem(val uri: Uri, val isPhoto: Boolean, val date: LocalDate, val durationMs: Long, val size: Long = 0)

/** Accès (facultatif) à la galerie : repérer ce qui a été filmé chaque jour. */
object Gallery {

    val permissions: Array<String>
        get() = if (Build.VERSION.SDK_INT >= 33)
            arrayOf(android.Manifest.permission.READ_MEDIA_VIDEO, android.Manifest.permission.READ_MEDIA_IMAGES)
        else arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)

    fun allowed(c: Context): Boolean = permissions.all {
        ContextCompat.checkSelfPermission(c, it) == PackageManager.PERMISSION_GRANTED
    } || (Build.VERSION.SDK_INT >= 34 && ContextCompat.checkSelfPermission(
        c, android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED)

    /** L'accès aux photos en entier (et pas seulement aux vidéos ou à une sélection). */
    fun photosAllowed(c: Context): Boolean = ContextCompat.checkSelfPermission(c,
        if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES else android.Manifest.permission.READ_EXTERNAL_STORAGE
    ) == PackageManager.PERMISSION_GRANTED

    private fun query(c: Context, from: LocalDate, toExclusive: LocalDate): List<GalleryItem> {
        if (!allowed(c)) return emptyList()
        val zone = ZoneId.systemDefault()
        val a = from.atStartOfDay(zone).toInstant().toEpochMilli()
        val b = toExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
        val out = mutableListOf<GalleryItem>()
        val sources = listOf(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI to false,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI to true,
        )
        for ((base, isPhoto) in sources) {
            val cols = mutableListOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.SIZE)
            if (!isPhoto) cols += MediaStore.Video.VideoColumns.DURATION
            runCatching {
                c.contentResolver.query(
                    base, cols.toTypedArray(),
                    // Certaines applis photo (ex. celle de GrapheneOS) retirent la date de prise de vue :
                    // on se rabat alors sur la date d'ajout au téléphone (en secondes).
                    "(${MediaStore.MediaColumns.DATE_TAKEN} >= ? AND ${MediaStore.MediaColumns.DATE_TAKEN} < ?) OR " +
                        "((${MediaStore.MediaColumns.DATE_TAKEN} IS NULL OR ${MediaStore.MediaColumns.DATE_TAKEN} = 0) AND " +
                        "${MediaStore.MediaColumns.DATE_ADDED} >= ? AND ${MediaStore.MediaColumns.DATE_ADDED} < ?)",
                    arrayOf(a.toString(), b.toString(), (a / 1000).toString(), (b / 1000).toString()),
                    null
                )?.use { cur ->
                    while (cur.moveToNext()) {
                        val path = cur.getString(2) ?: ""
                        if (path.startsWith(Environment.DIRECTORY_MOVIES + "/OpenSecond")) continue   // nos films exportés
                        val t = cur.getLong(1).takeIf { it > 0 } ?: (cur.getLong(3) * 1000)
                        val size = cur.getLong(4)
                        val uri = ContentUris.withAppendedId(base, cur.getLong(0))
                        var dur = if (isPhoto) 0L else cur.getLong(5)
                        if (!isPhoto && dur <= 0) {
                            // durée absente (copie faite sans analyse par le téléphone) : on la lit dans le fichier
                            dur = runCatching { android.media.MediaMetadataRetriever().use { r -> r.setDataSource(c, uri)
                                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() } }.getOrNull() ?: 0L
                            if (dur <= 0) continue   // vidéo vide ou illisible
                        }
                        val day = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
                        // même fichier en double (ex. copie dans DCIM/OpenSecond) : on n'en montre qu'un
                        if (size > 0 && out.any { it.isPhoto == isPhoto && it.size == size && it.date == day }) continue
                        out += GalleryItem(uri, isPhoto, day, dur, size)
                    }
                }
            }
        }
        return out.sortedBy { it.date }
    }

    suspend fun daysWithMedia(c: Context, ym: YearMonth): Set<LocalDate> = withContext(Dispatchers.IO) {
        query(c, ym.atDay(1), ym.plusMonths(1).atDay(1)).map { it.date }.toSet()
    }

    suspend fun daysBetween(c: Context, from: LocalDate, toInclusive: LocalDate): Set<LocalDate> = withContext(Dispatchers.IO) {
        query(c, from, toInclusive.plusDays(1)).map { it.date }.toSet()
    }

    suspend fun forDay(c: Context, day: LocalDate): List<GalleryItem> = withContext(Dispatchers.IO) {
        query(c, day, day.plusDays(1))
    }

    suspend fun thumbnail(c: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { c.contentResolver.loadThumbnail(uri, Size(240, 320), null) }.getOrNull()
    }

    /** Copie une vidéo filmée dans l'appli vers la galerie (Films/OpenSecond) : rien n'est perdu. */
    suspend fun copyToGallery(c: Context, file: File): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "OpenSecond_${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/OpenSecond")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val r = c.contentResolver
            val uri = r.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
            r.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            values.clear(); values.put(MediaStore.Video.Media.IS_PENDING, 0)
            r.update(uri, values, null, null)
            uri
        }.getOrNull()
    }
}
