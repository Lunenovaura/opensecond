package app.opensecond

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Prévenir qu'une nouvelle version est sortie, pour ceux qui ont installé l'APK à la main depuis GitHub.
 * Une fois par jour au plus, l'appli demande à GitHub le numéro de la dernière version publique (aucune
 * donnée envoyée). Rien n'est installé tout seul : on propose juste d'ouvrir le téléchargement.
 * Pas de vérification si l'appli vient d'un catalogue (F-Droid, Play Store, Obtainium…), qui s'en charge déjà.
 */
object Updates {
    const val APK = "https://github.com/Lunenovaura/opensecond/releases/latest/download/OpenSecond.apk"
    private const val API = "https://api.github.com/repos/Lunenovaura/opensecond/releases/latest"
    private val STORES = setOf(
        "org.fdroid.fdroid", "org.fdroid.basic", "com.android.vending", "dev.imranr.obtainium", "dev.imranr.obtainium.fdroid",
        "com.looker.droidify", "com.machiav3lli.fdroid", "com.aurora.store", "in.sunilpaulmathew.izzyondroid",
    )

    private fun installer(c: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) c.packageManager.getInstallSourceInfo(c.packageName).installingPackageName
        else @Suppress("DEPRECATION") c.packageManager.getInstallerPackageName(c.packageName)
    }.getOrNull()

    /** Vrai si l'appli doit vérifier elle-même (installée à la main, version publique, réglage activé). */
    fun enabled(c: Context, prefs: Prefs) = prefs.updateCheck && !BuildConfig.IS_TEST && installer(c) !in STORES

    private fun newer(a: String, b: String): Boolean {
        val x = a.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.trimStart('v').split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }

    /** Le numéro de la nouvelle version à proposer, ou null. */
    suspend fun check(c: Context, prefs: Prefs): String? = withContext(Dispatchers.IO) {
        if (!enabled(c, prefs)) return@withContext null
        val p = c.getSharedPreferences("mises_a_jour", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        var latest = p.getString("derniere", null)
        if (now - p.getLong("verifie", 0) > 24 * 3600_000L) {
            runCatching {
                val r = Http.call(API, "GET", mapOf("Accept" to "application/vnd.github+json"))
                latest = JSONObject(Http.text(r)).getString("tag_name").trimStart('v')
                p.edit().putString("derniere", latest).putLong("verifie", now).apply()
            }
        }
        latest?.takeIf { newer(it, BuildConfig.VERSION_NAME) && it != p.getString("ignoree", null) }
    }

    fun skip(c: Context, version: String) =
        c.getSharedPreferences("mises_a_jour", Context.MODE_PRIVATE).edit().putString("ignoree", version).apply()

    fun download(c: Context) = runCatching {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(APK)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
fun UpdateDialog(prefs: Prefs) {
    val context = LocalContext.current
    var version by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { version = Updates.check(context, prefs) }
    val v = version ?: return
    AlertDialog(
        onDismissRequest = { version = null },
        title = { Text(tr("⬆️ Nouvelle version disponible")) },
        text = { Text(tr("OpenSecond {1} est sortie (tu as la {2}). Télécharge-la et ouvre le fichier : elle s'installe par-dessus, sans rien perdre. Tu découvriras les nouveautés au prochain lancement.", v, BuildConfig.VERSION_NAME)) },
        confirmButton = { TextButton(onClick = { Updates.download(context); version = null }) { Text(tr("Télécharger")) } },
        dismissButton = { TextButton(onClick = { Updates.skip(context, v); version = null }) { Text(tr("Plus tard")) } },
    )
}
