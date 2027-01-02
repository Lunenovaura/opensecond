package app.opensecond

import android.content.Context

/** Réglages de l'appli (propres à ce téléphone). */
data class Prefs(
    val onboarded: Boolean = false,
    val durationS: Float = 1f,          // 1 / 1,5 / 2 / 3 s
    val aspect: String = "16:9",        // 16:9, 9:16, 1:1, 4:5
    val fit: String = "recadrer",       // recadrer (zoom) ou bandes
    val theme: String = "auto",         // auto, clair, sombre
    // Rappels (seulement si la seconde du jour manque)
    val surpriseCount: Int = 1,         // 0, 1 ou 2 rappels « surprise » à une heure au hasard
    val surpriseFrom: Int = 10,         // fenêtre des surprises (heures)
    val surpriseTo: Int = 20,
    val eveningOn: Boolean = true,      // « ta flamme va s'éteindre »
    val eveningHour: Int = 21,
    val eveningMinute: Int = 30,
    val fixedTimes: List<Int> = emptyList(),   // rappels à heure fixe, en minutes depuis minuit
    val remindersOn: Boolean = false,
    val backup: String = "telephone",   // telephone, drive, serveur (les deux derniers : bientôt)
    val storage: String = "documents",  // Documents/OpenSecond (ancien : dossier privé « appli »)
    // Export
    val textMode: String = "date",      // aucun, date, legende, les-deux
    val musicFile: String = "",         // chemin relatif dans le journal (musiques/…)
    val musicName: String = "",
    val musicVolume: Int = 60,
    val clipVolume: Int = 100,
    val musicOnly: Boolean = false,
    val fontFile: String = "",          // chemin relatif (polices/…) ; vide = police de l'appli
    val textPosition: String = "bas-gauche",
    val photoMotion: String = "zoom",   // zoom, defilement, aucune
    val fadeIn: Float = 1f,             // secondes
    val fadeOut: Float = 3f,
    val duckLevel: Int = 25,            // % du volume de la musique sur les secondes au son mis en avant
    val dynamicIcon: Boolean = false,   // icône de l'appli qui suit le projet
    val iconProject: String = "",       // projet suivi par l'icône (vide = celui qui est choisi dans l'Agenda)
    val agendaColumns: Int = 7,
    val updateCheck: Boolean = true,    // prévenir d'une nouvelle version (APK installé depuis GitHub)         // 7 = calendrier par semaine ; 1 à 6 = grandes miniatures à la suite
) {
    /** Les réglages propres à un projet (format, durée, texte, musique…), en JSON. */
    fun filmJson(): String = org.json.JSONObject()
        .put("duree", durationS.toDouble()).put("format", aspect).put("adaptation", fit)
        .put("texte", textMode).put("texte_position", textPosition).put("police", fontFile)
        .put("musique", musicFile).put("musique_nom", musicName).put("musique_volume", musicVolume)
        .put("videos_volume", clipVolume).put("musique_seule", musicOnly)
        .put("fondu_debut", fadeIn.toDouble()).put("fondu_fin", fadeOut.toDouble()).put("baisse", duckLevel)
        .toString()

    /** Ces réglages remplacés par ceux d'un projet (les valeurs absentes gardent celles de l'appli). */
    fun withFilm(json: String): Prefs {
        if (json.isEmpty()) return this
        val o = runCatching { org.json.JSONObject(json) }.getOrNull() ?: return this
        return copy(
            durationS = o.optDouble("duree", durationS.toDouble()).toFloat(), aspect = o.optString("format", aspect),
            fit = o.optString("adaptation", fit), textMode = o.optString("texte", textMode),
            textPosition = o.optString("texte_position", textPosition), fontFile = o.optString("police", fontFile),
            musicFile = o.optString("musique", musicFile), musicName = o.optString("musique_nom", musicName),
            musicVolume = o.optInt("musique_volume", musicVolume), clipVolume = o.optInt("videos_volume", clipVolume),
            musicOnly = o.optBoolean("musique_seule", musicOnly),
            fadeIn = o.optDouble("fondu_debut", fadeIn.toDouble()).toFloat(), fadeOut = o.optDouble("fondu_fin", fadeOut.toDouble()).toFloat(),
            duckLevel = o.optInt("baisse", duckLevel),
        )
    }

    val aspectRatio: Float
        get() = aspect.split(":").let { (a, b) -> a.toFloat() / b.toFloat() }

    companion object {
        private const val FILE = "reglages"

        fun load(c: Context): Prefs {
            val p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            return Prefs(
                onboarded = p.getBoolean("onboarded", false),
                durationS = p.getFloat("duration", 1f),
                aspect = p.getString("aspect", "16:9") ?: "16:9",
                fit = p.getString("fit", "recadrer") ?: "recadrer",
                theme = p.getString("theme", "auto") ?: "auto",
                surpriseCount = p.getInt("surprise_n", 1),
                surpriseFrom = p.getInt("surprise_from", 10),
                surpriseTo = p.getInt("surprise_to", 20),
                eveningOn = p.getBoolean("evening_on", true),
                eveningHour = p.getInt("evening_h", 21),
                eveningMinute = p.getInt("evening_m", 30),
                fixedTimes = (p.getString("fixed", "") ?: "").split(",").mapNotNull { it.toIntOrNull() }.sorted(),
                remindersOn = p.getBoolean("reminders_on", p.getBoolean("reminder_on", false)),
                backup = p.getString("backup", "telephone") ?: "telephone",
                storage = p.getString("storage", "documents") ?: "documents",
                textMode = p.getString("text_mode", "date") ?: "date",
                musicFile = p.getString("music_file", "") ?: "",
                musicName = p.getString("music_name", "") ?: "",
                musicVolume = p.getInt("music_vol", 60),
                clipVolume = p.getInt("clip_vol", 100),
                musicOnly = p.getBoolean("music_only", false),
                fontFile = p.getString("font_file", "") ?: "",
                textPosition = p.getString("text_pos", "bas-gauche") ?: "bas-gauche",
                photoMotion = p.getString("photo_motion", "zoom") ?: "zoom",
                fadeIn = p.getFloat("fade_in", 1f),
                fadeOut = p.getFloat("fade_out", 3f),
                duckLevel = p.getInt("duck", 25),
                dynamicIcon = p.getBoolean("icone_projet", false),
                iconProject = p.getString("icone_projet_id", "") ?: "",
                agendaColumns = p.getInt("agenda_colonnes", 7).coerceIn(1, 7),
                updateCheck = p.getBoolean("verifier_maj", true),
            )
        }

        fun save(c: Context, v: Prefs) {
            c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putBoolean("onboarded", v.onboarded)
                .putFloat("duration", v.durationS)
                .putString("aspect", v.aspect)
                .putString("fit", v.fit)
                .putString("theme", v.theme)
                .putInt("surprise_n", v.surpriseCount)
                .putInt("surprise_from", v.surpriseFrom)
                .putInt("surprise_to", v.surpriseTo)
                .putBoolean("evening_on", v.eveningOn)
                .putInt("evening_h", v.eveningHour)
                .putInt("evening_m", v.eveningMinute)
                .putString("fixed", v.fixedTimes.joinToString(","))
                .putBoolean("reminders_on", v.remindersOn)
                .putString("backup", v.backup)
                .putString("storage", v.storage)
                .putString("text_mode", v.textMode)
                .putString("music_file", v.musicFile)
                .putString("music_name", v.musicName)
                .putInt("music_vol", v.musicVolume)
                .putInt("clip_vol", v.clipVolume)
                .putBoolean("music_only", v.musicOnly)
                .putString("font_file", v.fontFile)
                .putString("text_pos", v.textPosition)
                .putString("photo_motion", v.photoMotion)
                .putFloat("fade_in", v.fadeIn)
                .putFloat("fade_out", v.fadeOut)
                .putInt("duck", v.duckLevel)
                .putBoolean("icone_projet", v.dynamicIcon)
                .putString("icone_projet_id", v.iconProject)
                .putInt("agenda_colonnes", v.agendaColumns)
                .putBoolean("verifier_maj", v.updateCheck)
                .apply()
            Restore.exportSettings(c)
        }
    }
}

val ASPECTS get() = listOf(
    Triple("16:9", tr("Paysage"), tr("TV, ordinateur, YouTube")),
    Triple("9:16", tr("Portrait"), tr("téléphone, Reels, Stories")),
    Triple("1:1", tr("Carré"), tr("réseaux sociaux")),
    Triple("4:5", tr("Vertical"), tr("Instagram")),
)
val DURATIONS = listOf(1f, 1.5f, 2f, 3f)

fun fmtSeconds(s: Float): String = if (s % 1f == 0f) "${s.toInt()} s" else "%.1f s".format(java.util.Locale.FRENCH, s)
fun fmtTime(minutes: Int): String = "%02d:%02d".format(minutes / 60, minutes % 60)
