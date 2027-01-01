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

/** Widgets de l'écran d'accueil : la flamme (avec un bouton pour filmer) et l'anneau du projet. */
object Widgets {
    const val EXTRA_CAMERA = "ouvrir_camera"

    /** Met à jour tous les widgets posés (après une seconde ajoutée, en quittant l'appli, chaque demi-heure). */
    fun refresh(c: Context) {
        val m = AppWidgetManager.getInstance(c)
        val flames = m.getAppWidgetIds(ComponentName(c, FlameWidget::class.java))
        val rings = m.getAppWidgetIds(ComponentName(c, ProjectWidget::class.java))
        if (flames.isNotEmpty()) updateFlames(c, m, flames)
        if (rings.isNotEmpty()) updateProjects(c, m, rings)
    }

    private fun open(c: Context, camera: Boolean, code: Int): PendingIntent {
        val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (camera) i.putExtra(EXTRA_CAMERA, true)
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun updateFlames(c: Context, m: AppWidgetManager, ids: IntArray) {
        I18n.init(c)
        val journal = Journal.open(c)
        val today = LocalDate.now()
        val (streak, _) = runCatching { journal.streaks(today) }.getOrDefault(0 to 0)
        val done = runCatching { journal.load(today) != null }.getOrDefault(false)
        for (id in ids) {
            val v = RemoteViews(c.packageName, R.layout.widget_flame)
            v.setImageViewResource(R.id.flame, if (streak > 0) R.drawable.widget_flame else R.drawable.widget_flame_off)
            v.setTextViewText(R.id.count, "$streak")
            v.setTextViewText(R.id.sub, (if (streak > 1) tr("jours d'affilée") else tr("jour d'affilée")) + "\n" +
                (if (done) tr("Seconde du jour ✓") else tr("Il reste la journée pour filmer ta seconde.")))
            v.setOnClickPendingIntent(R.id.widget_root, open(c, false, 1))
            v.setOnClickPendingIntent(R.id.add, open(c, true, 2))
            m.updateAppWidget(id, v)
        }
    }

    fun updateProjects(c: Context, m: AppWidgetManager, ids: IntArray) {
        I18n.init(c)
        val p = Projects.active(c)
        val pr = runCatching { Projects.progress(Journal.open(c), p) }.getOrDefault(ProjectProgress(0, p.totalDays))
        val ring = ring(pr.segments, p.color.toInt(), 192)
        for (id in ids) {
            val v = RemoteViews(c.packageName, R.layout.widget_project)
            v.setImageViewBitmap(R.id.ring, ring)
            v.setTextViewText(R.id.name, p.name)
            v.setTextColor(R.id.name, p.color.toInt())
            v.setTextViewText(R.id.progress, tr("{1} / {2} jours", pr.done, pr.total))
            v.setOnClickPendingIntent(R.id.widget_root, open(c, false, 3))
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

class FlameWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.updateFlames(context, manager, ids)
}

class ProjectWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.updateProjects(context, manager, ids)
}
