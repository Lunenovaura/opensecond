package app.opensecond

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.widget.RemoteViews
import java.time.LocalDate
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

/** Widgets de l'écran d'accueil : la flamme (avec un bouton pour filmer) et l'anneau du projet. */
object Widgets {
    const val EXTRA_CAMERA = "ouvrir_camera"
    const val EXTRA_PROJECT = "projet"
    private const val PREFS = "widgets"

    /** Projet lié à un widget (vide = celui choisi dans l'appli). */
    fun projectOf(c: Context, id: Int): Project {
        val pid = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("w_$id", "") ?: ""
        return Projects.load(c).firstOrNull { it.id == pid } ?: Projects.active(c)
    }
    fun link(c: Context, id: Int, projectId: String) =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("w_$id", projectId).apply()

    /** Met à jour tous les widgets posés (après une seconde ajoutée, en quittant l'appli, chaque demi-heure). */
    fun refresh(c: Context) {
        val m = AppWidgetManager.getInstance(c)
        val ids = m.getAppWidgetIds(ComponentName(c, ProjectWidget::class.java))
        if (ids.isNotEmpty()) updateProjects(c, m, ids)
    }

    private fun open(c: Context, camera: Boolean, code: Int, project: Project): PendingIntent {
        val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (camera) i.putExtra(EXTRA_CAMERA, true)
        i.putExtra(EXTRA_PROJECT, project.id)
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun updateProjects(c: Context, m: AppWidgetManager, ids: IntArray) {
        I18n.init(c)
        val journal = Journal.open(c)
        val today = LocalDate.now()
        val (streak, _) = runCatching { journal.streaks(today) }.getOrDefault(0 to 0)
        val entry = runCatching { journal.load(today) }.getOrNull()
        val thumb = entry?.let { e -> runCatching { kotlinx.coroutines.runBlocking { Media.thumbnail(journal, e) } }.getOrNull() }
        for (id in ids) {
            val p = projectOf(c, id)
            val pr = runCatching { Projects.progress(journal, p) }.getOrDefault(ProjectProgress(0, p.totalDays))
            val v = RemoteViews(c.packageName, R.layout.widget_project)
            if (entry != null && thumb != null) {
                // seconde faite : elle remplit le widget
                v.setViewVisibility(R.id.today, android.view.View.VISIBLE)
                v.setImageViewBitmap(R.id.today, thumb)
                v.setViewVisibility(R.id.todo, android.view.View.GONE)
                v.setViewVisibility(R.id.done, android.view.View.VISIBLE)
                v.setViewVisibility(R.id.add, android.view.View.GONE)
                v.setTextViewText(R.id.done_text, "✓ " + p.name + " · 🔥 " + streak + "\n" + tr("{1} / {2} jours", pr.done, pr.total))
            } else {
                v.setViewVisibility(R.id.today, android.view.View.GONE)
                v.setViewVisibility(R.id.todo, android.view.View.VISIBLE)
                v.setViewVisibility(R.id.done, android.view.View.GONE)
                v.setViewVisibility(R.id.add, android.view.View.VISIBLE)
                v.setImageViewBitmap(R.id.ring, ring(pr.segments, p.color.toInt(), 192))
                v.setImageViewResource(R.id.flame, if (streak > 0) R.drawable.widget_flame else R.drawable.widget_flame_off)
                v.setTextViewText(R.id.name, p.name)
                v.setTextColor(R.id.name, p.color.toInt())
                v.setTextViewText(R.id.progress, tr("{1} / {2} jours", pr.done, pr.total))
                v.setTextViewText(R.id.warn, if (streak > 0) tr("🔥 {1} j · ta flamme s'éteint à minuit", streak) else tr("Filme ta seconde du jour"))
                if (android.os.Build.VERSION.SDK_INT >= 31)
                    v.setColorStateList(R.id.add, "setBackgroundTintList", android.content.res.ColorStateList.valueOf(p.color.toInt()))
            }
            v.setOnClickPendingIntent(R.id.widget_root, open(c, false, id * 4 + 1, p))
            v.setOnClickPendingIntent(R.id.add, open(c, true, id * 4 + 2, p))
            m.updateAppWidget(id, v)
        }
    }

    /** L'anneau de 12 segments du logo, dessiné à la couleur du projet. */
    private fun ring(segments: Int, color: Int, size: Int): Bitmap {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val stroke = size * 0.16f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke }
        val r = RectF(stroke / 2, stroke / 2, size - stroke / 2, size - stroke / 2)
        for (i in 0 until 12) {
            paint.color = if (i < segments) color else (color and 0x00FFFFFF) or 0x38000000
            cv.drawArc(r, -90f + i * 30f + 3f, 24f, false, paint)
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; textSize = size * 0.26f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
        cv.drawText("1s", size / 2f, size / 2f + text.textSize * 0.35f, text)
        return b
    }
}

class ProjectWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.updateProjects(context, manager, ids)
}

/** Choix du projet lié à un widget (à la pose, et plus tard avec un appui long sur le widget). */
class WidgetConfigActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        I18n.init(this)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val projects = Projects.load(this).filter { !it.end.isBefore(LocalDate.now()) }.ifEmpty { Projects.load(this) }
        fun done(pid: String) {
            Widgets.link(this, id, pid)
            Widgets.refresh(this)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            finish()
        }
        setContent {
            OpenSecondTheme(Prefs.load(this).theme) {
                androidx.compose.material3.Surface {
                    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.padding(24.dp)) {
                        androidx.compose.material3.Text(tr("Quel projet pour ce widget ?"), style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                        androidx.compose.material3.Text(tr("Ta seconde du jour compte pour tous les projets qui contiennent ce jour ; le widget montre celui-ci et ouvre l'appli dessus."),
                            style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                        androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.height(12.dp))
                        androidx.compose.material3.OutlinedButton(onClick = { done("") }, modifier = androidx.compose.ui.Modifier.fillMaxWidth()) {
                            androidx.compose.material3.Text(tr("Celui affiché dans l'Agenda"))
                        }
                        projects.forEach { p ->
                            androidx.compose.material3.Button(onClick = { done(p.id) }, modifier = androidx.compose.ui.Modifier.fillMaxWidth().padding(top = 8.dp),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = p.accent)) {
                                androidx.compose.material3.Text(p.name, color = androidx.compose.ui.graphics.Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}
