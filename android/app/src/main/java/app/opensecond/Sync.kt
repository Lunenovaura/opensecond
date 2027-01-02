package app.opensecond

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.source
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Réglages de sauvegarde, gardés dans l'espace privé de l'appli (jamais dans Documents). */
data class BackupConfig(
    val serverUrl: String = "", val serverToken: String = "", val serverUser: String = "",
    val davUrl: String = "", val davUser: String = "", val davPassword: String = "",
    val wifiOnly: Boolean = true,
    val lastRun: String = "", val lastResult: String = "",
) {
    val serverOn get() = serverUrl.isNotEmpty() && serverToken.isNotEmpty()
    val davOn get() = davUrl.isNotEmpty()

    companion object {
        private const val FILE = "sauvegarde"
        fun load(c: Context): BackupConfig {
            val p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            return BackupConfig(
                p.getString("serveur", "") ?: "", p.getString("jeton", "") ?: "", p.getString("compte", "") ?: "",
                p.getString("dav", "") ?: "", p.getString("dav_user", "") ?: "", p.getString("dav_mdp", "") ?: "",
                p.getBoolean("wifi", true), p.getString("dernier", "") ?: "", p.getString("resultat", "") ?: "",
            )
        }
        fun save(c: Context, v: BackupConfig) {
            c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString("serveur", v.serverUrl).putString("jeton", v.serverToken).putString("compte", v.serverUser)
                .putString("dav", v.davUrl).putString("dav_user", v.davUser).putString("dav_mdp", v.davPassword)
                .putBoolean("wifi", v.wifiOnly).putString("dernier", v.lastRun).putString("resultat", v.lastResult)
                .apply()
        }
    }
}

/** Résultat d'une sauvegarde, à montrer à l'utilisateur. */
data class SyncReport(val sent: Int = 0, val received: Int = 0, val conflicts: List<LocalDate> = emptyList(), val errors: List<String> = emptyList()) {
    fun text(): String = buildList {
        if (sent > 0) add(tr("{1} envoyée{2}", sent, if (sent > 1) "s" else ""))
        if (received > 0) add(tr("{1} récupérée{2}", received, if (received > 1) "s" else ""))
        if (conflicts.isNotEmpty()) add(tr("{1} jour{2} différent{3} sur le serveur", conflicts.size, if (conflicts.size > 1) "s" else "", if (conflicts.size > 1) "s" else ""))
        if (errors.isNotEmpty()) add(tr("erreur : {1}", errors.first()))
        if (isEmpty()) add(tr("tout est déjà à jour"))
    }.joinToString(" · ").replaceFirstChar { it.titlecase() }
}

class HttpError(val code: Int, message: String) : IOException(message)

/** Petit client HTTP : uniquement vers les adresses que tu as saisies. */
internal object Http {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false).build()
    private val quick = client.newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()

    fun call(url: String, method: String, headers: Map<String, String> = emptyMap(), body: RequestBody? = null, fast: Boolean = false): Response {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> b.header(k, v) }
        b.method(method, body ?: if (method in listOf("POST", "PUT", "MKCOL", "PROPFIND")) ByteArray(0).toRequestBody(null) else null)
        return (if (fast) quick else client).newCall(b.build()).execute()
    }

    /** Lève une erreur lisible si la réponse est un échec ; sinon renvoie le texte. */
    fun text(r: Response): String = r.use {
        val body = it.body?.string() ?: ""
        if (!it.isSuccessful) {
            val msg = runCatching { JSONObject(body).optString("detail") }.getOrNull()?.takeIf { m -> m.isNotEmpty() } ?: "erreur ${it.code}"
            throw HttpError(it.code, msg)
        }
        body
    }
}

object Sync {
    private val ts = DateTimeFormatter.ofPattern("d MMM à HH:mm", FR)

    fun onAllowedNetwork(c: Context, cfg: BackupConfig): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return !cfg.wifiOnly || caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    /** Adresse propre : http:// ajouté si absent, sans « / » final. */
    fun cleanUrl(u: String): String {
        val t = u.trim().trimEnd('/')
        return if (t.startsWith("http://") || t.startsWith("https://")) t else "http://$t"
    }

    // ------------------------------------------------------------------ serveur OpenSecond

