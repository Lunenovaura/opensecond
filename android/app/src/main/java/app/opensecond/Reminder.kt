package app.opensecond

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random

/**
 * Notifications, seulement si la seconde du jour manque :
 * - « surprise » : 1 ou 2 fois par jour à une heure au hasard (filmer sur le vif) ;
 * - « fin de journée » : ta flamme va s'éteindre ;
 * - heures fixes choisies par l'utilisateur.
 */
object Reminder {
    private const val CHANNEL = "rappels"
    private const val KIND = "kind"

    private fun pending(c: Context, code: Int, kind: String) = PendingIntent.getBroadcast(
        c, code, Intent(c, ReminderReceiver::class.java).putExtra(KIND, kind),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Heure « surprise » du jour : tirée au hasard, mais la même pour toute la journée. */
    fun surpriseTime(p: Prefs, day: LocalDate, slot: Int): LocalTime {
        val from = p.surpriseFrom * 60; val to = maxOf(from + 30, p.surpriseTo * 60)
        val span = (to - from) / maxOf(1, p.surpriseCount)
        val m = from + slot * span + Random(day.toEpochDay() * 31 + slot).nextInt(maxOf(1, span))
        return LocalTime.of(m / 60, m % 60)
    }

    private fun nextAt(today: LocalDate, time: (LocalDate) -> LocalTime): Long {
        val now = LocalDateTime.now()
        var at = today.atTime(time(today))
        if (!at.isAfter(now)) at = today.plusDays(1).let { it.atTime(time(it)) }
        return at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    fun schedule(c: Context, p: Prefs = Prefs.load(c)) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        for (code in 10..29) am.cancel(pending(c, code, ""))
        if (!p.remindersOn) return
        val today = LocalDate.now()
        fun set(code: Int, kind: String, time: (LocalDate) -> LocalTime) {
            // Alarme approximative : pas de permission spéciale, économe en batterie.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt(today, time), pending(c, code, kind))
        }
        for (slot in 0 until p.surpriseCount.coerceIn(0, 2)) set(10 + slot, "surprise") { surpriseTime(p, it, slot) }
        if (p.eveningOn) set(12, "soir") { LocalTime.of(p.eveningHour, p.eveningMinute) }
        p.fixedTimes.take(8).forEachIndexed { i, m -> set(20 + i, "fixe") { LocalTime.of(m / 60, m % 60) } }
    }

    fun notifyIfMissing(c: Context, kind: String) {
        val journal = Journal.open(c)
        if (journal.load(LocalDate.now()) != null) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        c.getSystemService(NotificationManager::class.java)
            ?.createNotificationChannel(NotificationChannel(CHANNEL, tr("Seconde du jour"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            c, 2, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE
        )
        val streak = journal.streaks().first
        val (title, text) = when (kind) {
            "surprise" -> tr("📸 C'est le moment !") to tr("Filme ce qui se passe autour de toi, là, maintenant. Une seconde suffit.")
            "soir" -> if (streak > 0) tr("🔥 Ta flamme va s'éteindre") to tr("Ta série de {1} jour{2} s'arrête à minuit si tu n'ajoutes pas ta seconde.", streak, if (streak > 1) "s" else "")
            else tr("🌙 La journée se termine") to tr("Il reste quelques heures pour garder une seconde d'aujourd'hui.")
            else -> tr("Ta seconde du jour") to tr("Il reste la journée pour filmer ta seconde.")
        }
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(c).notify(1, n) }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        I18n.init(context)
        runCatching { Widgets.refresh(context) }
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> Unit
            else -> Reminder.notifyIfMissing(context, intent.getStringExtra("kind") ?: "fixe")
        }
        Reminder.schedule(context)   // reprogramme les prochains rappels
    }
}
