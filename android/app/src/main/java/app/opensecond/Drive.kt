package app.opensecond

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Sauvegarde dans Google Drive, sans les services Google du téléphone :
 * connexion dans le navigateur (OAuth avec PKCE), puis l'API Drive.
 * Autorisation « drive.file » : l'appli ne voit que les fichiers qu'elle a créés (son dossier OpenSecond).
 */
object Drive {
    /** Chaque version (test, publique) a son propre identifiant Google. */
    val CLIENT_ID: String = BuildConfig.DRIVE_CLIENT_ID
    /** Faux tant que la version publique n'a pas d'identifiant : Google Drive n'est alors pas proposé. */
    val available get() = CLIENT_ID.isNotEmpty()
    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    private const val FOLDER = "application/vnd.google-apps.folder"
    private const val PREFS = "google_drive"

    /** Change quand la connexion change : l'écran des réglages se met à jour. */
    var version by mutableIntStateOf(0)

    /** Dernier message de connexion (succès ou erreur), affiché en clair dans les réglages. */
    var lastMessage by androidx.compose.runtime.mutableStateOf<String?>(null)

    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS).build()

    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun redirectUri(c: Context) = "${c.packageName}:/oauth2redirect"
    fun connected(c: Context) = !p(c).getString("refresh", null).isNullOrEmpty()
    /** Réglage commun à toutes les sauvegardes (Drive, NAS) : envoyer aussi les vidéos entières. */
    fun fullVideos(c: Context) = c.getSharedPreferences("sauvegarde_options", Context.MODE_PRIVATE).getBoolean("videos_entieres", false)
    fun setFullVideos(c: Context, on: Boolean) { c.getSharedPreferences("sauvegarde_options", Context.MODE_PRIVATE).edit().putBoolean("videos_entieres", on).apply(); version++ }

    fun disconnect(c: Context) {
        val token = p(c).getString("refresh", null)
        p(c).edit().clear().apply()
        c.getSharedPreferences("$PREFS-index", Context.MODE_PRIVATE).edit().clear().apply()
        version++
        if (token != null) Thread { runCatching {   // retire aussi l'accès côté Google
            http.newCall(Request.Builder().url("https://oauth2.googleapis.com/revoke")
                .post(FormBody.Builder().add("token", token).build()).build()).execute().close() } }.start()
    }

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    /** Ouvre la page de connexion Google dans le navigateur. */
    fun startLogin(c: Context) {
        val rnd = SecureRandom()
        val verifier = b64(ByteArray(48).also { rnd.nextBytes(it) })
        val state = b64(ByteArray(16).also { rnd.nextBytes(it) })
        p(c).edit().putString("verifier", verifier).putString("state", state).apply()
        val challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val url = Uri.parse("https://accounts.google.com/o/oauth2/v2/auth").buildUpon()
            .appendQueryParameter("client_id", CLIENT_ID)
            .appendQueryParameter("redirect_uri", redirectUri(c))
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", SCOPE)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", state)
            .appendQueryParameter("prompt", "consent")
            .build()
        c.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Retour de la page Google vers l'appli : échange du code contre un jeton. Renvoie un message d'erreur, ou null. */
    suspend fun finishLogin(c: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val err = uri.getQueryParameter("error")
        if (err != null) return@withContext if (err == "access_denied") tr("Connexion annulée") else tr("Google a refusé : {1}", err)
        val code = uri.getQueryParameter("code") ?: return@withContext tr("Réponse de Google incomplète")
        if (uri.getQueryParameter("state") != p(c).getString("state", null)) return@withContext tr("Réponse inattendue : recommence la connexion")
        runCatching {
            val body = FormBody.Builder()
                .add("code", code).add("client_id", CLIENT_ID).add("redirect_uri", redirectUri(c))
                .add("grant_type", "authorization_code").add("code_verifier", p(c).getString("verifier", "") ?: "")
                .build()
            val o = JSONObject(text(Request.Builder().url("https://oauth2.googleapis.com/token").post(body).build()))
            val refresh = o.optString("refresh_token")
            if (refresh.isEmpty()) error(tr("pas de jeton durable"))
            p(c).edit().putString("refresh", refresh).putString("access", o.optString("access_token"))
                .putLong("expire", System.currentTimeMillis() + o.optLong("expires_in", 3000) * 1000 - 60_000)
                .remove("verifier").remove("state").apply()
            version++
        }.exceptionOrNull()?.let { tr("Connexion impossible : {1}", it.message) }
    }

    private fun text(req: Request): String = http.newCall(req).execute().use { r ->
        val b = r.body?.string() ?: ""
        if (!r.isSuccessful) throw HttpError(r.code, runCatching {
            JSONObject(b).let { o -> o.optJSONObject("error")?.optString("message") ?: o.optString("error_description").ifEmpty { o.optString("error") } }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: "erreur ${r.code}")
        b
    }

    private fun access(c: Context): String {
        val pr = p(c)
        val a = pr.getString("access", null)
        if (a != null && System.currentTimeMillis() < pr.getLong("expire", 0)) return a
        val refresh = pr.getString("refresh", null) ?: throw HttpError(401, tr("Google Drive n'est pas connecté"))
        val o = try {
            JSONObject(text(Request.Builder().url("https://oauth2.googleapis.com/token").post(FormBody.Builder()
                .add("client_id", CLIENT_ID).add("refresh_token", refresh).add("grant_type", "refresh_token").build()).build()))
        } catch (e: HttpError) {
            if (e.code == 400 || e.code == 401) { pr.edit().remove("refresh").apply(); version++
                throw HttpError(401, tr("la connexion à Google Drive a expiré : reconnecte-toi")) }
            throw e
        }
        pr.edit().putString("access", o.getString("access_token"))
            .putLong("expire", System.currentTimeMillis() + o.optLong("expires_in", 3000) * 1000 - 60_000).apply()
        return o.getString("access_token")
    }

    private fun api(c: Context, url: String) = Request.Builder().url(url).header("Authorization", "Bearer ${access(c)}")

    /** Identifiant d'un dossier (créé s'il n'existe pas). parent = null : à la racine du Drive. */
    private fun folder(c: Context, name: String, parent: String?): String {
        val idx = c.getSharedPreferences("$PREFS-index", Context.MODE_PRIVATE)
        val key = "dossier:${parent ?: "racine"}/$name"
        idx.getString(key, null)?.let { return it }
        val q = "name = '${name.replace("'", "\\'")}' and mimeType = '$FOLDER' and trashed = false" +
            (if (parent != null) " and '$parent' in parents" else " and 'root' in parents")
        val found = JSONObject(text(api(c, "https://www.googleapis.com/drive/v3/files?fields=files(id)&q=" + Uri.encode(q)).get().build()))
            .optJSONArray("files")?.optJSONObject(0)?.optString("id")
        val id = found ?: JSONObject(text(api(c, "https://www.googleapis.com/drive/v3/files?fields=id").post(
            JSONObject().put("name", name).put("mimeType", FOLDER).apply { if (parent != null) put("parents", org.json.JSONArray().put(parent)) }
                .toString().toRequestBody("application/json".toMediaType())).build())).getString("id")
        idx.edit().putString(key, id).apply()
        return id
    }

    private fun streamBody(length: Long, mime: String, open: () -> java.io.InputStream) = object : RequestBody() {
        override fun contentType() = mime.toMediaType()
        override fun contentLength() = length
        override fun writeTo(sink: BufferedSink) { open().use { sink.writeAll(it.source()) } }
    }

    /** Envoi « reprenable » : adapté aux grosses vidéos. existingId = remplacer ce fichier. */
    private fun upload(c: Context, name: String, parent: String, existingId: String?, length: Long, mime: String, open: () -> java.io.InputStream): String {
        val meta = JSONObject().put("name", name).apply { if (existingId == null) put("parents", org.json.JSONArray().put(parent)) }
        val start = api(c, if (existingId == null) "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id"
            else "https://www.googleapis.com/upload/drive/v3/files/$existingId?uploadType=resumable&fields=id")
            .header("X-Upload-Content-Type", mime).header("X-Upload-Content-Length", length.toString())
            .method(if (existingId == null) "POST" else "PATCH", meta.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()
        val location = http.newCall(start).execute().use { r ->
            if (r.code == 404 && existingId != null) return upload(c, name, parent, null, length, mime, open)   // supprimé du Drive entre-temps
            if (!r.isSuccessful) throw HttpError(r.code, "erreur ${r.code}")
            r.header("Location") ?: throw HttpError(500, tr("adresse d'envoi manquante"))
        }
        return JSONObject(text(Request.Builder().url(location).put(streamBody(length, mime, open)).build())).getString("id")
    }

    /** Récupère tout le dossier « OpenSecond » du Drive vers le téléphone (fichiers absents seulement). */
    suspend fun restore(c: Context, journal: Journal): SyncReport = withContext(Dispatchers.IO) {
        val idx = c.getSharedPreferences("$PREFS-index", Context.MODE_PRIVATE)
        val root = folder(c, "OpenSecond", null)
        var got = 0; val errors = mutableListOf<String>()
        fun walk(folderId: String, rel: String) {
            var page: String? = null
            do {
                val q = Uri.encode("'$folderId' in parents and trashed = false")
                val url = "https://www.googleapis.com/drive/v3/files?pageSize=1000&fields=nextPageToken,files(id,name,mimeType,size)&q=$q" +
                    (page?.let { "&pageToken=" + Uri.encode(it) } ?: "")
                val o = JSONObject(text(api(c, url).get().build()))
                val files = o.optJSONArray("files")
                for (i in 0 until (files?.length() ?: 0)) {
                    val f = files!!.getJSONObject(i)
                    val name = f.getString("name"); val path = if (rel.isEmpty()) name else "$rel/$name"
                    if (f.getString("mimeType") == FOLDER) {
                        if (name != "Vidéos entières") walk(f.getString("id"), path)   // les vidéos entières restent sur le Drive
                        continue
                    }
                    if (name.contains("..") || name.contains('/')) continue
                    val dest = File(journal.root, path)
                    if (dest.exists() && dest.length() == f.optLong("size", -1)) continue
                    runCatching {
                        dest.parentFile?.mkdirs()
                        val tmp = File(dest.parentFile, dest.name + ".partiel")
                        http.newCall(api(c, "https://www.googleapis.com/drive/v3/files/${f.getString("id")}?alt=media").get().build()).execute().use { r ->
                            if (!r.isSuccessful) throw HttpError(r.code, "erreur ${r.code}")
                            r.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                        }
                        tmp.renameTo(dest)
                        idx.edit().putString("f:$path", "${f.getString("id")}|${dest.length()}:${dest.lastModified()}").apply()
                        if (name.endsWith(".mp4") || name.endsWith(".jpg")) got++
                    }.onFailure { errors += "$path : ${it.message}" }
                }
                page = o.optString("nextPageToken").takeIf { it.isNotEmpty() }
            } while (page != null)
        }
        walk(root, "")
        SyncReport(received = got, errors = errors)
    }

    /**
     * Copie le journal dans « OpenSecond » sur le Drive (même organisation : 2027/2027-01-01.mp4…).
     * Avec l'option « vidéos entières », les vidéos d'origine de la galerie vont dans « OpenSecond/Vidéos entières ».
     * Rien n'est jamais supprimé sur le Drive.
     */
    suspend fun sync(c: Context, journal: Journal): SyncReport = withContext(Dispatchers.IO) {
        val idx = c.getSharedPreferences("$PREFS-index", Context.MODE_PRIVATE)
        val root = folder(c, "OpenSecond", null)
        var sent = 0; val errors = mutableListOf<String>()
        // Vidéos entières à retirer : jours qui n'appartiennent qu'à des projets terminés réglés sur « seulement les secondes »
        fun excluded(date: java.time.LocalDate) = Projects.onlySeconds(c, date)
        fun dateOf(rel: String) = runCatching { java.time.LocalDate.parse(rel.substringAfterLast('/').substringBefore('.')) }.getOrNull()
        fun remove(key: String) {
            val id = idx.getString(key, null)?.substringBefore('|') ?: return
            runCatching { http.newCall(api(c, "https://www.googleapis.com/drive/v3/files/$id").delete().build()).execute().close() }
            idx.edit().remove(key).apply()
        }
        idx.all.keys.filter { it.startsWith("oid:") }.forEach { k ->
            val d = runCatching { java.time.LocalDate.parse(k.removePrefix("oid:")) }.getOrNull()
            if (d != null && excluded(d)) { remove(k); idx.edit().remove("o:$d").apply() }
        }
        // jours supprimés sur le téléphone : leur vidéo ou photo est effacée du Drive
        val deleted = journal.deletedDays().keys
        idx.all.keys.filter { it.startsWith("f:") }.forEach { k ->
            val rel = k.removePrefix("f:"); val d = dateOf(rel) ?: return@forEach
            if (d in deleted && (rel.endsWith(".mp4") || rel.endsWith(".jpg")) && !java.io.File(journal.root, rel).exists()) remove(k)
        }
        // projets terminés réglés sur « retirer » : leurs jours sont effacés du Drive
        idx.all.keys.filter { it.startsWith("f:") }.forEach { k ->
            val d = dateOf(k.removePrefix("f:")) ?: return@forEach
            if (Projects.dropFromBackup(c, d)) remove(k)
        }
        val files = journal.root.walkTopDown().filter { it.isFile }
            .map { it to it.relativeTo(journal.root).invariantSeparatorsPath }
            .filter { (_, rel) -> !rel.startsWith(".cache") && !rel.startsWith("corbeille") && !rel.endsWith(".partiel") && rel != ".nomedia" }
            .toList()
        var stateSkipped = false
        if (!Restore.stateReady(c)) {
            // ce téléphone a déjà sauvegardé ici : c'est lui la référence
            if (idx.all.keys.any { it.startsWith("f:") } || findFile(c, "reglages.json", root) == null) Restore.setStateReady(c) else stateSkipped = true
        }
        for ((f, rel) in files) {
            if (stateSkipped && Restore.isStateFile(rel)) continue
            if (dateOf(rel)?.let { Projects.dropFromBackup(c, it) } == true) continue
            val stamp = "${f.length()}:${f.lastModified()}"
            val known = idx.getString("f:$rel", null)
            if (known?.substringAfter('|') == stamp) continue
            try {
                var parent = root
                rel.substringBeforeLast('/', "").split("/").filter { it.isNotEmpty() }.forEach { parent = folder(c, it, parent) }
                val mime = when (f.extension.lowercase()) { "mp4" -> "video/mp4"; "jpg" -> "image/jpeg"; "json" -> "application/json"; else -> "application/octet-stream" }
                val existing = known?.substringBefore('|') ?: findFile(c, f.name, parent)   // pas de doublon sur le Drive
                val id = upload(c, f.name, parent, existing, f.length(), mime) { f.inputStream() }
                idx.edit().putString("f:$rel", "$id|$stamp").apply()
                if (rel.endsWith(".mp4") || rel.endsWith(".jpg")) sent++
            } catch (e: Exception) {
                errors += "$rel : ${e.message}"
                if (e is HttpError && (e.code == 401 || e.code == 403)) return@withContext SyncReport(sent, errors = errors)
            }
        }
        run {
            val dir = folder(c, "Vidéos entières", root)
            for (date in journal.allDays().sorted()) {
                if (excluded(date)) continue
                val src = journal.load(date)?.source?.takeIf { it.isNotEmpty() } ?: continue
                if (idx.getString("o:$date", null) == src) continue
                runCatching {
                    val uri = Uri.parse(src)
                    val size = c.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: return@runCatching
                    val mime = c.contentResolver.getType(uri) ?: "video/mp4"
                    val ext = if (mime.startsWith("image/")) "jpg" else "mp4"
                    val id = upload(c, "$date.$ext", dir, null, size, mime) { c.contentResolver.openInputStream(uri) ?: error(tr("vidéo illisible")) }
                    idx.edit().putString("o:$date", src).putString("oid:$date", id).apply(); sent++
                }.onFailure { errors += tr("vidéo entière du {1} : {2}", date, it.message) }
            }
        }
        SyncReport(sent = sent, errors = errors + if (stateSkipped) listOf(tr(Restore.HINT)) else emptyList())
    }

    private fun findFile(c: Context, name: String, parent: String): String? {
        val q = Uri.encode("name = '${name.replace("'", "\\'")}' and '$parent' in parents and trashed = false")
        return JSONObject(text(api(c, "https://www.googleapis.com/drive/v3/files?fields=files(id)&q=$q").get().build()))
            .optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotEmpty() }
    }
}
