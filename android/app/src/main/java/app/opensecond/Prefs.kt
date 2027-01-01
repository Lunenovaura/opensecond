package app.opensecond

import android.content.Context

/** Réglages de l'appli (propres à ce téléphone). */
data class Prefs(
    val onboarded: Boolean = false,
    val durationS: Float = 1f,          // 1 / 1,5 / 2 / 3 s
    val aspect: String = "16:9",        // 16:9, 9:16, 1:1, 4:5
    val fit: String = "recadrer",       // recadrer (zoom) ou bandes
    val theme: String = "auto",         // auto, clair, sombre
    val reminderOn: Boolean = false,
    val reminderHour: Int = 20,
    val reminderMinute: Int = 30,
    val backup: String = "telephone",   // telephone, drive, serveur (les deux derniers : bientôt)
) {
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
                reminderOn = p.getBoolean("reminder_on", false),
                reminderHour = p.getInt("reminder_h", 20),
                reminderMinute = p.getInt("reminder_m", 30),
                backup = p.getString("backup", "telephone") ?: "telephone",
            )
        }

        fun save(c: Context, v: Prefs) {
            c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putBoolean("onboarded", v.onboarded)
                .putFloat("duration", v.durationS)
                .putString("aspect", v.aspect)
                .putString("fit", v.fit)
                .putString("theme", v.theme)
                .putBoolean("reminder_on", v.reminderOn)
                .putInt("reminder_h", v.reminderHour)
                .putInt("reminder_m", v.reminderMinute)
                .putString("backup", v.backup)
                .apply()
        }
    }
}

val ASPECTS = listOf(
    Triple("16:9", "Paysage", "TV, ordinateur, YouTube"),
    Triple("9:16", "Portrait", "téléphone, Reels, Stories"),
    Triple("1:1", "Carré", "réseaux sociaux"),
    Triple("4:5", "Vertical", "Instagram"),
)
val DURATIONS = listOf(1f, 1.5f, 2f, 3f)

fun fmtSeconds(s: Float): String = if (s % 1f == 0f) "${s.toInt()} s" else "%.1f s".format(java.util.Locale.FRENCH, s)
