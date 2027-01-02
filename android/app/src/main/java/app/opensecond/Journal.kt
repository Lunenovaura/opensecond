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
    val fit: String? = null,     // adaptation propre à cette seconde (null = réglage du film)
    val crop: Crop? = null,      // cadrage à la main
    val start: Double = 0.0,
    val rotation: Int = 0,
    val source: String = "",     // lien vers la vidéo d'origine (galerie), pour refaire le choix plus tard
    val motion: String = "zoom", // photos : zoom, defilement ou aucune
)

/** Cadrage à la main : position dans ce qui dépasse (0 à 1) et zoom (1 à 4). */
data class Crop(val x: Float = 0.5f, val y: Float = 0.5f, val zoom: Float = 1f)

/**
 * Le journal, rangé sur le téléphone au format ouvert commun avec le serveur
 * (voir docs/FORMAT-JOURNAL.md) : « Une seconde/AAAA/AAAA-MM-JJ.json » + « .mp4 » ou « .jpg ».
 * Dossier privé de l'appli : aucune permission de stockage nécessaire.
 */
class Journal(context: Context, val root: File = appRoot(context)) {

    companion object {
        fun appRoot(c: Context) = File(c.getExternalFilesDir(null) ?: c.filesDir, "Une seconde")
        private fun docs() = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS)
        /** Documents/OpenSecond pour la version publique, Documents/OpenSecond test pour la version de test :
         *  deux applis ne peuvent pas écrire dans les fichiers l'une de l'autre, chacune a donc son dossier. */
        fun documentsRoot(c: Context): File =
            File(docs(), if (c.packageName.endsWith(".test")) "OpenSecond test" else "OpenSecond")
        /** Le journal à l'endroit choisi dans les réglages. */
        fun open(c: Context): Journal =
            if (Prefs.load(c).storage == "documents") { moveTestFolder(c); Journal(c, documentsRoot(c)) } else Journal(c, appRoot(c))

        /** Les anciennes versions de test rangeaient tout dans Documents/OpenSecond : on le libère pour la version publique. */
        private fun moveTestFolder(c: Context) {
            if (!c.packageName.endsWith(".test")) return
            val old = File(docs(), "OpenSecond"); val new = documentsRoot(c)
            if (File(old, "journal.json").canRead() && !File(new, "journal.json").exists()) runCatching { move(old, new) }
        }