    /** Échange le code du QR (ou copié depuis l'appli web) contre un jeton propre à ce téléphone. */
    suspend fun pair(server: String, code: String): BackupConfig = withContext(Dispatchers.IO) {
        val url = cleanUrl(server)
        val json = JSONObject().put("code", code.trim()).put("name", ("${Build.MANUFACTURER} ${Build.MODEL}".trim() + if (BuildConfig.IS_TEST) " (appli test)" else "")).toString()
        val r = JSONObject(Http.text(Http.call("$url/api/devices/claim", "POST", body = json.toRequestBody("application/json".toMediaType()))))
        BackupConfig(serverUrl = url, serverToken = r.getString("token"), serverUser = r.optString("user"))
    }

    /** Le contenu d'un QR code d'appairage : {"server": "...", "code": "..."}. */
    fun parseQr(text: String): Pair<String, String>? = runCatching {
        val o = JSONObject(text)
        if (o.optString("app") !in listOf("une-seconde", "opensecond")) null else o.getString("server") to o.getString("code")
    }.getOrNull()

    private fun auth(cfg: BackupConfig) = mapOf("Authorization" to "Bearer ${cfg.serverToken}")

    suspend fun reachable(cfg: BackupConfig): Boolean = withContext(Dispatchers.IO) {
        runCatching { Http.text(Http.call("${cfg.serverUrl}/api/ping", "GET", fast = true)); true }.getOrDefault(false)
    }

    private fun upload(cfg: BackupConfig, e: DayEntry, item: JSONObject, force: Boolean): String {
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("day", e.date.toString()).addFormDataPart("start", "0")
            .addFormDataPart("duration", e.duration.toString()).addFormDataPart("rotation", "0")
            .addFormDataPart("keep_audio", "true").addFormDataPart("client_id", item.optString("client_id"))
            .addFormDataPart("if_absent", (!force).toString()).addFormDataPart("caption", e.caption)
            .addFormDataPart("forward", e.forward.toString())
        e.crop?.let { form.addFormDataPart("crop", JSONObject().put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("zoom", it.zoom.toDouble()).toString()) }
        e.fit?.let { form.addFormDataPart("fit", it) }
        if (e.type == "photo") form.addFormDataPart("motion", e.motion)
        val mime = (if (e.type == "photo") "image/jpeg" else "video/mp4").toMediaType()
        form.addFormDataPart("file", e.file.name, e.file.asRequestBody(mime))
        val r = JSONObject(Http.text(Http.call("${cfg.serverUrl}/api/clips", "POST", auth(cfg), form.build())))
        return r.optJSONObject("chosen")?.optString("sha256")?.takeIf { it.isNotEmpty() } ?: r.optString("sha256")
    }

    private fun download(context: Context, cfg: BackupConfig, journal: Journal, day: JSONObject) {
        val date = LocalDate.parse(day.getString("day"))
        val ch = day.getJSONObject("chosen")
        val isPhoto = ch.optString("type") == "photo"
        val tmp = File(context.cacheDir, "recu-$date." + if (isPhoto) "jpg" else "mp4")
        Http.call("${cfg.serverUrl}/media/clip/$date.${if (isPhoto) "photo" else "mp4"}", "GET", auth(cfg)).use { r ->
            if (!r.isSuccessful) throw HttpError(r.code, "erreur ${r.code}")
            r.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
        }
        val crop = ch.optJSONObject("crop")?.let { Crop(it.optDouble("x", .5).toFloat(), it.optDouble("y", .5).toFloat(), it.optDouble("zoom", 1.0).toFloat()) }
        journal.save(date, tmp, if (isPhoto) "photo" else "video", ch.optDouble("duration", 1.0), 0.0, day.optString("caption"),
            ch.optBoolean("forward"), 0, ch.optString("fit").takeIf { it.isNotEmpty() && it != "null" }, crop, "",
            motion = ch.optString("motion").takeIf { it in listOf("zoom", "defilement", "aucune") } ?: "zoom",
            clientId = ch.optString("client_id").takeIf { it.isNotEmpty() }, serverSha = ch.optString("sha256"))
    }

