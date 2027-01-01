package app.opensecond

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Réglages de l'appli copiés dans le dossier du journal (reglages.json), pour qu'ils partent avec les sauvegardes,
 * et restauration complète (secondes, projets, réglages) sur un nouveau téléphone.
 */
object Restore {
    /** Change après une restauration : l'appli recharge réglages, projets et journal. */
    var version by mutableIntStateOf(0)
    /** Demande d'ouvrir les réglages de sauvegarde (depuis le guide de démarrage : « J'ai déjà une sauvegarde »). */
    var openBackup by androidx.compose.runtime.mutableStateOf(false)

    /** Écrit reglages.json (appelé à chaque enregistrement des réglages). */
    fun exportSettings(c: Context) = runCatching {
        val all = c.getSharedPreferences("reglages", Context.MODE_PRIVATE).all
        val o = JSONObject()
        all.forEach { (k, v) ->
            if (k == "storage") return@forEach
            o.put(k, JSONObject().put("t", when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; else -> "s" }).put("v", v))
        }
        val f = File(Journal.open(c).root, "reglages.json")
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, "reglages.json.partiel"); tmp.writeText(o.toString(2)); tmp.renameTo(f)
    }

    /** Relit reglages.json et projets.json après avoir récupéré les fichiers d'une sauvegarde. */
    fun applyRestoredFiles(c: Context) {
        val root = Journal.open(c).root
        File(root, "reglages.json").takeIf { it.exists() }?.let { f ->
            runCatching {
                val o = JSONObject(f.readText())
                val e = c.getSharedPreferences("reglages", Context.MODE_PRIVATE).edit()
                o.keys().forEach { k ->
                    if (k == "storage") return@forEach
                    val it = o.getJSONObject(k)
                    when (it.optString("t")) {
                        "b" -> e.putBoolean(k, it.getBoolean("v"))
                        "i" -> e.putInt(k, it.getInt("v"))
                        "l" -> e.putLong(k, it.getLong("v"))
                        "f" -> e.putFloat(k, it.getDouble("v").toFloat())
                        else -> e.putString(k, it.optString("v"))
                    }
                }
                e.putBoolean("onboarded", true).apply()
            }
        }
        File(root, "projets.json").takeIf { it.exists() }?.let { f ->
            runCatching {
                c.getSharedPreferences("projets", Context.MODE_PRIVATE).edit().putString("liste", org.json.JSONArray(f.readText()).toString()).apply()
            }
        }
        val l = c.getSharedPreferences("reglages", Context.MODE_PRIVATE).getString("langue", "") ?: ""
        I18n.set(c, l)
        Projects.version++
        version++
    }

    /** Restauration depuis la sauvegarde choisie : "drive", "nas" ou "serveur". */
    suspend fun run(c: Context, from: String): SyncReport = withContext(Dispatchers.IO) {
        val journal = Journal.open(c)
        val report = when (from) {
            "drive" -> Drive.restore(c, journal)
            "nas" -> Sync.restoreDav(c, journal, BackupConfig.load(c))
            else -> Sync.syncServer(c, journal, BackupConfig.load(c))
        }
        applyRestoredFiles(c)
        report
    }
}