        /** Déplace tout le journal (fichiers vérifiés) vers un autre dossier. */
        fun move(from: File, to: File) {
            if (!from.exists() || from.canonicalPath == to.canonicalPath) return
            to.mkdirs()
            from.walkTopDown().filter { it.isFile && !it.path.contains("/.cache/") }.forEach { f ->
                val dest = File(to, f.relativeTo(from).path)
                dest.parentFile?.mkdirs()
                f.copyTo(dest, overwrite = true)
                if (dest.length() == f.length()) f.delete()
            }
            from.deleteRecursively()
        }
    }
    private val device: String = (Build.MANUFACTURER + "-" + Build.MODEL)
        .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)

    init {
        root.mkdirs()
        // Dossier visible : on évite que chaque seconde apparaisse aussi dans la galerie.
        if (root.path.contains("Documents")) runCatching { File(root, ".nomedia").createNewFile() }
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
            DayEntry(date, media, c.optString("type", "video"), c.optDouble("duree", 1.0), o.optString("legende", ""),
                c.optBoolean("son_en_avant", false),
                c.optString("adaptation", "").takeIf { it in listOf("recadrer", "bandes", "flou") },
                c.optJSONObject("cadrage")?.let { Crop(it.optDouble("x", .5).toFloat(), it.optDouble("y", .5).toFloat(), it.optDouble("zoom", 1.0).toFloat()) },
                c.optDouble("debut", 0.0), c.optInt("rotation", 0), c.optString("source_android", ""),
                c.optString("mouvement", "zoom").takeIf { it in listOf("zoom", "defilement", "aucune") } ?: "zoom")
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
    fun save(date: LocalDate, prepared: File, type: String, duration: Double, start: Double, caption: String,
             forward: Boolean = false, rotation: Int = 0, fit: String? = null, crop: Crop? = null, source: String = "", motion: String = "zoom",
             clientId: String? = null, serverSha: String? = null) {
        val ext = if (type == "photo") "jpg" else "mp4"
        val old = dayJson(date).takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
        old?.optJSONObject("choisi")?.optString("fichier")?.takeIf { it.isNotEmpty() }?.let { toTrash(it) }
        var rel = "${date.year}/$date.$ext"
        var dest = File(root, rel)
        dest.parentFile?.mkdirs()
        if (!prepared.renameTo(dest) && runCatching { prepared.copyTo(dest, overwrite = true) }.isFailure) {
            // Un fichier du même nom existe mais n'est pas à nous (autre appli) : on prend un autre nom
            rel = "${date.year}/$date-${UUID.randomUUID().toString().take(6)}.$ext"
            dest = File(root, rel)
            if (!prepared.renameTo(dest)) prepared.copyTo(dest, overwrite = true)
        }
        prepared.delete()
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
            .put("rotation", rotation)
            .put("client_id", clientId?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString())
        if (source.isNotEmpty()) item.put("source_android", source)
        if (type == "photo") item.put("mouvement", motion)
        if (serverSha != null) item.put("sha256_serveur", serverSha)
        if (crop != null) item.put("cadrage", JSONObject().put("x", crop.x.toDouble()).put("y", crop.y.toDouble()).put("zoom", crop.zoom.toDouble()))
        if (fit != null || crop != null) item.put("adaptation", if (crop != null) "recadrer" else fit)
        val day = (old ?: JSONObject().put("jour", date.toString()).put("reserve", org.json.JSONArray()))
            .put("choisi", item)
            .also { it.remove("supprime") }
            .put("legende", caption.trim().take(120))
            .put("modifie", now())
            .put("appareil", device)
        val json = dayJson(date)
        val tmp = File(json.parentFile, json.name + ".partiel")
        tmp.writeText(day.toString(2))
        if (!tmp.renameTo(json)) { json.delete(); if (!tmp.renameTo(json)) { tmp.delete(); error(tr("Impossible d'écrire la fiche du jour dans {1}", root.path)) } }
        File(cacheDir(), "$date.jpg").delete(); File(cacheDir(), "$date.m.jpg").delete()
    }

    /**
     * Supprime la seconde d'un jour : le fichier part dans la corbeille (30 jours) et la fiche
     * garde la trace de la suppression (« supprime »), pour que les sauvegardes l'effacent aussi
     * au lieu de la remettre sur le téléphone.
     */
    fun deleteDay(date: LocalDate) {
        val json = dayJson(date)
        val o = runCatching { JSONObject(json.readText()) }.getOrNull() ?: return
        o.optJSONObject("choisi")?.optString("fichier")?.takeIf { it.isNotEmpty() }?.let { toTrash(it) }
        o.remove("choisi"); o.put("supprime", now()).put("modifie", now()).put("appareil", device)
        val tmp = File(json.parentFile, json.name + ".partiel")
        tmp.writeText(o.toString(2))
        if (!tmp.renameTo(json)) { json.delete(); tmp.renameTo(json) }
        File(cacheDir(), "$date.jpg").delete(); File(cacheDir(), "$date.m.jpg").delete()
    }

    /** Jours supprimés à la main (avec la date de suppression), pour les retirer aussi des sauvegardes. */
    fun deletedDays(): Map<LocalDate, String> {
        val out = mutableMapOf<LocalDate, String>()
        root.listFiles { f -> f.isDirectory && f.name.matches(Regex("\\d{4}")) }?.forEach { year ->
            year.listFiles { f -> f.name.matches(Regex("\\d{4}-\\d{2}-\\d{2}\\.json")) }?.forEach { f ->
                val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return@forEach
                val d = runCatching { LocalDate.parse(f.nameWithoutExtension) }.getOrNull() ?: return@forEach
                if (o.has("supprime") && o.optJSONObject("choisi") == null) out[d] = o.optString("supprime")
            }
        }
        return out
    }

    /** La fiche de la seconde choisie d'un jour (pour la synchronisation). */
    fun chosenJson(date: LocalDate): JSONObject? =
        dayJson(date).takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()).optJSONObject("choisi") }.getOrNull() }

    /** Note que la seconde de ce jour est bien sur le serveur (empreinte de la version du serveur). */
    fun markSynced(date: LocalDate, serverSha: String) {
        val json = dayJson(date)
        val o = runCatching { JSONObject(json.readText()) }.getOrNull() ?: return
        o.optJSONObject("choisi")?.put("sha256_serveur", serverSha) ?: return
        val tmp = File(json.parentFile, json.name + ".partiel")
        tmp.writeText(o.toString(2)); tmp.renameTo(json)
    }

    /** Importe une musique pour les films. Renvoie son chemin relatif. */
    fun importMusic(context: Context, uri: android.net.Uri, name: String): String {
        val ext = name.substringAfterLast('.', "m4a").lowercase().filter { it.isLetterOrDigit() }.take(4)
        val rel = "musiques/${System.currentTimeMillis()}.$ext"
        val dest = File(root, rel)
        dest.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
        return rel
    }

    /** Importe une police (.ttf / .otf) pour le texte des films. */
    fun importFont(context: Context, uri: android.net.Uri, name: String): File {
        val clean = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "-").take(50).ifBlank { "Police" }
        val ext = if (name.lowercase().endsWith(".otf")) "otf" else "ttf"
        val dest = File(root, "polices/$clean.$ext")
        dest.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input -> dest.outputStream().use { input.copyTo(it) } }
        // la police doit vraiment se lire
        runCatching { android.graphics.Typeface.createFromFile(dest) }.onFailure { dest.delete(); throw IllegalArgumentException(tr("Ce fichier n'est pas une police lisible")) }
        return dest
    }

    fun fonts(): List<File> = File(root, "polices").listFiles { f -> f.extension.lowercase() in listOf("ttf", "otf") }?.sortedBy { it.name } ?: emptyList()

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