    /**
     * Sauvegarde vers le serveur OpenSecond :
     * - les secondes du téléphone absentes du serveur y sont envoyées ;
     * - celles du serveur absentes du téléphone sont récupérées ;
     * - si un jour a une seconde différente des deux côtés, rien n'est écrasé : c'est un « conflit » à trancher.
     * resolve : "telephone" ou "serveur" pour trancher les conflits passés en paramètre.
     */
    suspend fun syncServer(context: Context, journal: Journal, cfg: BackupConfig,
                           resolve: String? = null, only: Set<LocalDate> = emptySet()): SyncReport = withContext(Dispatchers.IO) {
        val state = JSONObject(Http.text(Http.call("${cfg.serverUrl}/api/sync", "GET", auth(cfg))))
        val remote = mutableMapOf<LocalDate, JSONObject>()
        val daysArr = state.optJSONArray("days")
        if (daysArr != null) for (i in 0 until daysArr.length()) {
            val d = daysArr.getJSONObject(i)
            if (d.optJSONObject("chosen") != null) remote[LocalDate.parse(d.getString("day"))] = d
        }
        var sent = 0; var received = 0
        val conflicts = mutableListOf<LocalDate>(); val errors = mutableListOf<String>()
        val localDays = journal.allDays()
        val removed = context.getSharedPreferences("sauvegarde_serveur", Context.MODE_PRIVATE)
        // jours supprimés sur le téléphone : supprimés aussi sur le serveur (une fois par suppression)
        val deleted = journal.deletedDays()
        if (resolve == null) for ((date, stamp) in deleted) {
            if (!remote.containsKey(date) || removed.getString("del:$date", null) == stamp) continue
            runCatching {
                Http.text(Http.call("${cfg.serverUrl}/api/clips/$date", "DELETE", auth(cfg)))
                removed.edit().putString("del:$date", stamp).apply()
            }.onFailure { errors += "$date : ${it.message}" }
        }
        for (date in localDays.sorted()) {
            if (only.isNotEmpty() && date !in only) continue
            if (resolve == null && Projects.dropFromBackup(context, date)) {
                if (remote.containsKey(date) && !removed.getBoolean(date.toString(), false)) runCatching {
                    Http.text(Http.call("${cfg.serverUrl}/api/clips/$date", "DELETE", auth(cfg)))
                    removed.edit().putBoolean(date.toString(), true).apply()
                }
                continue
            }
            val e = journal.load(date) ?: continue
            val item = journal.chosenJson(date) ?: continue
            val r = remote[date]?.getJSONObject("chosen")
            val same = r != null && (r.optString("client_id").let { it.isNotEmpty() && it == item.optString("client_id") } ||
                r.optString("sha256").let { it.isNotEmpty() && it == item.optString("sha256_serveur") })
            if (same) continue
            try {
                if (r == null || resolve == "telephone") {
                    if (item.optString("client_id").isEmpty()) continue
                    journal.markSynced(date, upload(cfg, e, item, force = resolve == "telephone")); sent++
                } else if (resolve == "serveur") {
                    download(context, cfg, journal, remote.getValue(date)); received++
                } else conflicts += date
            } catch (x: HttpError) {
                if (x.code == 409) conflicts += date else errors += "${date} : ${x.message}"
                if (x.code == 401) throw x
            } catch (x: Exception) { errors += "${date} : ${x.message}" }
        }
        if (resolve == null) for ((date, d) in remote) {
            if (date in localDays || date in deleted || (only.isNotEmpty() && date !in only)) continue
            try { download(context, cfg, journal, d); received++ } catch (x: Exception) { errors += "$date : ${x.message}" }
        }
        // réglages, projets et personnalisation du téléphone (pour les retrouver sur un nouveau téléphone)
        if (resolve == null && !Restore.stateReady(context) &&
            localDays.any { journal.chosenJson(it)?.optString("sha256_serveur")?.isNotEmpty() == true }) Restore.setStateReady(context)
        if (resolve == null && !Restore.stateReady(context)) runCatching {
            val o = JSONObject(Http.text(Http.call("${cfg.serverUrl}/api/mobile/state", "GET", auth(cfg))))
            if (o.has("reglages") || o.has("projets")) errors += tr(Restore.HINT) else Restore.setStateReady(context)
        }
        if (resolve == null && Restore.stateReady(context)) runCatching {
            val root = journal.root
            val state = JSONObject().put("app", "opensecond").put("version", 1)
            File(root, "reglages.json").takeIf { it.exists() }?.let { state.put("reglages", JSONObject(it.readText())) }
            File(root, "projets.json").takeIf { it.exists() }?.let { state.put("projets", org.json.JSONArray(it.readText())) }
            Http.text(Http.call("${cfg.serverUrl}/api/mobile/state", "PUT", auth(cfg), state.toString().toRequestBody("application/json".toMediaType())))
        }.onFailure { if (!(it is HttpError && it.code == 404)) errors += "réglages : ${it.message}" }
        // polices importées dans l'appli : envoyées au serveur (une fois), pour les y retrouver
        if (resolve == null) runCatching {
            fun norm(n: String) = n.lowercase().filter { it.isLetterOrDigit() }
            val remote = JSONObject(Http.text(Http.call("${cfg.serverUrl}/api/fonts", "GET", auth(cfg)))).optJSONArray("fonts")
            val names = (0 until (remote?.length() ?: 0)).map { norm(remote!!.getJSONObject(it).optString("name")) }.toSet()
            journal.fonts().filter { norm(it.nameWithoutExtension) !in names }.forEach { f ->
                val form = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("file", f.name, f.asRequestBody("application/octet-stream".toMediaType())).build()
                runCatching { Http.text(Http.call("${cfg.serverUrl}/api/fonts", "POST", auth(cfg), form)) }
            }
        }
        SyncReport(sent, received, conflicts, errors)
    }

