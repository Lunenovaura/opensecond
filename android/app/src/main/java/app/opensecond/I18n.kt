package app.opensecond

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.util.Locale

/**
 * Traductions de l'appli. Le texte français sert de clé ; les autres langues sont dans
 * assets/i18n/<langue>.json. Un texte sans traduction reste en français.
 */
object I18n {
    val LANGS = listOf("fr" to "Français", "en" to "English", "es" to "Español", "pt" to "Português", "de" to "Deutsch", "it" to "Italiano")
    private const val PREFS = "reglages"

    /** Langue affichée (fr, en, es, pt, de, it). Changer cette valeur met tout l'écran à jour. */
    var lang by mutableStateOf("fr")
        private set
    /** Choix de l'utilisateur : "" = langue du téléphone. */
    var choice by mutableStateOf("")
        private set

    private var app: Context? = null
    private val tables = mutableMapOf<String, Map<String, String>>()

    val locale: Locale get() = Locale.forLanguageTag(lang)

    fun init(c: Context) {
        if (app != null) return
        app = c.applicationContext
        choice = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("langue", "") ?: ""
        lang = resolve(choice)
    }

    fun set(c: Context, code: String) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("langue", code).apply()
        choice = code
        lang = resolve(code)
        Restore.exportSettings(c)
    }

    private fun resolve(code: String): String {
        val wanted = code.ifEmpty { Locale.getDefault().language }
        return if (LANGS.any { it.first == wanted }) wanted else if (code.isEmpty()) "en" else "fr"
    }

    fun table(l: String): Map<String, String> = tables.getOrPut(l) {
        val c = app ?: return emptyMap()
        runCatching {
            val o = JSONObject(c.assets.open("i18n/$l.json").bufferedReader().use { it.readText() })
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
    }
}

/** Texte traduit. {1}, {2}… sont remplacés par les valeurs données. */
fun tr(fr: String, vararg args: Any?): String {
    val l = I18n.lang
    var t = if (l == "fr") fr else I18n.table(l)[fr] ?: fr
    args.forEachIndexed { i, v -> t = t.replace("{${i + 1}}", v.toString()) }
    return t
}
