package app.opensecond

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Une seconde enregistrée pour un jour. */
data class DayEntry(
    val date: LocalDate,
    val file: File,
    val type: String,        // "video" ou "photo"
    val duration: Double,
    val caption: String,
    val forward: Boolean = false,
)

/**
 * Le journal, rangé sur le téléphone au format ouvert commun avec le serveur
 * (voir docs/FORMAT-JOURNAL.md) : « Une seconde/AAAA/AAAA-MM-JJ.json » + « .mp4 » ou « .jpg ».
 * Dossier privé de l'appli : aucune permission de stockage nécessaire.
 */
class Journal(context: Context) {
    val root: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "Une seconde")
    private val device: String = (Build.MANUFACTURER + "-" + Build.MODEL)
        .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)

    init {
        root.mkdirs()
        val info = File(root, "journal.json")
        if (!info.exists()) {
            info.writeText(
                JSONObject()
                    .put("format", "une-seconde")
                    .put("version", 1)
                    .put("titre", "Mon année")
                    .put("cree", now())
                    .put("reglages", JSONObject().put("duree_par_defaut", 1.0))
                    .toString(2)
            )
        }
    }

    fun cacheDir(): File = File(root, ".cache/miniatures").apply { mkdirs() }

    private fun dayJson(date: LocalDate) = File(root, "${date.year}/$date.json")

    fun load(date: LocalDate): DayEntry? {
        val f = dayJson(date)
        if (!f.exists()) return null
        return try {
            val o = JSONObject(f.readText())
            val c = o.optJSONObject("choisi") ?: return null
            val media = File(root, c.getString("fichier"))
            if (!media.exists()) return null
            DayEntry(date, media, c.optString("type", "video"), c.optDouble("duree", 1.0), o.optString("legende", ""), c.optBoolean("son_en_avant", false))
        } catch (e: Exception) {
            null  // fichier abîmé : ignoré, jamais supprimé
        }
    }

    fun month(ym: YearMonth): Map<LocalDate, DayEntry> =
        (1..ym.lengthOfMonth()).mapNotNull { load(ym.atDay(it)) }.associateBy { it.date }

    fun between(a: LocalDate, b: LocalDate): List<DayEntry> =
        generateSequence(a) { it.plusDays(1) }.takeWhile { !it.isAfter(b) }.mapNotNull { load(it) }.toList()

    /** Place occupée par le journal (hors cache). */
    fun sizeBytes(): Long = root.walkTopDown().filter { it.isFile && !it.path.contains("/.cache/") }.sumOf { it.length() }

    /** Tous les jours qui ont une seconde. */
    fun allDays(): Set<LocalDate> {
        val days = mutableSetOf<LocalDate>()
        root.listFiles { f -> f.isDirectory && f.name.matches(Regex("\\d{4}")) }?.forEach { year ->
            year.listFiles { f -> f.name.matches(Regex("\\d{4}-\\d{2}-\\d{2}\\.json")) }?.forEach { f ->
                val d = runCatching { LocalDate.parse(f.nameWithoutExtension) }.getOrNull()
                if (d != null && load(d) != null) days += d
            }
        }
        return days
    }

    /** Série en cours et record. Un jour rempli en retard compte. */
    fun streaks(today: LocalDate = LocalDate.now()): Pair<Int, Int> {
        val days = allDays()
        var cur = 0
        var d = if (today in days) today else today.minusDays(1)
        while (d in days) { cur++; d = d.minusDays(1) }
        var best = 0; var run = 0; var prev: LocalDate? = null
        for (x in days.sorted()) {
            run = if (prev != null && ChronoUnit.DAYS.between(prev, x) == 1L) run + 1 else 1
            best = maxOf(best, run); prev = x
        }
        return cur to best
    }

    /**
     * Range la seconde prête (déjà coupée) comme seconde du jour.
     * S'il y en avait déjà une, elle part dans la corbeille (30 jours).
     */
    fun save(date: LocalDate, prepared: File, type: String, duration: Double, start: Double, caption: String, forward: Boolean = false) {
        val ext = if (type == "photo") "jpg" else "mp4"
        val rel = "${date.year}/$date.$ext"
        val old = dayJson(date).takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
        old?.optJSONObject("choisi")?.optString("fichier")?.takeIf { it.isNotEmpty() }?.let { toTrash(it) }
        val dest = File(root, rel)
        dest.parentFile?.mkdirs()
        if (!prepared.renameTo(dest)) { prepared.copyTo(dest, overwrite = true); prepared.delete() }
        val number = (old?.optJSONObject("choisi")?.optInt("numero", 0) ?: 0) + 1
        val item = JSONObject()
            .put("numero", number)
            .put("fichier", rel)
            .put("type", type)
            .put("duree", duration)
            .put("son", type == "video")
            .put("son_en_avant", forward && type == "video")
            .put("sha256", sha256(dest))
            .put("taille", dest.length())
            .put("ajoute", now())
            .put("debut", start)
            .put("rotation", 0)
            .put("client_id", UUID.randomUUID().toString())
        val day = (old ?: JSONObject().put("jour", date.toString()).put("reserve", org.json.JSONArray()))
            .put("choisi", item)
            .put("legende", caption.trim().take(120))
            .put("modifie", now())
            .put("appareil", device)
        val json = dayJson(date)
        val tmp = File(json.parentFile, json.name + ".partiel")
        tmp.writeText(day.toString(2))
        tmp.renameTo(json)
        File(cacheDir(), "$date.jpg").delete()
    }

    private fun toTrash(rel: String) {
        val src = File(root, rel)
        if (!src.exists()) return
        val dst = File(root, "corbeille/$rel")
        dst.parentFile?.mkdirs()
        val target = if (dst.exists()) File(dst.parentFile, "${System.currentTimeMillis()}-${dst.name}") else dst
        if (!src.renameTo(target)) { src.copyTo(target); src.delete() }
    }

    private fun now(): String = OffsetDateTime.now().withNano(0).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = input.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