    /** Restauration depuis le serveur : réglages et projets d'abord, puis les secondes absentes. */
    suspend fun restoreServer(context: Context, journal: Journal, cfg: BackupConfig): SyncReport = withContext(Dispatchers.IO) {
        runCatching {
            val o = JSONObject(Http.text(Http.call("${cfg.serverUrl}/api/mobile/state", "GET", auth(cfg))))
            o.optJSONObject("reglages")?.let { File(journal.root, "reglages.json").writeText(it.toString(2)) }
            o.optJSONArray("projets")?.let { File(journal.root, "projets.json").writeText(it.toString(2)) }
        }
        syncServer(context, journal, cfg)
    }

    // ------------------------------------------------------------------ NAS en WebDAV

    fun davAuth(cfg: BackupConfig): Map<String, String> =
        if (cfg.davUser.isEmpty()) emptyMap()
        else mapOf("Authorization" to "Basic " + Base64.encodeToString("${cfg.davUser}:${cfg.davPassword}".toByteArray(), Base64.NO_WRAP))

    fun enc(path: String) = path.split("/").joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    suspend fun testDav(cfg: BackupConfig) = withContext(Dispatchers.IO) {
        val code = Http.call(cfg.davUrl.trimEnd('/') + "/", "PROPFIND", davAuth(cfg) + ("Depth" to "0")).use { it.code }
        when {
            code == 404 -> Http.text(Http.call(cfg.davUrl.trimEnd('/') + "/", "MKCOL", davAuth(cfg)))   // dossier créé
            code == 401 || code == 403 -> throw HttpError(code, tr("identifiant ou mot de passe refusé"))
            code >= 400 -> throw HttpError(code, "erreur $code")
        }
    }

    /**
     * Copie le dossier du journal vers le NAS (WebDAV), en gardant la même organisation (2027/2027-01-01.mp4…).
     * Seuls les fichiers nouveaux ou modifiés sont envoyés. Rien n'est jamais supprimé sur le NAS.
     */
    suspend fun syncDav(context: Context, journal: Journal, cfg: BackupConfig): SyncReport = withContext(Dispatchers.IO) {
        testDav(cfg)
        val index = context.getSharedPreferences("sauvegarde_dav", Context.MODE_PRIVATE)
        val base = cfg.davUrl.trimEnd('/')
        val made = mutableSetOf<String>()
        var sent = 0; val errors = mutableListOf<String>()
        val files = journal.root.walkTopDown().filter { it.isFile }
            .map { it to it.relativeTo(journal.root).invariantSeparatorsPath }
            .filter { (_, rel) -> !rel.startsWith(".cache") && !rel.startsWith("corbeille") && !rel.endsWith(".partiel") && rel != ".nomedia" }
            .toList()
        var stateSkipped = false
        if (!Restore.stateReady(context)) {
            val code = if (index.all.isNotEmpty()) 404 else Http.call("$base/reglages.json", "HEAD", davAuth(cfg)).use { it.code }
            if (code == 404) Restore.setStateReady(context) else stateSkipped = true
        }
        fun dateOf(rel: String) = runCatching { LocalDate.parse(rel.substringAfterLast('/').substringBefore('.')) }.getOrNull()
        // jours supprimés sur le téléphone : leur vidéo ou photo est effacée du NAS
        val deletedDav = journal.deletedDays().keys
        index.all.keys.toList().forEach { rel ->
            val d = dateOf(rel) ?: return@forEach
            if (d in deletedDav && (rel.endsWith(".mp4") || rel.endsWith(".jpg")) && !File(journal.root, rel).exists()) {
                runCatching { Http.call("$base/${enc(rel)}", "DELETE", davAuth(cfg)).close() }
                index.edit().remove(rel).apply()
            }
        }
        for ((f, rel) in files) {
            if (stateSkipped && Restore.isStateFile(rel)) continue
            if (dateOf(rel)?.let { Projects.dropFromBackup(context, it) } == true) {
                if (index.getString(rel, null) != null) {   // retiré de la sauvegarde
                    runCatching { Http.call("$base/${enc(rel)}", "DELETE", davAuth(cfg)).close() }
                    index.edit().remove(rel).apply()
                }
                continue
            }
            val stamp = "${f.length()}:${f.lastModified()}:$base"
            if (index.getString(rel, null) == stamp) continue
            try {
                val dir = rel.substringBeforeLast('/', "")
                if (dir.isNotEmpty()) {
                    var acc = ""
                    for (part in dir.split("/")) {
                        acc = if (acc.isEmpty()) part else "$acc/$part"
                        if (made.add(acc)) Http.call("$base/${enc(acc)}/", "MKCOL", davAuth(cfg)).close()  // 405 = existe déjà
                    }
                }
                Http.text(Http.call("$base/${enc(rel)}", "PUT", davAuth(cfg), f.asRequestBody("application/octet-stream".toMediaType())))
                index.edit().putString(rel, stamp).apply()
                if (rel.endsWith(".mp4") || rel.endsWith(".jpg")) sent++
            } catch (x: Exception) {
                errors += "$rel : ${x.message}"
                if (x is HttpError && (x.code == 401 || x.code == 403)) break
            }
        }
        if (stateSkipped) errors += tr(Restore.HINT)
        // vidéos entières (option commune), rangées dans « Vidéos entières »
        run {
            val dir = "$base/${enc("Vidéos entières")}"
            runCatching { Http.call("$dir/", "MKCOL", davAuth(cfg)).close() }
            for (date in journal.allDays().sorted()) {
                val key = "o:$date"
                if (Projects.onlySeconds(context, date)) {
                    index.getString(key, null)?.let { name ->
                        runCatching { Http.call("$dir/${enc(name)}", "DELETE", davAuth(cfg)).close() }
                        index.edit().remove(key).apply()
                    }
                    continue
                }
                val src = journal.load(date)?.source?.takeIf { it.isNotEmpty() } ?: continue
                if (index.getString("$key:src", null) == src) continue
                runCatching {
                    val uri = android.net.Uri.parse(src)
                    val size = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: return@runCatching
                    val mime = context.contentResolver.getType(uri) ?: "video/mp4"
                    val name = "$date." + if (mime.startsWith("image/")) "jpg" else "mp4"
                    val body = object : RequestBody() {
                        override fun contentType() = mime.toMediaType()
                        override fun contentLength() = size
                        override fun writeTo(sink: okio.BufferedSink) {
                            (context.contentResolver.openInputStream(uri) ?: error(tr("vidéo illisible"))).use { sink.writeAll(it.source()) }
                        }
                    }
                    Http.text(Http.call("$dir/${enc(name)}", "PUT", davAuth(cfg), body))
                    index.edit().putString(key, name).putString("$key:src", src).apply(); sent++
                }.onFailure { errors += tr("vidéo entière du {1} : {2}", date, it.message) }
            }
        }
        SyncReport(sent = sent, errors = errors)
    }

    /** Récupère le dossier du NAS vers le téléphone (fichiers absents seulement), dossier par dossier. */
    suspend fun restoreDav(context: Context, journal: Journal, cfg: BackupConfig): SyncReport = withContext(Dispatchers.IO) {
        if (!cfg.davOn) return@withContext SyncReport(errors = listOf(tr("NAS non configuré")))
        val base = java.net.URI(cfg.davUrl.trimEnd('/') + "/")
        var got = 0; val errors = mutableListOf<String>()
        val propfind = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/></d:prop></d:propfind>"""
        fun walk(rel: String) {
            val url = base.resolve(enc(rel).let { if (it.isEmpty()) "" else "$it/" }).toString()
            val xml = Http.text(Http.call(url, "PROPFIND", davAuth(cfg) + ("Depth" to "1"), propfind.toRequestBody("application/xml".toMediaType())))
            // chaque <response> : href, dossier ou non, taille
            Regex("<(?:\\w+:)?response>(.*?)</(?:\\w+:)?response>", RegexOption.DOT_MATCHES_ALL).findAll(xml).forEach { m ->
                val block = m.groupValues[1]
                val href = Regex("<(?:\\w+:)?href>(.*?)</(?:\\w+:)?href>").find(block)?.groupValues?.get(1) ?: return@forEach
                val path = java.net.URLDecoder.decode(java.net.URI(href).path ?: href, "UTF-8")
                val basePath = java.net.URLDecoder.decode(base.path, "UTF-8")
                if (!path.startsWith(basePath)) return@forEach
                val childRel = path.removePrefix(basePath).trim('/')
                if (childRel.isEmpty() || childRel == rel.trim('/') || childRel.contains("..")) return@forEach
                val isDir = Regex("<(?:\\w+:)?collection\\s*/>").containsMatchIn(block)
                if (isDir) { if (!childRel.startsWith("Vidéos entières")) walk(childRel); return@forEach }
                val size = Regex("<(?:\\w+:)?getcontentlength>(\\d+)<").find(block)?.groupValues?.get(1)?.toLongOrNull() ?: -1
                val dest = File(journal.root, childRel)
                if (dest.exists() && dest.length() == size) return@forEach
                runCatching {
                    dest.parentFile?.mkdirs()
                    val tmp = File(dest.parentFile, dest.name + ".partiel")
                    Http.call(base.resolve(enc(childRel)).toString(), "GET", davAuth(cfg)).use { r ->
                        if (!r.isSuccessful) throw HttpError(r.code, "erreur ${r.code}")
                        r.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    }
                    tmp.renameTo(dest)
                    if (childRel.endsWith(".mp4") || childRel.endsWith(".jpg")) got++
                }.onFailure { errors += "$childRel : ${it.message}" }
            }
        }
        runCatching { walk("") }.onFailure { errors += "NAS : ${it.message}" }
        SyncReport(received = got, errors = errors)
    }

    // ------------------------------------------------------------------ tout

    /** Lance les sauvegardes configurées. auto = lancée toute seule (ouverture ou fermeture de l'appli). */
    private val running = kotlinx.coroutines.sync.Mutex()

    suspend fun runAll(context: Context, journal: Journal, auto: Boolean): SyncReport? {
        if (!running.tryLock()) return if (auto) null else SyncReport(errors = listOf(tr("une sauvegarde est déjà en cours")))
        try { return runAllLocked(context, journal, auto) } finally { running.unlock() }
    }

    private suspend fun runAllLocked(context: Context, journal: Journal, auto: Boolean): SyncReport? {
        val method = BackupMethod.get(context)
        val all = BackupConfig.load(context)
        val cfg = all.copy(serverUrl = if (method == "serveur") all.serverUrl else "", davUrl = if (method == "nas") all.davUrl else "")
        val driveOn = method == "drive" && Drive.connected(context)
        if (!cfg.serverOn && !cfg.davOn && !driveOn) return null
        if (auto && !onAllowedNetwork(context, cfg)) return null
        var total = SyncReport()
        if (cfg.serverOn) {
            if (reachable(cfg)) {
                total = runCatching { syncServer(context, journal, cfg) }.getOrElse {
                    SyncReport(errors = listOf(if (it is HttpError && it.code == 401) tr("ce téléphone a été déconnecté du serveur : reconnecte-le") else tr("serveur : {1}", it.message)))
                }
            } else if (!auto) total = SyncReport(errors = listOf(tr("serveur injoignable (es-tu sur le Wi-Fi de la maison ?)")))
        }
        if (driveOn) {
            val r = runCatching { Drive.sync(context, journal) }.getOrElse { SyncReport(errors = listOf(tr("Google Drive : {1}", it.message))) }
            // remplace « Première sauvegarde en cours… » une fois la sauvegarde finie
            Drive.lastMessage = if (r.errors.isEmpty()) null else "⚠️ " + r.errors.first()
            total = total.copy(sent = total.sent + r.sent, errors = total.errors + r.errors.map { tr("Drive : {1}", it) })
        }
        if (cfg.davOn) {
            val r = runCatching { syncDav(context, journal, cfg) }.getOrElse { SyncReport(errors = listOf(tr("NAS : {1}", it.message))) }
            total = total.copy(sent = total.sent + r.sent, errors = total.errors + r.errors)
        }
        BackupConfig.save(context, BackupConfig.load(context).copy(lastRun = LocalDateTime.now().format(ts), lastResult = total.text()))
        return total
    }
}
